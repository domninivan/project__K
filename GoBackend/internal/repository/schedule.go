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
	planning *PlanningState
}

func NewSchedule(pool *pgxpool.Pool) *Schedule {
	return &Schedule{pool: pool, calendar: NewCalendar(pool), planning: NewPlanningState(pool)}
}

// GetPlanningRevision — revision расчётного состояния ВНУТРИ read-транзакции
// (#63): один снапшот со станками/календарями/операциями.
func (r *Schedule) GetPlanningRevision(ctx context.Context, tx port.Tx) (int64, error) {
	return r.planning.CurrentRevisionTx(ctx, tx)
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
// (ScheduledOperationView несёт orderID/orderItemID/productID/код и титул
// станка, а с #63 и статус плана-владельца). Сервис сгруппирует по
// workCenterId для ScheduleResponse (Гант).
func (r *Schedule) GetBusyOperationsView(ctx context.Context, from, to time.Time) ([]model.ScheduledOperationView, error) {
	const q = `
		SELECT so.id, so.production_plan_item_id, so.external_operation_id,
		       so.sequence_number, so.operation_type, so.work_center_id,
		       so.start_at, so.finish_at,
		       pp.id, pp.external_order_id, pp.status,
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
			status string
			wcID   int64
		)
		if err := rows.Scan(&v.ScheduledOperation.ID, &v.ScheduledOperation.ProductionPlanItemID,
			&v.ScheduledOperation.ExternalOperationID, &v.ScheduledOperation.SequenceNumber,
			&opType, &wcID,
			&v.ScheduledOperation.StartAt, &v.ScheduledOperation.FinishAt,
			&v.PlanID, &v.OrderID, &status,
			&v.OrderItemID, &v.ProductID,
			&v.WorkCenterCode, &v.WorkCenterTitle); err != nil {
			return nil, fmt.Errorf("scan busy operations view: %w", err)
		}
		v.ScheduledOperation.OperationType = model.OperationType(opType)
		v.ScheduledOperation.WorkCenterID = wcID
		v.PlanStatus = model.PlanStatus(status)
		out = append(out, v)
	}
	if err := rows.Err(); err != nil {
		return nil, fmt.Errorf("iterate busy operations view: %w", err)
	}
	return out, nil
}

// LoadUtilizationInput — снимок мира для расчёта загрузки (#63) ВНУТРИ
// заданной read-транзакции: все (или отфильтрованные) станки с типами
// операций, версии календаря, релевантные периоду, и операции активных
// планов. Станки/календари/операции читаются одним снапшотом — старый
// календарь не смешивается с новыми планами.
// Фильтры: workCenterID > 0 — только этот станок (неизвестный -> пустой
// список, 404 решает сервис); operationType != "" — уникальные станки с
// этим типом, занятость у них ВСЯ.
func (r *Schedule) LoadUtilizationInput(ctx context.Context, tx port.Tx, from, to time.Time,
	filters model.UtilizationFilters) (model.UtilizationInput, error) {

	in := model.UtilizationInput{
		Versions:   make(map[int64][]model.CalendarVersion),
		Operations: make([]model.ScheduledOperationView, 0),
	}

	// Станки: с типами операций, одним запросом (array_agg).
	wcQuery := `
		SELECT wc.id, wc.code, wc.title, wc.active, wc.version, wc.archived_at,
		       COALESCE(
		           array_agg(wcot.operation_type ORDER BY wcot.operation_type)
		           FILTER (WHERE wcot.operation_type IS NOT NULL),
		           '{}'
		       )
		  FROM work_center wc
		  LEFT JOIN work_center_operation_type wcot
		         ON wcot.work_center_id = wc.id
		 WHERE ($1::int IS NULL OR wc.id = $1)
		   AND ($2::text IS NULL OR EXISTS (
		        SELECT 1 FROM work_center_operation_type x
		         WHERE x.work_center_id = wc.id AND x.operation_type = $2))
		 GROUP BY wc.id, wc.code, wc.title, wc.active, wc.version, wc.archived_at
		 ORDER BY wc.id
	`
	var wcIDFilter *int64
	if filters.WorkCenterID > 0 {
		wcIDFilter = &filters.WorkCenterID
	}
	var opTypeFilter *string
	if filters.OperationType != "" {
		t := string(filters.OperationType)
		opTypeFilter = &t
	}
	rows, err := tx.Query(ctx, wcQuery, wcIDFilter, opTypeFilter)
	if err != nil {
		return in, fmt.Errorf("query work_centers for utilization: %w", err)
	}
	for rows.Next() {
		var wc model.WorkCenter
		if err := rows.Scan(&wc.ID, &wc.Code, &wc.Title, &wc.Active, &wc.Version,
			&wc.ArchivedAt, &wc.OperationTypes); err != nil {
			rows.Close()
			return in, fmt.Errorf("scan work_centers for utilization: %w", err)
		}
		in.WorkCenters = append(in.WorkCenters, wc)
	}
	if err := rows.Err(); err != nil {
		rows.Close()
		return in, fmt.Errorf("iterate work_centers for utilization: %w", err)
	}
	rows.Close()

	// Версии календаря по станкам (включая действующую перед from).
	fromDate := model.NewDateFromTime(from)
	toDate := model.NewDateFromTime(to)
	for _, wc := range in.WorkCenters {
		versions, err := r.calendar.GetCalendarVersions(ctx, tx, wc.ID, fromDate, toDate)
		if err != nil {
			return in, fmt.Errorf("load calendar versions of wc %d: %w", wc.ID, err)
		}
		in.Versions[wc.ID] = versions
	}

	// Операции активных планов выбранных станков, пересекающие период.
	const opsQuery = `
		SELECT so.id, so.production_plan_item_id, so.external_operation_id,
		       so.sequence_number, so.operation_type, so.work_center_id,
		       so.start_at, so.finish_at,
		       pp.id, pp.external_order_id, pp.status,
		       ppi.external_order_item_id, ppi.external_product_id,
		       wc.code, wc.title
		  FROM scheduled_operation so
		  JOIN production_plan_item ppi ON ppi.id = so.production_plan_item_id
		  JOIN production_plan pp      ON pp.id = ppi.production_plan_id
		  JOIN work_center wc          ON wc.id = so.work_center_id
		 WHERE pp.status IN ('PROPOSED', 'ACCEPTED')
		   AND so.finish_at > $1 AND so.start_at < $2
		   AND ($3::int IS NULL OR so.work_center_id = $3)
		 ORDER BY so.work_center_id, so.start_at, so.id
	`
	rows, err = tx.Query(ctx, opsQuery, from, to, wcIDFilter)
	if err != nil {
		return in, fmt.Errorf("query utilization operations: %w", err)
	}
	defer rows.Close()
	for rows.Next() {
		var (
			v      model.ScheduledOperationView
			opType string
			status string
			wcID   int64
		)
		if err := rows.Scan(&v.ScheduledOperation.ID, &v.ScheduledOperation.ProductionPlanItemID,
			&v.ScheduledOperation.ExternalOperationID, &v.ScheduledOperation.SequenceNumber,
			&opType, &wcID,
			&v.ScheduledOperation.StartAt, &v.ScheduledOperation.FinishAt,
			&v.PlanID, &v.OrderID, &status,
			&v.OrderItemID, &v.ProductID,
			&v.WorkCenterCode, &v.WorkCenterTitle); err != nil {
			return in, fmt.Errorf("scan utilization operations: %w", err)
		}
		v.ScheduledOperation.OperationType = model.OperationType(opType)
		v.ScheduledOperation.WorkCenterID = wcID
		v.PlanStatus = model.PlanStatus(status)
		in.Operations = append(in.Operations, v)
	}
	if err := rows.Err(); err != nil {
		return in, fmt.Errorf("iterate utilization operations: %w", err)
	}
	return in, nil
}

// GetPlanningCalendarVersions reads the entire relevant calendar in the write transaction.
func (r *Schedule) GetPlanningCalendarVersions(ctx context.Context, tx port.Tx, id int64, from model.Date) ([]model.CalendarVersion, error) {
	return r.calendar.GetPlanningCalendarVersions(ctx, tx, id, from)
}
