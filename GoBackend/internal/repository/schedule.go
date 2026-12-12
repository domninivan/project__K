package repository

import (
	"context"
	"fmt"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/domninivan/project__K/GoBackend/internal/model"
	"github.com/domninivan/project__K/GoBackend/internal/port"
)

// Schedule — выборки занятости для Ганта и доступ к действующей версии
// календаря станка (через Calendar после миграции 000006; старая таблица
// work_center_schedule удалена). Конкретные даты (availability) из
// версий календаря раскрывает сервис, не SQL.
type Schedule struct {
	pool     *pgxpool.Pool
	calendar *Calendar
}

func NewSchedule(pool *pgxpool.Pool) *Schedule {
	return &Schedule{pool: pool, calendar: NewCalendar(pool)}
}

// GetWorkCenterByID — станок по id; нет -> model.ErrNotFound (для 404
// в schedule/availability эндпоинтах). Сканер общий с work_center.go.
func (r *Schedule) GetWorkCenterByID(ctx context.Context, workCenterID int64) (*model.WorkCenter, error) {
	return scanWorkCenter(r.pool.QueryRow(ctx, `
		SELECT `+wcColumns+` FROM work_center WHERE id = $1
	`, workCenterID))
}

// GetWorkCenterDays — дни версии календаря, действующей на дату onDate
// (последняя с effective_from <= onDate: будущая версия не меняет
// доступность сегодня). Нет строк = все дни выходные (пустой слайс).
func (r *Schedule) GetWorkCenterDays(ctx context.Context, workCenterID int64, onDate model.Date) ([]model.ScheduleDay, error) {
	return r.calendar.GetActiveCalendarDays(ctx, poolAdapter{pool: r.pool}, workCenterID, onDate)
}

// GetCalendarVersions — версии календаря станка, релевантные периоду
// (включая действующую перед from) — для availability и расчёта покрытия.
func (r *Schedule) GetCalendarVersions(ctx context.Context, workCenterID int64, from, to model.Date) ([]model.CalendarVersion, error) {
	return r.calendar.GetCalendarVersions(ctx, poolAdapter{pool: r.pool}, workCenterID, from, to)
}

// HasCalendarVersionOn — версия на дату уже существует (для 409).
// exec — tx (проверка под lock при применении) или nil -> пул (preview).
func (r *Schedule) HasCalendarVersionOn(ctx context.Context, exec port.Tx, workCenterID int64, date model.Date) (bool, error) {
	if exec == nil {
		exec = poolAdapter{pool: r.pool}
	}
	return r.calendar.HasCalendarVersionOn(ctx, exec, workCenterID, date)
}

// InsertCalendarVersion — запись новой версии (внутри tx оркестрации).
func (r *Schedule) InsertCalendarVersion(ctx context.Context, tx port.Tx, workCenterID int64, date model.Date, days []model.ScheduleDay) (int64, error) {
	return r.calendar.InsertCalendarVersion(ctx, tx, workCenterID, date, days)
}

// GetBusyOperationsView — все операции активных планов в периоде,
// JOIN с production_plan_item, production_plan, work_center
// (ScheduledOperationView несёт orderID/orderItemID/productID/код и титул станка).
// Сервис сгруппирует по workCenterId для ScheduleResponse (Гант).
func (r *Schedule) GetBusyOperationsView(ctx context.Context, from, to time.Time) ([]model.ScheduledOperationView, error) {
	const q = `
		SELECT so.id, so.production_plan_item_id, so.external_operation_id,
		       so.sequence_number, so.operation_type, so.work_center_id,
		       so.start_at, so.finish_at,
		       pp.id, pp.external_order_id,
		       ppi.external_order_item_id, ppi.external_product_id,
		       wc.code, wc.title
		  FROM scheduled_operation so
		  JOIN production_plan_item ppi ON ppi.id = so.production_plan_item_id
		  JOIN production_plan pp      ON pp.id = ppi.production_plan_id
		  JOIN work_center wc          ON wc.id = so.work_center_id
		 WHERE pp.status IN ('PROPOSED', 'ACCEPTED')
		   AND so.finish_at > $1 AND so.start_at < $2
		 ORDER BY so.work_center_id, so.start_at, so.id
	`
	rows, err := r.pool.Query(ctx, q, from, to)
	if err != nil {
		return nil, fmt.Errorf("query busy operations view: %w", err)
	}
	defer rows.Close()

	out := make([]model.ScheduledOperationView, 0)
	for rows.Next() {
		var (
			v      model.ScheduledOperationView
			opType string
			wcID   int64
		)
		if err := rows.Scan(&v.ScheduledOperation.ID, &v.ScheduledOperation.ProductionPlanItemID,
			&v.ScheduledOperation.ExternalOperationID, &v.ScheduledOperation.SequenceNumber,
			&opType, &wcID,
			&v.ScheduledOperation.StartAt, &v.ScheduledOperation.FinishAt,
			&v.PlanID, &v.OrderID,
			&v.OrderItemID, &v.ProductID,
			&v.WorkCenterCode, &v.WorkCenterTitle); err != nil {
			return nil, fmt.Errorf("scan busy operations view: %w", err)
		}
		v.ScheduledOperation.OperationType = model.OperationType(opType)
		v.ScheduledOperation.WorkCenterID = wcID
		out = append(out, v)
	}
	if err := rows.Err(); err != nil {
		return nil, fmt.Errorf("iterate busy operations view: %w", err)
	}
	return out, nil
}
