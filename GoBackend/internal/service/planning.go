package service

import (
	"context"

	"github.com/domninivan/project__K/GoBackend/internal/port"
)

// PlanningStateControl — управление singleton planning_state глазами
// сервисов (реализация repository.PlanningState). Любая изменяющая мощности
// команда начинает транзакцию с LockPlanningState и завершает запись
// инкрементом revision.
type PlanningStateControl interface {
	LockPlanningState(ctx context.Context, tx port.Tx) error
	IncrementPlanningRevision(ctx context.Context, tx port.Tx) (int64, error)
}
