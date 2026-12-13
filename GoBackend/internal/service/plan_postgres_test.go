package service_test

import (
	"context"
	"crypto/rand"
	"errors"
	"fmt"
	"github.com/domninivan/project__K/GoBackend/internal/config"
	"github.com/domninivan/project__K/GoBackend/internal/model"
	"github.com/domninivan/project__K/GoBackend/internal/repository"
	"github.com/domninivan/project__K/GoBackend/internal/service"
	"github.com/jackc/pgx/v5/pgxpool"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func postgresPlanner(t *testing.T) (*pgxpool.Pool, *service.Plan) {
	t.Helper()
	url := os.Getenv("GO_TEST_DATABASE_URL")
	if url == "" {
		t.Skip("set GO_TEST_DATABASE_URL to an isolated PostgreSQL database")
	}
	ctx := context.Background()
	admin, err := pgxpool.New(ctx, url)
	if err != nil {
		t.Fatal(err)
	}
	var token [16]byte
	if _, err := rand.Read(token[:]); err != nil {
		t.Fatal(err)
	}
	schema := fmt.Sprintf("planner_test_%x", token)
	if _, err = admin.Exec(ctx, "CREATE SCHEMA "+schema); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { admin.Exec(ctx, "DROP SCHEMA "+schema+" CASCADE"); admin.Close() })
	cfg, err := pgxpool.ParseConfig(url)
	if err != nil {
		t.Fatal(err)
	}
	cfg.ConnConfig.RuntimeParams["search_path"] = schema
	cfg.MaxConns = 12
	pool, err := pgxpool.NewWithConfig(ctx, cfg)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(pool.Close)
	files, err := filepath.Glob("../../migrations/*.up.sql")
	if err != nil {
		t.Fatal(err)
	}
	for _, file := range files {
		sql, err := os.ReadFile(file)
		if err != nil {
			t.Fatal(err)
		}
		if _, err = pool.Exec(ctx, string(sql)); err != nil {
			t.Fatalf("migration %s: %v", file, err)
		}
	}
	_, err = pool.Exec(ctx, `UPDATE work_center SET active=false;
 INSERT INTO work_center(id,code,title,active) VALUES (1000,'TEST','Test machine',true);
 INSERT INTO work_center_operation_type(work_center_id,operation_type) VALUES (1000,'CUTTING');
 INSERT INTO work_center_calendar_version(work_center_id,effective_from) VALUES (1000,'2099-01-01');
 INSERT INTO work_center_calendar_day(calendar_version_id,day_of_week,start_time,end_time)
 SELECT v.id,d,'09:00'::time,'18:00'::time FROM work_center_calendar_version v CROSS JOIN generate_series(1,7) d WHERE work_center_id=1000;`)
	if err != nil {
		t.Fatal(err)
	}
	tz, _ := time.LoadLocation("Europe/Moscow")
	return pool, service.NewPlan(repository.NewPlan(pool), repository.NewWorkCenter(pool), repository.NewSchedule(pool), repository.NewPlanChange(pool), repository.NewPlanningState(pool), repository.NewTxManager(pool), &config.Config{Timezone: tz})
}
func request(id int64, quantity int) model.PlanningRequest {
	tz, _ := time.LoadLocation("Europe/Moscow")
	start := time.Date(2099, 1, 1, 9, 0, 0, 0, tz)
	return model.PlanningRequest{OrderID: id, EarliestStartAt: start, DueDate: model.NewDateFromTime(start.AddDate(0, 1, 0)), Priority: model.PlanPriorityMedium,
		Items: []model.PlanningRequestItem{{OrderItemID: id, ProductID: 1, Quantity: quantity, Operations: []model.PlanningRequestOperation{{OperationID: 1, SequenceNumber: 1, OperationType: model.OpCutting, TimePerUnitSeconds: 3600}}}}}
}
func TestConcurrentCreatesReserveDistinctIntervals(t *testing.T) {
	pool, planner := postgresPlanner(t)
	ctx := context.Background()
	start := make(chan struct{})
	results := make(chan error, 4)
	var before int64
	pool.QueryRow(ctx, "SELECT revision FROM planning_state WHERE id=1").Scan(&before)
	for i := 1; i <= 4; i++ {
		go func(id int64) { <-start; _, err := planner.Create(ctx, request(id, 1)); results <- err }(int64(i))
	}
	close(start)
	for i := 0; i < 4; i++ {
		select {
		case err := <-results:
			if err != nil {
				t.Fatal(err)
			}
		case <-time.After(20 * time.Second):
			t.Fatal("concurrent create timed out")
		}
	}
	var overlaps int
	err := pool.QueryRow(ctx, `SELECT count(*) FROM scheduled_operation a JOIN scheduled_operation b ON a.id<b.id AND a.work_center_id=b.work_center_id AND a.start_at<b.finish_at AND b.start_at<a.finish_at`).Scan(&overlaps)
	if err != nil {
		t.Fatal(err)
	}
	if overlaps != 0 {
		t.Fatalf("overlapping reservations: %d", overlaps)
	}
	var revision int64
	if err = pool.QueryRow(ctx, "SELECT revision FROM planning_state WHERE id=1").Scan(&revision); err != nil {
		t.Fatal(err)
	}
	if revision != before+4 {
		t.Fatalf("revision=%d want %d", revision, before+4)
	}
}
func TestCreateWaitsForCalendarCommitAndDoesNotSaveImpossiblePlan(t *testing.T) {
	pool, planner := postgresPlanner(t)
	ctx := context.Background()
	tx, err := pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	defer tx.Rollback(ctx)
	if _, err = tx.Exec(ctx, "SELECT id FROM planning_state WHERE id=1 FOR UPDATE"); err != nil {
		t.Fatal(err)
	}
	if _, err = tx.Exec(ctx, "INSERT INTO work_center_calendar_version(work_center_id,effective_from) VALUES (1000,'2099-01-02')"); err != nil {
		t.Fatal(err)
	}
	result := make(chan error, 1)
	go func() { _, err := planner.Create(ctx, request(1, 24)); result <- err }()
	select {
	case err := <-result:
		t.Fatalf("create bypassed calendar lock: %v", err)
	case <-time.After(300 * time.Millisecond):
	}
	if err = tx.Commit(ctx); err != nil {
		t.Fatal(err)
	}
	select {
	case err := <-result:
		if !errors.Is(err, model.ErrNoFreeWindow) {
			t.Fatalf("want no free window after calendar commit, got %v", err)
		}
	case <-time.After(15 * time.Second):
		t.Fatal("create stuck after calendar commit")
	}
	for _, table := range []string{"production_plan", "scheduled_operation"} {
		var count int
		if err = pool.QueryRow(ctx, fmt.Sprintf("SELECT count(*) FROM %s", table)).Scan(&count); err != nil {
			t.Fatal(err)
		}
		if count != 0 {
			t.Fatalf("failed calculation left %d rows in %s", count, table)
		}
	}
}
