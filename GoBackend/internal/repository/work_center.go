package repository

import (
	"context"
	"errors"
	"fmt"
	"time"

	"github.com/jackc/pgerrcode"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgconn"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/domninivan/project__K/GoBackend/internal/model"
	"github.com/domninivan/project__K/GoBackend/internal/port"
)

type WorkCenter struct{ pool *pgxpool.Pool }

func NewWorkCenter(pool *pgxpool.Pool) *WorkCenter {
	return &WorkCenter{pool: pool}
}

// wcColumns — колонки станка в порядке scanWorkCenter.
const wcColumns = `id, code, title, active, version, archived_at`

// scanWorkCenter — скан строки станка; нет строки -> model.ErrNotFound.
func scanWorkCenter(row port.Row) (*model.WorkCenter, error) {
	var wc model.WorkCenter
	err := row.Scan(&wc.ID, &wc.Code, &wc.Title, &wc.Active, &wc.Version, &wc.ArchivedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, model.ErrNotFound
	}
	if err != nil {
		return nil, fmt.Errorf("scan work_center: %w", err)
	}
	return &wc, nil
}

// loadOperationTypes — типы операций станка через тот же exec-объект
// (пул или транзакция): типы обязаны читаться в том же снапшоте, что и станок.
func loadOperationTypes(ctx context.Context, exec port.Tx, wcID int64) ([]string, error) {
	rows, err := exec.Query(ctx, `
		SELECT operation_type
		  FROM work_center_operation_type
		 WHERE work_center_id = $1
		 ORDER BY operation_type
	`, wcID)
	if err != nil {
		return nil, fmt.Errorf("query work_center_operation_type: %w", err)
	}
	defer rows.Close()

	out := make([]string, 0)
	for rows.Next() {
		var t string
		if err := rows.Scan(&t); err != nil {
			return nil, fmt.Errorf("scan work_center_operation_type: %w", err)
		}
		out = append(out, t)
	}
	if err := rows.Err(); err != nil {
		return nil, fmt.Errorf("iterate work_center_operation_type: %w", err)
	}
	return out, nil
}

// fetchWorkCenter — станок + типы операций через exec (пул или tx).
func (r *WorkCenter) fetchWorkCenter(ctx context.Context, exec port.Tx, id int64) (*model.WorkCenter, error) {
	wc, err := scanWorkCenter(exec.QueryRow(ctx, `
		SELECT `+wcColumns+` FROM work_center WHERE id = $1
	`, id))
	if err != nil {
		return nil, fmt.Errorf("get work_center by id: %w", err)
	}
	if wc.OperationTypes, err = loadOperationTypes(ctx, exec, id); err != nil {
		return nil, err
	}
	return wc, nil
}

// List — все станки (прежний контракт: без параметра — все строки,
// включая архивные). С version и archived_at после миграции 000006.
func (r *WorkCenter) List(ctx context.Context) ([]model.WorkCenter, error) {
	const q = `
		SELECT wc.id, wc.code, wc.title, wc.active, wc.version, wc.archived_at,
		       COALESCE(
		           array_agg(wcot.operation_type ORDER BY wcot.operation_type)
		           FILTER (WHERE wcot.operation_type IS NOT NULL),
		           '{}'
		       )
		  FROM work_center wc
		  LEFT JOIN work_center_operation_type wcot
		         ON wcot.work_center_id = wc.id
		 GROUP BY wc.id, wc.code, wc.title, wc.active, wc.version, wc.archived_at
		 ORDER BY wc.id
	`
	rows, err := r.pool.Query(ctx, q)
	if err != nil {
		return nil, fmt.Errorf("query work_centers: %w", err)
	}
	defer rows.Close()

	out := make([]model.WorkCenter, 0)
	for rows.Next() {
		var wc model.WorkCenter
		if err := rows.Scan(&wc.ID, &wc.Code, &wc.Title, &wc.Active, &wc.Version,
			&wc.ArchivedAt, &wc.OperationTypes); err != nil {
			return nil, fmt.Errorf("scan work_center: %w", err)
		}
		out = append(out, wc)
	}
	if err := rows.Err(); err != nil {
		return nil, fmt.Errorf("iterate work_centers: %w", err)
	}
	return out, nil
}

// GetByID — станок по id (вкл. version/archived_at/типы операций).
// Нет -> model.ErrNotFound (404).
func (r *WorkCenter) GetByID(ctx context.Context, id int64) (*model.WorkCenter, error) {
	return r.fetchWorkCenter(ctx, poolAdapter{pool: r.pool}, id)
}

// LockByID — блокировка конкретного станка под уже открытой транзакцией
// (порядок блокировок: planning_state -> work_center -> production_plan).
// Возвращает станок со свежими version/active/archived_at в снапшоте tx.
func (r *WorkCenter) LockByID(ctx context.Context, tx port.Tx, id int64) (*model.WorkCenter, error) {
	wc, err := scanWorkCenter(tx.QueryRow(ctx, `
		SELECT `+wcColumns+` FROM work_center WHERE id = $1 FOR UPDATE
	`, id))
	if err != nil {
		return nil, fmt.Errorf("lock work_center: %w", err)
	}
	return wc, nil
}

// Create — вставка станка и его типов операций ВНУТРИ переданной транзакции.
// Транзакцию открывает сервис (TxManager): тот же lock planning_state,
// что и у остальных изменяющих мощности команд. UNIQUE code -> ErrConflict.
func (r *WorkCenter) Create(ctx context.Context, tx port.Tx, req model.CreateWorkCenterRequest) (*model.WorkCenter, error) {
	wc, err := scanWorkCenter(tx.QueryRow(ctx, `
		INSERT INTO work_center (code, title, active)
		VALUES ($1, $2, $3)
		RETURNING `+wcColumns+`
	`, req.Code, req.Title, req.IsActiveOrDefault()))
	if err != nil {
		return nil, mapPgError(err, "insert work_center")
	}
	if err := insertOperationTypes(ctx, tx, wc.ID, req.OperationTypes); err != nil {
		return nil, err
	}
	wc.OperationTypes = req.OperationTypes
	return wc, nil
}

// Update — справочные поля станка; version инкрементируется при ЛЮБОМ
// изменении (даже только title). Оптимистичную проверку expectedVersion
// выполняет сервис после LockByID. Типы операций заменяются целиком.
func (r *WorkCenter) Update(ctx context.Context, tx port.Tx, id int64, req model.UpdateWorkCenterRequest) (*model.WorkCenter, error) {
	wc, err := scanWorkCenter(tx.QueryRow(ctx, `
		UPDATE work_center
		   SET code = $2, title = $3, version = version + 1
		 WHERE id = $1
		RETURNING `+wcColumns+`
	`, id, req.Code, req.Title))
	if err != nil {
		return nil, mapPgError(err, "update work_center")
	}
	if err := tx.Exec(ctx, `
		DELETE FROM work_center_operation_type WHERE work_center_id = $1
	`, id); err != nil {
		return nil, fmt.Errorf("delete work_center_operation_type: %w", err)
	}
	if err := insertOperationTypes(ctx, tx, id, req.OperationTypes); err != nil {
		return nil, err
	}
	if wc.OperationTypes, err = loadOperationTypes(ctx, tx, id); err != nil {
		return nil, err
	}
	return wc, nil
}

// Archive — отключение станка (active=false). archived_at проставляет
// сервер (archivedAt = now в момент команды), задним числом нельзя;
// повторная архивация archived_at не меняет (COALESCE). version инкрементируется.
func (r *WorkCenter) Archive(ctx context.Context, tx port.Tx, id int64, archivedAt time.Time) (*model.WorkCenter, error) {
	wc, err := scanWorkCenter(tx.QueryRow(ctx, `
		UPDATE work_center
		   SET active = FALSE, archived_at = COALESCE(archived_at, $2), version = version + 1
		 WHERE id = $1
		RETURNING `+wcColumns+`
	`, id, archivedAt))
	if err != nil {
		return nil, mapPgError(err, "archive work_center")
	}
	if wc.OperationTypes, err = loadOperationTypes(ctx, tx, id); err != nil {
		return nil, err
	}
	return wc, nil
}

// TouchVersion — инкремент version без изменения справочных полей
// (изменение календаря — тоже изменение станка: PUT schedule поднимает
// version под тем же expectedVersion-контролем).
func (r *WorkCenter) TouchVersion(ctx context.Context, tx port.Tx, id int64) (*model.WorkCenter, error) {
	return scanWorkCenter(tx.QueryRow(ctx, `
		UPDATE work_center
		   SET version = version + 1
		 WHERE id = $1
		RETURNING `+wcColumns+`
	`, id))
}

// insertOperationTypes — вставка списка типов через unnest.
func insertOperationTypes(ctx context.Context, tx port.Tx, wcID int64, types []string) error {
	if len(types) == 0 {
		return nil
	}
	if err := tx.Exec(ctx, `
		INSERT INTO work_center_operation_type (work_center_id, operation_type)
		SELECT $1, unnest($2::varchar[])
	`, wcID, types); err != nil {
		return mapPgError(err, "insert operation_types")
	}
	return nil
}

func mapPgError(err error, op string) error {
	var pgErr *pgconn.PgError
	if errors.As(err, &pgErr) && pgErr.Code == pgerrcode.UniqueViolation { //"23505"
		return fmt.Errorf("%w: %s", model.ErrConflict, pgErr.ConstraintName)
	}
	return fmt.Errorf("%s: %w", op, err)
}
