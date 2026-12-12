package repository

import (
	"context"
	"errors"
	"fmt"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/domninivan/project__K/GoBackend/internal/port"
)

// PlanningState — singleton planning_state (id=1): общий lock всех изменяющих
// мощности команд и монотонный revision расчётного состояния.
// Порядок блокировок: planning_state -> work_center -> production_plan.
type PlanningState struct{ pool *pgxpool.Pool }

func NewPlanningState(pool *pgxpool.Pool) *PlanningState {
	return &PlanningState{pool: pool}
}

// LockPlanningState — FOR UPDATE по singleton. Любая изменяющая мощности
// команда начинает транзакцию с этого lock: параллельные команды
// сериализуются, два расчёта не закоммитятся на одно окно.
func (r *PlanningState) LockPlanningState(ctx context.Context, tx port.Tx) error {
	var (
		id       int64
		revision int64
	)
	err := tx.QueryRow(ctx, `
		SELECT id, revision FROM planning_state WHERE id = 1 FOR UPDATE
	`).Scan(&id, &revision)
	if errors.Is(err, pgx.ErrNoRows) {
		return fmt.Errorf("planning_state singleton missing")
	}
	if err != nil {
		return fmt.Errorf("lock planning_state: %w", err)
	}
	return nil
}

// IncrementPlanningRevision — версия расчётного состояния +1; вызывается
// в транзакции, записывающей станок/календарь/резервы. Возвращает новое
// значение revision (попадает в ответы CalendarApplyResponse и др.).
func (r *PlanningState) IncrementPlanningRevision(ctx context.Context, tx port.Tx) (int64, error) {
	var revision int64
	if err := tx.QueryRow(ctx, `
		UPDATE planning_state
		   SET revision = revision + 1
		 WHERE id = 1
		RETURNING revision
	`).Scan(&revision); err != nil {
		return 0, fmt.Errorf("increment planning_state.revision: %w", err)
	}
	return revision, nil
}

// CurrentRevision — текущее revision без блокировки (для чтений/ответов).
func (r *PlanningState) CurrentRevision(ctx context.Context) (int64, error) {
	var revision int64
	err := r.pool.QueryRow(ctx, `
		SELECT revision FROM planning_state WHERE id = 1
	`).Scan(&revision)
	if err != nil {
		return 0, fmt.Errorf("read planning_state.revision: %w", err)
	}
	return revision, nil
}

// CurrentRevisionTx — revision внутри ЗАДАННОЙ транзакции (#63): для
// read-снимка загрузки revision обязан читаться тем же снапшотом, что и
// станки/календари/операции, иначе ответ отстанет или забежит вперёд.
func (r *PlanningState) CurrentRevisionTx(ctx context.Context, tx port.Tx) (int64, error) {
	var revision int64
	err := tx.QueryRow(ctx, `
		SELECT revision FROM planning_state WHERE id = 1
	`).Scan(&revision)
	if err != nil {
		return 0, fmt.Errorf("read planning_state.revision (tx): %w", err)
	}
	return revision, nil
}
