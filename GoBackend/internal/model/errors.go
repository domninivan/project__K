package model

import "errors"

var (
	ErrNotFound = errors.New("not found")
	ErrConflict = errors.New("conflict")

	ErrInvalidDate             = errors.New("invalid date: not a real calendar date")
	ErrInvalidScheduleDay      = errors.New("invalid schedule day: startTime must be before endTime")
	ErrInvalidStatusTransition = errors.New("invalid status transition")
	ErrPlanNotReschedulable    = errors.New("order has accepted plan")
	ErrNoFreeWindow            = errors.New("no work center with working days in schedule")
	ErrInvalidPlanningRequest  = errors.New("invalid planning request")

	// Задача #59: версии станков и версионный календарь.
	ErrVersionConflict       = errors.New("version conflict: expectedVersion does not match")  // 409
	ErrArchived              = errors.New("work center is archived")                           // 409
	ErrPastEffectiveFrom     = errors.New("effectiveFrom must not be before the current date") // 400
	ErrActivePlansAffected   = errors.New("active plans affected by capacity change")          // 409 (до #61)
	ErrInvalidCommandId      = errors.New("invalid commandId: UUID v4 expected")               // 400
	ErrInvalidOperationTypes = errors.New("invalid operation types")                           // 400
	ErrEmptyOperationTypes   = errors.New("empty operation types are not allowed")             // 400
	ErrPlanAlreadyStarted    = errors.New("plan already started")                              // 409
)

// PlansAffectedError — ошибка применения изменяющей мощности команды
// (#59: 409 ACTIVE_PLANS_AFFECTED без изменения БД; #61 заменит
// инвалидированием). Несёт список затронутых планов для ответа.
type PlansAffectedError struct {
	Plans []AffectedPlan
}

func (e *PlansAffectedError) Error() string {
	return "active plans affected by capacity change"
}

// ValidateUUID — канонический формат UUID (8-4-4-4-12 hex). Используется
// для commandId новых команд (#59+); версия не ограничивается.
func ValidateUUID(s string) error {
	if len(s) != 36 {
		return ErrInvalidCommandId
	}
	for i, r := range s {
		switch i {
		case 8, 13, 18, 23:
			if r != '-' {
				return ErrInvalidCommandId
			}
		default:
			if !((r >= '0' && r <= '9') || (r >= 'a' && r <= 'f') || (r >= 'A' && r <= 'F')) {
				return ErrInvalidCommandId
			}
		}
	}
	return nil
}

// CodeError — код доменной ошибки для нового формата ответа {code,message,...}
// (только новые методы #59+; существующие эндпоинты сохраняют {"error": ...}).
func CodeError(err error) string {
	switch {
	case errors.Is(err, ErrVersionConflict):
		return "VERSION_CONFLICT"
	case errors.Is(err, ErrActivePlansAffected):
		return "ACTIVE_PLANS_AFFECTED"
	case errors.Is(err, ErrPlanAlreadyStarted):
		return "PLAN_ALREADY_STARTED"
	case errors.Is(err, ErrArchived):
		return "WORK_CENTER_ARCHIVED"
	case errors.Is(err, ErrInvalidScheduleDay),
		errors.Is(err, ErrPastEffectiveFrom),
		errors.Is(err, ErrInvalidCommandId),
		errors.Is(err, ErrInvalidOperationTypes),
		errors.Is(err, ErrEmptyOperationTypes),
		errors.Is(err, ErrInvalidDate):
		return "INVALID_REQUEST"
	case errors.Is(err, ErrNotFound):
		return "NOT_FOUND"
	default:
		return "CONFLICT"
	}
}
