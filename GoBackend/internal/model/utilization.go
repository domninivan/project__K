package model

import (
	"fmt"
	"time"
)

// Модели загрузки за период и общего Ганта (задача #63, миграций нет:
// читаются существующие work_center, work_center_calendar_version/day,
// production_plan/_item, scheduled_operation, planning_state).

// UtilizationFilters — фильтры загрузки/Ганта (совместные). Нулевые
// значения = «все»: WorkCenterID 0 — все станки, OperationType "" — все
// типы. Фильтр по operationType отбирает уникальные станки с этим типом
// и учитывает ВСЮ занятость этих станков (не только этот тип).
type UtilizationFilters struct {
	WorkCenterID  int64
	OperationType OperationType
}

// UtilizationInput — снимок мира для расчёта загрузки, прочитанный ОДНОЙ
// транзакцией (READ ONLY REPEATABLE READ): станки, версии календаря и
// активные операции не могут «разъехаться» между собой.
type UtilizationInput struct {
	WorkCenters []WorkCenter
	// Versions[workCenterID] — версии календаря, релевантные периоду
	// (включая действующую перед from); станок без версий = пустой слайс.
	Versions map[int64][]CalendarVersion
	// Operations — операции активных планов (PROPOSED/ACCEPTED),
	// пересекающие период; PlanStatus у view заполнен.
	Operations []ScheduledOperationView
}

// UtilizationTotals — секунды фонда и занятости. Секунды целые, без
// промежуточного округления; utilizationPercent считается в конце и
// округляется до 2 знаков только в DTO; при нулевом фонде — null.
type UtilizationTotals struct {
	AvailableSeconds   int64    `json:"availableSeconds"`
	AcceptedSeconds    int64    `json:"acceptedSeconds"`
	ProposedSeconds    int64    `json:"proposedSeconds"`
	FreeSeconds        int64    `json:"freeSeconds"`
	UtilizationPercent *float64 `json:"utilizationPercent"`
}

// UtilizationWorkCenter — строка загрузки одного станка за период
// (та же строка идёт в отчёт 1С через Java; имён и контактов менеджеров
// здесь нет и не будет).
type UtilizationWorkCenter struct {
	WorkCenterID    int64  `json:"workCenterId"`
	WorkCenterCode  string `json:"workCenterCode"`
	WorkCenterTitle string `json:"workCenterTitle"`
	UtilizationTotals
}

// UtilizationResponse — ответ GET /api/utilization. Станки отсортированы
// по code/id; пустой список — [] (не null); нули возвращаются явно.
type UtilizationResponse struct {
	From             time.Time               `json:"from"`
	To               time.Time               `json:"to"`
	Timezone         string                  `json:"timezone"`
	PlanningRevision int64                   `json:"planningRevision"`
	CalculatedAt     time.Time               `json:"calculatedAt"`
	WorkCenters      []UtilizationWorkCenter `json:"workCenters"`
	Totals           UtilizationTotals       `json:"totals"`
}

// UtilizationDay — загрузка станка за один календарный день (в timezone
// проекта). У крайних дней периода учитывается только часть суток внутри
// [from, to). День с нулевым фондом тоже возвращается (percent null).
type UtilizationDay struct {
	Date string `json:"date"` // YYYY-MM-DD в timezone проекта
	UtilizationTotals
}

// WorkCenterUtilizationDaysResponse — ответ GET
// /api/work-centers/{id}/utilization/days: тот же заголовок периода/revision,
// детализация по дням и итог за период (сумма дней).
type WorkCenterUtilizationDaysResponse struct {
	WorkCenterID     int64             `json:"workCenterId"`
	WorkCenterCode   string            `json:"workCenterCode"`
	WorkCenterTitle  string            `json:"workCenterTitle"`
	From             time.Time         `json:"from"`
	To               time.Time         `json:"to"`
	Timezone         string            `json:"timezone"`
	PlanningRevision int64             `json:"planningRevision"`
	CalculatedAt     time.Time         `json:"calculatedAt"`
	Days             []UtilizationDay  `json:"days"`
	Totals           UtilizationTotals `json:"totals"`
}

// InconsistentScheduleError — данные «сломанного» расписания: пересечение
// активных операций одного станка или операция вне рабочих окон.
// Возвращается как 409 SCHEDULE_INCONSISTENT с planId/scheduledOperationId;
// обрезкой до 100% такие данные не маскируются.
type InconsistentScheduleError struct {
	PlanID               int64
	ScheduledOperationID int64
	Reason               string
}

func (e *InconsistentScheduleError) Error() string {
	return fmt.Sprintf("SCHEDULE_INCONSISTENT: %s (planId=%d, scheduledOperationId=%d)",
		e.Reason, e.PlanID, e.ScheduledOperationID)
}

func (e *InconsistentScheduleError) Unwrap() error { return ErrScheduleInconsistent }

// ValidateUtilizationPeriod — правила периода [from, to): from < to,
// максимум 366*24 часов (год с високосным днём). Ошибки -> 400.
func ValidateUtilizationPeriod(from, to time.Time) error {
	if !from.Before(to) {
		return fmt.Errorf("%w: utilization period must satisfy from < to", ErrInvalidDate)
	}
	if to.Sub(from) > 366*24*time.Hour {
		return fmt.Errorf("%w: utilization period longer than 366 days", ErrInvalidDate)
	}
	return nil
}
