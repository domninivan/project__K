package repository

import (
	"context"
	"errors"
	"fmt"

	"github.com/jackc/pgerrcode"
	"github.com/jackc/pgx/v5/pgconn"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/domninivan/project__K/GoBackend/internal/model"
	"github.com/domninivan/project__K/GoBackend/internal/port"
)

// PlanChange — журнал plan_change и перевод планов в INVALIDATED
// (миграция 000007, #61). Методы записи принимают tx port.Tx: инвалидирование
// выполняется В ТОЙ ЖЕ транзакции, что и изменяющая мощность команда
// (календарь/архив/типы станка) — либо всё, либо ничего.
type PlanChange struct{ pool *pgxpool.Pool }

func NewPlanChange(pool *pgxpool.Pool) *PlanChange {
	return &PlanChange{pool: pool}
}

// InvalidatePlans — атомарный CAS-перевод планов в INVALIDATED одним
// UPDATE: меняются только планы, всё ещё находящиеся в PROPOSED/ACCEPTED
// (список затронутых собран под тем же lock, но страховка от гонки лишней
// не бывает). Возвращает число изменённых строк; сервис сверяет его с
// размером списка — расхождение означает конфликт (409).
func (r *PlanChange) InvalidatePlans(ctx context.Context, tx port.Tx, planIDs []int64) (int, error) {
	if len(planIDs) == 0 {
		return 0, nil
	}
	var n int
	err := tx.QueryRow(ctx, `
		WITH upd AS (
			UPDATE production_plan
			   SET status = 'INVALIDATED', updated_at = now()
			 WHERE id = ANY($1)
			   AND status IN ('PROPOSED', 'ACCEPTED')
			RETURNING id
		)
		SELECT count(*) FROM upd
	`, planIDs).Scan(&n)
	if err != nil {
		return 0, fmt.Errorf("invalidate production_plan rows: %w", err)
	}
	return n, nil
}

// InsertPlanChange — строка журнала plan_change (внутри tx команды).
// Нарушение UNIQUE (command_id, plan_id) — повтор команды по тому же плану —
// разворачивается в ErrConflict (страховка: обычно повтор команды вообще не
// находит затронутых планов, т.к. они уже INVALIDATED).
func (r *PlanChange) InsertPlanChange(ctx context.Context, tx port.Tx, ch *model.PlanChange) (int64, error) {
	err := tx.QueryRow(ctx, `
		INSERT INTO plan_change
			(plan_id, command_id, change_type, old_status, new_status,
			 old_planned_start_at, old_planned_finish_at,
			 work_center_id, calendar_version_id)
		VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9)
		RETURNING id, created_at
	`,
		ch.PlanID, ch.CommandId, ch.ChangeType, ch.OldStatus, ch.NewStatus,
		ch.OldPlannedStartAt, ch.OldPlannedFinishAt,
		ch.WorkCenterID, ch.CalendarVersionID,
	).Scan(&ch.ID, &ch.CreatedAt)
	if err != nil {
		var pgErr *pgconn.PgError
		if errors.As(err, &pgErr) && pgErr.Code == pgerrcode.UniqueViolation {
			return 0, fmt.Errorf("%w: command %s already applied to plan %d (%s)",
				model.ErrConflict, ch.CommandId, ch.PlanID, pgErr.ConstraintName)
		}
		return 0, fmt.Errorf("insert plan_change: %w", err)
	}
	return ch.ID, nil
}

// GetChangesByPlanID — журнал изменений плана для GET /api/plans/{planId}/changes
// (план-чтения #61): строки по возрастанию id вместе с orderId шапки плана.
// Нет строк (или плана) -> пустой слайс; существование плана проверяет сервис.
func (r *PlanChange) GetChangesByPlanID(ctx context.Context, planID int64) ([]model.PlanChange, error) {
	rows, err := r.pool.Query(ctx, `
		SELECT pc.id, pc.plan_id, pp.external_order_id, pc.command_id,
		       pc.change_type, pc.old_status, pc.new_status,
		       pc.old_planned_start_at, pc.old_planned_finish_at,
		       pc.work_center_id, pc.calendar_version_id, pc.created_at
		  FROM plan_change pc
		  JOIN production_plan pp ON pp.id = pc.plan_id
		 WHERE pc.plan_id = $1
		 ORDER BY pc.id
	`, planID)
	if err != nil {
		return nil, fmt.Errorf("query plan_change: %w", err)
	}
	defer rows.Close()

	out := make([]model.PlanChange, 0)
	for rows.Next() {
		var (
			c       model.PlanChange
			orderID int64
			oldSt   string
			newSt   string
			calVer  *int64
		)
		if err := rows.Scan(&c.ID, &c.PlanID, &orderID, &c.CommandId,
			&c.ChangeType, &oldSt, &newSt,
			&c.OldPlannedStartAt, &c.OldPlannedFinishAt,
			&c.WorkCenterID, &calVer, &c.CreatedAt); err != nil {
			return nil, fmt.Errorf("scan plan_change: %w", err)
		}
		c.OldStatus = model.PlanStatus(oldSt)
		c.NewStatus = model.PlanStatus(newSt)
		c.CalendarVersionID = calVer
		c.OrderID = orderID
		out = append(out, c)
	}
	if err := rows.Err(); err != nil {
		return nil, fmt.Errorf("iterate plan_change: %w", err)
	}
	return out, nil
}
