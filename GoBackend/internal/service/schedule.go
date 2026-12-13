package service

import (
	"context"
	"fmt"
	"time"

	"github.com/domninivan/project__K/GoBackend/internal/model"
	"github.com/domninivan/project__K/GoBackend/internal/port"
)

// ScheduleRepository — зависимости для расписаний и Ганта
// (реализация repository.Schedule). После миграции 000006 старая таблица
// work_center_schedule удалена: чтения идут через версионный календарь.
// С #63 в интерфейсе и снимок загрузки: LoadUtilizationInput читается
// внутри read-транзакции вместе с GetPlanningRevision.
type ScheduleRepository interface {
	GetWorkCenterByID(ctx context.Context, workCenterID int64) (*model.WorkCenter, error)
	GetWorkCenterDays(ctx context.Context, workCenterID int64, onDate model.Date) ([]model.ScheduleDay, error)
	GetCalendarVersions(ctx context.Context, workCenterID int64, from, to model.Date) ([]model.CalendarVersion, error)
	HasCalendarVersionOn(ctx context.Context, exec port.Tx, workCenterID int64, date model.Date) (bool, error)
	InsertCalendarVersion(ctx context.Context, tx port.Tx, workCenterID int64, date model.Date, days []model.ScheduleDay) (int64, error)
	GetBusyOperationsView(ctx context.Context, from, to time.Time) ([]model.ScheduledOperationView, error)
	LoadUtilizationInput(ctx context.Context, tx port.Tx, from, to time.Time, filters model.UtilizationFilters) (model.UtilizationInput, error)
	GetPlanningRevision(ctx context.Context, tx port.Tx) (int64, error)
}

// ReadTxManager — READ ONLY REPEATABLE READ транзакция для согласованных
// снимков чтения (#63). Реализация — тот же repository.TxManager.
type ReadTxManager interface {
	WithReadTx(ctx context.Context, fn func(tx port.Tx) error) error
}

// Schedule — версионные календари, календарная доступность, общий Гант
// и загрузка за период (#63).
type Schedule struct {
	repo     ScheduleRepository
	wc       WorkCenterRepository // LockByID/TouchVersion: календарь — свойство станка
	planning PlanningStateControl
	impact   CapacityImpactSource
	changes  PlanChangeJournal // журнал plan_change + инвалидирование планов (#61)
	db       TxManager
	readTx   ReadTxManager  // тот же TxManager, если он умеет READ ONLY транзакции
	timezone *time.Location // cfg.Timezone, напр. Europe/Moscow
	nowFn    func() time.Time
}

func NewSchedule(repo ScheduleRepository, wc WorkCenterRepository, planning PlanningStateControl,
	impact CapacityImpactSource, changes PlanChangeJournal, db TxManager, timezone *time.Location) *Schedule {
	s := &Schedule{repo: repo, wc: wc, planning: planning, impact: impact, changes: changes,
		db: db, timezone: timezone, nowFn: time.Now}
	// ReadTxManager — опциональное расширение того же TxManager: прод-объект
	// реализует оба метода; старые фейки тестов — только WithTx, для них
	// снимок загрузки строится обычной транзакцией (фолбэк в loadUtilizationSnapshot).
	if rm, ok := db.(ReadTxManager); ok {
		s.readTx = rm
	}
	return s
}

// todayDate — текущая дата в таймзоне проекта (Europe/Moscow).
func (s *Schedule) todayDate() model.Date {
	return model.NewDateFromTime(s.nowFn().In(s.timezone))
}

// validateCalendarChange — общие проверки Preview/Apply: дни (1..7 без
// повторов, start<end), commandId (UUID, если задан), effectiveFrom не
// раньше текущей даты Europe/Moscow.
func (s *Schedule) validateCalendarChange(req model.CalendarChangeRequest) error {
	if err := model.ValidateDays(req.Days); err != nil {
		return err
	}
	if req.CommandId != "" {
		if err := model.ValidateUUID(req.CommandId); err != nil {
			return err
		}
	}
	if req.EffectiveFrom.Time().Before(s.todayDate().Time()) {
		return fmt.Errorf("%w: %s is before today (%s)",
			model.ErrPastEffectiveFrom, req.EffectiveFrom.String(), s.todayDate().String())
	}
	return nil
}

// WorkCenterSchedule — GET /api/work-centers/{id}/schedule: дни версии,
// действующей на текущую дату. Нет станка -> model.ErrNotFound (404).
func (s *Schedule) WorkCenterSchedule(ctx context.Context, workCenterID int64) (*model.WorkCenterScheduleResponse, error) {
	return s.WorkCenterScheduleOn(ctx, workCenterID, s.todayDate())
}

func (s *Schedule) WorkCenterScheduleOn(ctx context.Context, workCenterID int64, on model.Date) (*model.WorkCenterScheduleResponse, error) {
	if _, err := s.repo.GetWorkCenterByID(ctx, workCenterID); err != nil {
		return nil, err // ErrNotFound -> 404; станок проверяем до чтения дней
	}
	days, err := s.repo.GetWorkCenterDays(ctx, workCenterID, on)
	if err != nil {
		return nil, fmt.Errorf("load schedule of wc %d: %w", workCenterID, err)
	}
	if days == nil {
		days = []model.ScheduleDay{} // JSON [] вместо null: версия пустая = все дни выходные
	}
	return &model.WorkCenterScheduleResponse{
		WorkCenterID: workCenterID,
		Timezone:     s.timezone.String(),
		Days:         days,
	}, nil
}

// PreviewCalendarChange — POST /api/work-centers/{id}/schedule/preview.
// Ничего не записывает и не является бронью: возвращает affectedPlans —
// планы, нарушаемые предлагаемой конфигурацией. Ошибки: 400 (кривое тело,
// effectiveFrom в прошлом), 404 (нет станка), 409 (version, дата занята,
// PLAN_ALREADY_STARTED).
func (s *Schedule) PreviewCalendarChange(ctx context.Context, workCenterID int64, req model.CalendarChangeRequest) (*model.CalendarPreviewResponse, error) {
	if err := s.validateCalendarChange(req); err != nil {
		return nil, err
	}
	wc, err := s.repo.GetWorkCenterByID(ctx, workCenterID)
	if err != nil {
		return nil, err
	}
	if err := checkExpectedVersion(wc, req.ExpectedVersion); err != nil {
		return nil, err
	}
	affected, err := FindAffectedPlans(ctx, nil, s.impact, workCenterID, ProposedCapacityConfig{
		Days:          req.Days,
		EffectiveFrom: req.EffectiveFrom,
	}, s.timezone, s.nowFn())
	if err != nil {
		return nil, err
	}
	return &model.CalendarPreviewResponse{
		WorkCenterID:    workCenterID,
		ExpectedVersion: req.ExpectedVersion,
		AffectedPlans:   affected,
	}, nil
}

// ApplyCalendarChange — PUT /api/work-centers/{id}/schedule: запись новой
// версии календаря. Алгоритм: BEGIN -> LockPlanningState -> LockByID ->
// expectedVersion -> дата свободна -> affectedPlans (заново, под lock) ->
// запись версии -> инвалидирование затронутых планов + строки журнала
// plan_change -> version++ -> revision++ -> COMMIT. Ошибка в любой точке
// откатывает всё. Затронутые активные планы не запрещают команду (#61):
// они переводятся в INVALIDATED; запрещает только уже начавшийся план
// (409 PLAN_ALREADY_STARTED, до любых изменений). Повтор команды с тем же
// commandId — no-op: планы уже INVALIDATED и не входят в список затронутых.
func (s *Schedule) ApplyCalendarChange(ctx context.Context, workCenterID int64, req model.CalendarChangeRequest) (*model.CalendarApplyResponse, error) {
	if err := s.validateCalendarChange(req); err != nil {
		return nil, err
	}
	commandId := req.CommandId
	if commandId == "" {
		var err error
		if commandId, err = model.NewUUID(); err != nil {
			return nil, err
		}
	}

	var resp model.CalendarApplyResponse
	err := s.db.WithTx(ctx, func(tx port.Tx) error {
		if err := s.planning.LockPlanningState(ctx, tx); err != nil {
			return err
		}
		locked, err := s.wc.LockByID(ctx, tx, workCenterID)
		if err != nil {
			return err
		}
		if err := checkExpectedVersion(locked, req.ExpectedVersion); err != nil {
			return err
		}
		if !locked.Active {
			return fmt.Errorf("%w: work center %d is archived", model.ErrArchived, workCenterID)
		}
		taken, err := s.repo.HasCalendarVersionOn(ctx, tx, workCenterID, req.EffectiveFrom)
		if err != nil {
			return err
		}
		if taken {
			return fmt.Errorf("%w: calendar version already exists on %s",
				model.ErrConflict, req.EffectiveFrom.String())
		}
		// Окончательный список затронутых пересчитывается ПОД блокировкой:
		// preview не является бронью.
		affected, err := FindAffectedPlans(ctx, tx, s.impact, workCenterID, ProposedCapacityConfig{
			Days:          req.Days,
			EffectiveFrom: req.EffectiveFrom,
		}, s.timezone, s.nowFn())
		if err != nil {
			return err
		}
		calVerID, err := s.repo.InsertCalendarVersion(ctx, tx, workCenterID, req.EffectiveFrom, req.Days)
		if err != nil {
			return err
		}
		// Атомарное применение (#61): задетые планы инвалидировались строками
		// журнала plan_change с commandId команды и ссылкой на новую версию
		// календаря. При len(affected)==0 инвалидирования нет (no-op повторы).
		var changeIds []string
		if len(affected) > 0 {
			if changeIds, err = invalidateAffectedPlans(ctx, tx, s.changes, affected,
				commandId, workCenterID, &calVerID); err != nil {
				return err
			}
		}
		updated, err := s.wc.TouchVersion(ctx, tx, workCenterID)
		if err != nil {
			return err
		}
		revision, err := s.planning.IncrementPlanningRevision(ctx, tx)
		if err != nil {
			return err
		}
		resp = model.CalendarApplyResponse{
			WorkCenterID:     workCenterID,
			Version:          updated.Version,
			PlanningRevision: revision,
			AffectedPlans:    affected,
			ChangeIds:        changeIds,
		}
		return nil
	})
	if err != nil {
		return nil, err
	}
	return &resp, nil
}

// Availability — GET /api/work-centers/{id}/availability?from=&to=.
// Раскрывает версии календаря в конкретные даты [from..to] включительно
// в s.timezone (для даты D действует последняя версия с effective_from <= D);
// занятость заказами НЕ вычитается. Архивный станок: окна обрезаются
// archived_at — прошлый фонд сохраняется, будущего после отключения нет.
// Нет станка -> ErrNotFound (404); from > to -> ErrInvalidDate (400).
func (s *Schedule) Availability(ctx context.Context, workCenterID int64, from, to model.Date) (*model.AvailabilityResponse, error) {
	if from.Time().After(to.Time()) {
		return nil, model.ErrInvalidDate
	}
	wc, err := s.repo.GetWorkCenterByID(ctx, workCenterID)
	if err != nil {
		return nil, err
	}
	versions, err := s.repo.GetCalendarVersions(ctx, workCenterID, from, to)
	if err != nil {
		return nil, fmt.Errorf("load calendar versions of wc %d: %w", workCenterID, err)
	}

	intervals := make([]model.AvailabilityInterval, 0)
	for _, w := range ExpandCalendar(versions, from.Time(), to.Time(), s.timezone) {
		end := w.end
		if !wc.Active && wc.ArchivedAt != nil && w.end.After(*wc.ArchivedAt) {
			// Новые рабочие окна обрезаются моментом archived_at.
			if !w.start.Before(*wc.ArchivedAt) {
				continue // окно целиком после отключения
			}
			end = *wc.ArchivedAt
		}
		if end.After(w.start) {
			intervals = append(intervals, model.AvailabilityInterval{StartAt: w.start, EndAt: end})
		}
	}
	return &model.AvailabilityResponse{
		WorkCenterID: workCenterID,
		Timezone:     s.timezone.String(),
		Intervals:    intervals,
	}, nil
}

// GeneralSchedule — GET /api/schedule?from=&to= (общий Гант). Учитываются
// только операции активных планов (PROPOSED/ACCEPTED). Расширения #63:
// фильтры workCenterId/operationType (совместные; по типу — уникальные
// станки с этим типом и ВСЯ их занятость), planStatus у операций,
// workingIntervals станка (фонд внутри периода), timezone/planningRevision/
// calculatedAt. Снимок читается одной read-транзакцией — старый календарь
// не смешивается с новыми планами. Операции отдаются исходными интервалами
// (деление на дни делает фронт), scheduledOperationId не меняется.
func (s *Schedule) GeneralSchedule(ctx context.Context, from, to time.Time,
	filters model.UtilizationFilters) (*model.ScheduleResponse, error) {
	if from.After(to) || from.Equal(to) {
		return nil, model.ErrInvalidDate
	}
	revision, input, err := s.loadUtilizationSnapshot(ctx, from, to, filters)
	if err != nil {
		return nil, fmt.Errorf("load gantt snapshot: %w", err)
	}
	if filters.WorkCenterID > 0 && len(input.WorkCenters) == 0 {
		return nil, model.ErrNotFound // неизвестный станок
	}

	opsByWC := make(map[int64][]model.ScheduledOperationView)
	for _, op := range input.Operations {
		opsByWC[op.ScheduledOperation.WorkCenterID] =
			append(opsByWC[op.ScheduledOperation.WorkCenterID], op)
	}

	resp := &model.ScheduleResponse{
		From:             from,
		To:               to,
		Timezone:         s.timezone.String(),
		PlanningRevision: revision,
		CalculatedAt:     s.nowFn(),
	}
	// Станки сортируются по id (SQL отдаёт по id).
	for _, wc := range input.WorkCenters {
		gwc := model.ScheduleWorkCenterResponse{
			WorkCenterID:    wc.ID,
			WorkCenterCode:  wc.Code,
			WorkCenterTitle: wc.Title,
			Operations:      make([]model.ScheduleOperationResponse, 0),
		}
		for _, w := range workingWindows(input, wc, from, to, s.timezone) {
			gwc.WorkingIntervals = append(gwc.WorkingIntervals,
				model.AvailabilityInterval{StartAt: w.start, EndAt: w.end})
		}
		if gwc.WorkingIntervals == nil {
			gwc.WorkingIntervals = []model.AvailabilityInterval{} // JSON [] вместо null
		}
		for _, v := range opsByWC[wc.ID] {
			gwc.Operations = append(gwc.Operations, model.ScheduleOperationResponse{
				ScheduledOperationID: v.ScheduledOperation.ID,
				OrderID:              v.OrderID,
				OrderItemID:          v.OrderItemID,
				ProductID:            v.ProductID,
				OperationType:        v.ScheduledOperation.OperationType,
				SequenceNumber:       v.ScheduledOperation.SequenceNumber,
				StartAt:              v.ScheduledOperation.StartAt,
				FinishAt:             v.ScheduledOperation.FinishAt,
				PlanStatus:           v.PlanStatus,
			})
		}
		resp.WorkCenters = append(resp.WorkCenters, gwc)
	}
	if resp.WorkCenters == nil {
		resp.WorkCenters = []model.ScheduleWorkCenterResponse{} // JSON [] вместо null
	}
	return resp, nil
}

// Utilization — GET /api/utilization?from=&to=... (#63): загрузка выбранных
// станков за период. Период [from, to), from < to, максимум 366*24 ч.
// Один расчёт для экрана планировщика и отчёта 1С (через Java). Снимок —
// read-транзакция; расчёт — чистые функции CalculateUtilization.
// Ошибки: 400 (кривой период/тип), 404 (неизвестный станок), 409
// SCHEDULE_INCONSISTENT (пересечение операций / операция вне фонда).
func (s *Schedule) Utilization(ctx context.Context, from, to time.Time,
	filters model.UtilizationFilters) (*model.UtilizationResponse, error) {

	if err := model.ValidateUtilizationPeriod(from, to); err != nil {
		return nil, err
	}
	if filters.OperationType != "" && !filters.OperationType.IsValid() {
		return nil, fmt.Errorf("%w: unknown operationType %q",
			model.ErrInvalidOperationTypes, filters.OperationType)
	}

	revision, input, err := s.loadUtilizationSnapshot(ctx, from, to, filters)
	if err != nil {
		return nil, fmt.Errorf("load utilization snapshot: %w", err)
	}
	if filters.WorkCenterID > 0 && len(input.WorkCenters) == 0 {
		return nil, model.ErrNotFound // неизвестный станок
	}

	rows, totals, err := CalculateUtilization(input, from, to, s.timezone)
	if err != nil {
		return nil, err // *model.InconsistentScheduleError -> 409
	}
	if rows == nil {
		rows = []model.UtilizationWorkCenter{} // JSON [] вместо null
	}
	return &model.UtilizationResponse{
		From:             from,
		To:               to,
		Timezone:         s.timezone.String(),
		PlanningRevision: revision,
		CalculatedAt:     s.nowFn(),
		WorkCenters:      rows,
		Totals:           totals,
	}, nil
}

// WorkCenterUtilizationDays — GET /api/work-centers/{id}/utilization/days
// (#63): детализация загрузки станка по дням в timezone проекта. Тот же
// заголовок периода/revision; дни с нулевым фондом возвращаются явно,
// у крайних дней периода учитывается только часть суток. Дневные секунды
// сходятся с итогом за период (Totals).
func (s *Schedule) WorkCenterUtilizationDays(ctx context.Context, workCenterID int64,
	from, to time.Time) (*model.WorkCenterUtilizationDaysResponse, error) {

	if err := model.ValidateUtilizationPeriod(from, to); err != nil {
		return nil, err
	}
	revision, input, err := s.loadUtilizationSnapshot(ctx, from, to,
		model.UtilizationFilters{WorkCenterID: workCenterID})
	if err != nil {
		return nil, fmt.Errorf("load utilization days snapshot: %w", err)
	}
	if len(input.WorkCenters) == 0 {
		return nil, model.ErrNotFound // нет станка
	}
	wc := input.WorkCenters[0]

	ops := make([]model.ScheduledOperationView, 0)
	for _, op := range input.Operations {
		if op.ScheduledOperation.WorkCenterID == workCenterID {
			ops = append(ops, op)
		}
	}
	days, totals, err := AggregateUtilizationByDay(input, wc, ops, from, to, s.timezone)
	if err != nil {
		return nil, err
	}
	if days == nil {
		days = []model.UtilizationDay{} // JSON [] вместо null
	}
	return &model.WorkCenterUtilizationDaysResponse{
		WorkCenterID:     wc.ID,
		WorkCenterCode:   wc.Code,
		WorkCenterTitle:  wc.Title,
		From:             from,
		To:               to,
		Timezone:         s.timezone.String(),
		PlanningRevision: revision,
		CalculatedAt:     s.nowFn(),
		Days:             days,
		Totals:           totals,
	}, nil
}
