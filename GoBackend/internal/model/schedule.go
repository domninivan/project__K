package model

import (
	"fmt"
	"time"
)

// ScheduleDay — один рабочий день недели версии календаря.
// Нет строки на день недели = выходной; версия без day-строк —
// полностью нерабочая неделя.
type ScheduleDay struct {
	DayOfWeek int       `json:"dayOfWeek" binding:"min=1,max=7"` // Пн=1, Вс=7
	StartTime ClockTime `json:"startTime" binding:"required"`
	EndTime   ClockTime `json:"endTime"   binding:"required"`
}

// Validate — рабочий интервал должен быть непустым (start < end).
// Ночные смены (start > end, через полночь) пока отклоняются как 400.
func (d ScheduleDay) Validate() error {
	if d.StartTime.Minutes() >= d.EndTime.Minutes() {
		return fmt.Errorf("%w: day %d: startTime %s must be before endTime %s",
			ErrInvalidScheduleDay, d.DayOfWeek, d.StartTime, d.EndTime)
	}
	return nil
}

// ValidateDays — набор дней версии: дни 1..7 без повторов,
// каждый интервал непустой (start < end).
func ValidateDays(days []ScheduleDay) error {
	seen := make(map[int]struct{}, len(days))
	for _, d := range days {
		if d.DayOfWeek < 1 || d.DayOfWeek > 7 {
			return fmt.Errorf("%w: dayOfWeek %d out of 1..7", ErrInvalidScheduleDay, d.DayOfWeek)
		}
		if _, dup := seen[d.DayOfWeek]; dup {
			return fmt.Errorf("%w: duplicate dayOfWeek %d", ErrInvalidScheduleDay, d.DayOfWeek)
		}
		seen[d.DayOfWeek] = struct{}{}
		if err := d.Validate(); err != nil {
			return err
		}
	}
	return nil
}

// CalendarChangeRequest — вход POST /api/work-centers/{id}/schedule/preview
// и PUT /api/work-centers/{id}/schedule (одинаковое тело). Days допускает []
// (полностью нерабочая неделя). effectiveFrom не раньше текущей даты
// Europe/Moscow; на дату с существующей версией — 409, не перезаписывать.
type CalendarChangeRequest struct {
	CommandId       string        `json:"commandId"`
	ExpectedVersion int64         `json:"expectedVersion" binding:"required,min=1"`
	EffectiveFrom   Date          `json:"effectiveFrom"   binding:"required"`
	Days            []ScheduleDay `json:"days"`
}

// AffectedPlan — план, нарушаемый изменением мощностей (до #61 заполнение
// reason ограничено: все затронутые активные планы дают 409).
type AffectedPlan struct {
	PlanID  int64  `json:"planId"`
	OrderID int64  `json:"orderId"`
	Reason  string `json:"reason"`
}

// CalendarPreviewResponse — ответ POST /api/work-centers/{id}/schedule/preview.
// Preview ничего не записывает и не является бронью.
type CalendarPreviewResponse struct {
	WorkCenterID    int64          `json:"workCenterId"`
	ExpectedVersion int64          `json:"expectedVersion"`
	AffectedPlans   []AffectedPlan `json:"affectedPlans"`
}

// CalendarApplyResponse — ответ PUT /api/work-centers/{id}/schedule.
// changeIds заполняются с #61 (журнал plan_change); до тех пор — [].
type CalendarApplyResponse struct {
	WorkCenterID     int64          `json:"workCenterId"`
	Version          int64          `json:"version"`
	PlanningRevision int64          `json:"planningRevision"`
	AffectedPlans    []AffectedPlan `json:"affectedPlans"`
	ChangeIds        []string       `json:"changeIds"`
}

// WorkCenterScheduleResponse — ответ GET /api/work-centers/{id}/schedule:
// действующая (на текущую дату) версия календаря.
type WorkCenterScheduleResponse struct {
	WorkCenterID int64         `json:"workCenterId"`
	Timezone     string        `json:"timezone"` // из config.Timezone
	Days         []ScheduleDay `json:"days"`
}

// AvailabilityResponse — ответ GET /api/work-centers/{id}/availability.
// Календарное раскрытие версий; занятость заказами НЕ вычитается.
type AvailabilityResponse struct {
	WorkCenterID int64                  `json:"workCenterId"`
	Timezone     string                 `json:"timezone"`
	Intervals    []AvailabilityInterval `json:"intervals"`
}

// AvailabilityInterval — рабочий интервал конкретной даты.
type AvailabilityInterval struct {
	StartAt time.Time `json:"startAt"` // RFC3339 со смещением, напр. +03:00
	EndAt   time.Time `json:"endAt"`
}

// CalendarVersion — одна версия недельного календаря станка
// (строка work_center_calendar_version + её day-строки).
type CalendarVersion struct {
	ID            int64
	WorkCenterID  int64
	EffectiveFrom Date
	Days          []ScheduleDay
}
