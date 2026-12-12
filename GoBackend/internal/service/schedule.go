package service

import (
	"context"
	"fmt"
	"sort"
	"time"

	"github.com/domninivan/project__K/GoBackend/internal/model"
	"github.com/domninivan/project__K/GoBackend/internal/port"
)

// ScheduleRepository — зависимости для расписаний и Ганта
// (реализация repository.Schedule). После миграции 000006 старая таблица
// work_center_schedule удалена: чтения идут через версионный календарь.
type ScheduleRepository interface {
	GetWorkCenterByID(ctx context.Context, workCenterID int64) (*model.WorkCenter, error)
	GetWorkCenterDays(ctx context.Context, workCenterID int64, onDate model.Date) ([]model.ScheduleDay, error)
	GetCalendarVersions(ctx context.Context, workCenterID int64, from, to model.Date) ([]model.CalendarVersion, error)
	HasCalendarVersionOn(ctx context.Context, exec port.Tx, workCenterID int64, date model.Date) (bool, error)
	InsertCalendarVersion(ctx context.Context, tx port.Tx, workCenterID int64, date model.Date, days []model.ScheduleDay) (int64, error)
	GetBusyOperationsView(ctx context.Context, from, to time.Time) ([]model.ScheduledOperationView, error)
}

// Schedule — версионные календари, календарная доступность и общий Гант.
type Schedule struct {
	repo     ScheduleRepository
	wc       WorkCenterRepository // LockByID/TouchVersion: календарь — свойство станка
	planning PlanningStateControl
	impact   CapacityImpactSource
	changes  PlanChangeJournal // журнал plan_change + инвалидирование планов (#61)
	db       TxManager
	timezone *time.Location // cfg.Timezone, напр. Europe/Moscow
	nowFn    func() time.Time
}

func NewSchedule(repo ScheduleRepository, wc WorkCenterRepository, planning PlanningStateControl,
	impact CapacityImpactSource, changes PlanChangeJournal, db TxManager, timezone *time.Location) *Schedule {
	return &Schedule{repo: repo, wc: wc, planning: planning, impact: impact, changes: changes,
		db: db, timezone: timezone, nowFn: time.Now}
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
	if _, err := s.repo.GetWorkCenterByID(ctx, workCenterID); err != nil {
		return nil, err // ErrNotFound -> 404; станок проверяем до чтения дней
	}
	days, err := s.repo.GetWorkCenterDays(ctx, workCenterID, s.todayDate())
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

// GeneralSchedule — GET /api/schedule?from=&to= (Гант). Отдаёт
// model.ScheduleResponse, сгруппированный по workCenterId. Учитываются
// только операции активных планов (PROPOSED/ACCEPTED) — фильтр в SQL.
// Расширения #63 (фильтры, planStatus, workingIntervals) — отдельная задача.
func (s *Schedule) GeneralSchedule(ctx context.Context, from, to time.Time) (*model.ScheduleResponse, error) {
	if from.After(to) {
		return nil, model.ErrInvalidDate
	}
	views, err := s.repo.GetBusyOperationsView(ctx, from, to)
	if err != nil {
		return nil, fmt.Errorf("load schedule operations: %w", err)
	}

	// Группировка по станкам; SQL отдаёт по work_center_id, start_at,
	// но порядок станков гарантируем сами (сортировка по id), а операции
	// внутри станка идут в порядке выборки.
	resp := &model.ScheduleResponse{From: from, To: to}
	order := make([]int64, 0)
	byWC := make(map[int64]*model.ScheduleWorkCenterResponse)
	for _, v := range views {
		wc, ok := byWC[v.ScheduledOperation.WorkCenterID]
		if !ok {
			wc = &model.ScheduleWorkCenterResponse{
				WorkCenterID:    v.ScheduledOperation.WorkCenterID,
				WorkCenterCode:  v.WorkCenterCode,
				WorkCenterTitle: v.WorkCenterTitle,
				Operations:      make([]model.ScheduleOperationResponse, 0),
			}
			byWC[wc.WorkCenterID] = wc
			order = append(order, wc.WorkCenterID)
		}
		wc.Operations = append(wc.Operations, model.ScheduleOperationResponse{
			ScheduledOperationID: v.ScheduledOperation.ID,
			OrderID:              v.OrderID,
			OrderItemID:          v.OrderItemID,
			ProductID:            v.ProductID,
			OperationType:        v.ScheduledOperation.OperationType,
			SequenceNumber:       v.ScheduledOperation.SequenceNumber,
			StartAt:              v.ScheduledOperation.StartAt,
			FinishAt:             v.ScheduledOperation.FinishAt,
		})
	}
	sort.Slice(order, func(i, j int) bool { return order[i] < order[j] })
	for _, id := range order {
		resp.WorkCenters = append(resp.WorkCenters, *byWC[id])
	}
	if resp.WorkCenters == nil {
		resp.WorkCenters = []model.ScheduleWorkCenterResponse{} // JSON [] вместо null
	}
	return resp, nil
}
