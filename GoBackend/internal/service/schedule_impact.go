package service

import (
	"context"
	"fmt"
	"sort"
	"time"

	"github.com/domninivan/project__K/GoBackend/internal/model"
	"github.com/domninivan/project__K/GoBackend/internal/port"
)

// Причины инвалидации (журнал plan_change, #61). В #59 используются для
// описания затронутых планов; применение пока запрещено целиком (409).
const (
	ReasonCalendarChanged      = "CALENDAR_CHANGED"
	ReasonWorkCenterArchived   = "WORK_CENTER_ARCHIVED"
	ReasonOperationTypeRemoved = "OPERATION_TYPE_REMOVED"
)

// ProposedCapacityConfig — предлагаемое состояние мощностей станка,
// относительно которого ищутся нарушенные планы.
type ProposedCapacityConfig struct {
	// Archive — полное отключение станка: затронуты все будущие назначения.
	Archive bool
	// Days — новый недельный календарь (смена календаря / PUT schedule).
	Days []model.ScheduleDay
	// RemovedTypes — типы операций, удаляемые со станка (PUT станка).
	RemovedTypes []model.OperationType
	// EffectiveFrom — дата, с которой действует предлагаемый календарь.
	EffectiveFrom model.Date
}

// CapacityImpactSource — источник операций активных планов станка
// (реализация repository.Plan.FindActiveOperationsForImpact). exec — пул
// для preview или tx для применения: решение принимается в том же снапшоте,
// в котором затем пишем.
type CapacityImpactSource interface {
	FindActiveOperationsForImpact(ctx context.Context, exec port.Tx, workCenterID int64, from time.Time) ([]model.ScheduledOperationView, error)
}

// IsCoveredByWorkingWindows — полностью ли интервал операции покрыт
// объединением рабочих окон. Частичное покрытие = не покрыт (кусок операции
// вне рабочих окон план недопустим).
func IsCoveredByWorkingWindows(start, finish time.Time, windows []timeWindow) bool {
	if !finish.After(start) {
		return true // пустой интервал покрывать нечем
	}
	merged := mergeWindows(windows)
	cur := start
	for _, w := range merged {
		if w.start.After(cur) {
			return false // дыра до w.start
		}
		if w.end.After(cur) {
			cur = w.end
		}
		if !cur.Before(finish) {
			return true
		}
	}
	return !cur.Before(finish)
}

// FindAffectedPlans — чисто-оркестрационная функция (#59/#61): какие
// PROPOSED/ACCEPTED-планы станка нарушаются предлагаемой конфигурацией.
//
// Правила:
//   - кандидаты — операции станка с finish_at > now (прошлое не трогаем);
//   - Archive: затронуты все будущие назначения (WORK_CENTER_ARCHIVED);
//   - смена календаря: проверяется только часть операции после effectiveFrom
//     (в МСК); она должна полностью покрываться объединением новых рабочих
//     окон (CALENDAR_CHANGED);
//   - удаление operationType: будущие операции только удалённого типа
//     (OPERATION_TYPE_REMOVED);
//   - расширение смены и смена названия не инвалидируют допустимый план;
//   - затронутый план с planned_start_at <= now -> model.ErrPlanAlreadyStarted
//     (409, до любых изменений; временная защита по плановому началу);
//   - план затрагивается ЦЕЛИКОМ, даже если конфликтует одна операция;
//   - affectedPlanId уникальны, результат по возрастанию planID.
//
// exec — пул (preview) или tx (применение под lock).
func FindAffectedPlans(ctx context.Context, exec port.Tx, src CapacityImpactSource,
	workCenterID int64, cfg ProposedCapacityConfig, tz *time.Location, now time.Time) ([]model.AffectedPlan, error) {
	ops, err := src.FindActiveOperationsForImpact(ctx, exec, workCenterID, now)
	if err != nil {
		return nil, fmt.Errorf("load active operations for impact: %w", err)
	}

	affectedByPlan := make(map[int64]model.AffectedPlan)
	var order []int64
	planStart := make(map[int64]*time.Time)

	for _, v := range ops {
		op := v.ScheduledOperation
		reason, ok := affectedReason(op, cfg, tz)
		if !ok {
			continue
		}
		if _, seen := affectedByPlan[v.PlanID]; !seen {
			affectedByPlan[v.PlanID] = model.AffectedPlan{PlanID: v.PlanID, OrderID: v.OrderID, Reason: reason}
			order = append(order, v.PlanID)
			planStart[v.PlanID] = v.PlanPlannedStartAt
		}
	}

	// Временная защита по плановому началу: начавшийся план не пересчитываем
	// по вымышленным остаткам; до #61 — запрет любых изменений.
	for _, id := range order {
		if st := planStart[id]; st != nil && !st.After(now) {
			return nil, fmt.Errorf("%w: plan %d started at %s", model.ErrPlanAlreadyStarted, id, st.Format(time.RFC3339))
		}
	}

	sort.Slice(order, func(i, j int) bool { return order[i] < order[j] })
	out := make([]model.AffectedPlan, 0, len(order))
	for _, id := range order {
		out = append(out, affectedByPlan[id])
	}
	return out, nil
}

// affectedReason — нарушает ли операция предлагаемая конфигурация
// и с какой причиной. ok=false — операция остаётся допустимой.
// cfg.Days == nil означает "календарь не меняется" (снятая проверка);
// Days == [] — осознанное закрытие недели (полностью нерабочая).
func affectedReason(op model.ScheduledOperation, cfg ProposedCapacityConfig, tz *time.Location) (string, bool) {
	if cfg.Archive {
		return ReasonWorkCenterArchived, true
	}

	// Операции удаляемого типа нарушаются независимо от календаря.
	for _, t := range cfg.RemovedTypes {
		if op.OperationType == t {
			return ReasonOperationTypeRemoved, true
		}
	}

	if cfg.Days == nil {
		return "", false // календарь не меняется
	}

	// Смена календаря: только часть операции после effectiveFrom (в МСК).
	if cfg.EffectiveFrom.IsZero() {
		return "", false
	}
	cut := time.Date(cfg.EffectiveFrom.Time().Year(), cfg.EffectiveFrom.Time().Month(), cfg.EffectiveFrom.Time().Day(), 0, 0, 0, 0, tz)
	start := op.StartAt
	if start.Before(cut) {
		start = cut
	}
	if !op.FinishAt.After(start) {
		return "", false // операция целиком до даты вступления
	}
	windows := ExpandCalendar(
		[]model.CalendarVersion{{EffectiveFrom: cfg.EffectiveFrom, Days: cfg.Days}},
		start, op.FinishAt, tz)
	if IsCoveredByWorkingWindows(start, op.FinishAt, windows) {
		return "", false // новая конфигурация покрывает операцию
	}
	return ReasonCalendarChanged, true
}
