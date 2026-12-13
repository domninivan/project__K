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

// Calendar — версионный недельный календарь станков
// (work_center_calendar_version / work_center_calendar_day, миграция 000006).
// Старая таблица work_center_schedule удалена; все чтения идут отсюда.
type Calendar struct{ pool *pgxpool.Pool }

func NewCalendar(pool *pgxpool.Pool) *Calendar {
	return &Calendar{pool: pool}
}

// scanCalendarVersion — строка версии; DATE сканируется в time.Time
// и заворачивается в model.Date (как DueDate в plan.go).
func scanCalendarVersion(row port.Row) (*model.CalendarVersion, error) {
	var (
		v      model.CalendarVersion
		effect time.Time
	)
	err := row.Scan(&v.ID, &v.WorkCenterID, &effect)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, nil // версии нет — валидная ситуация (см. callers)
	}
	if err != nil {
		return nil, fmt.Errorf("scan work_center_calendar_version: %w", err)
	}
	v.EffectiveFrom = model.NewDateFromTime(effect)
	return &v, nil
}

// InsertCalendarVersion — новая версия календаря станка с day-строками
// внутри переданной транзакции. UNIQUE (work_center_id, effective_from):
// если на дату уже есть версия — model.ErrConflict (409, не перезаписывать).
// Пустой days = полностью нерабочая неделя (таблица версий создаётся без дней).
func (r *Calendar) InsertCalendarVersion(ctx context.Context, tx port.Tx, workCenterID int64, effectiveFrom model.Date, days []model.ScheduleDay) (int64, error) {
	var versionID int64
	err := tx.QueryRow(ctx, `
		INSERT INTO work_center_calendar_version (work_center_id, effective_from)
		VALUES ($1, $2)
		RETURNING id
	`, workCenterID, effectiveFrom.Time()).Scan(&versionID)
	if err != nil {
		var pgErr *pgconn.PgError
		if errors.As(err, &pgErr) && pgErr.Code == pgerrcode.UniqueViolation {
			return 0, fmt.Errorf("%w: calendar version already exists on %s", model.ErrConflict, effectiveFrom.String())
		}
		return 0, fmt.Errorf("insert work_center_calendar_version: %w", err)
	}
	if len(days) > 0 {
		if err := tx.Exec(ctx, `
			INSERT INTO work_center_calendar_day
			      (calendar_version_id, day_of_week, start_time, end_time)
			SELECT $1, d.day_of_week, d.start_time::time, d.end_time::time
			  FROM unnest($2::int[], $3::text[], $4::text[]) AS d(day_of_week, start_time, end_time)
		`, versionID, dayOfWeeks(days), startTimes(days), endTimes(days)); err != nil {
			return 0, fmt.Errorf("insert work_center_calendar_day: %w", err)
		}
	}
	return versionID, nil
}

func dayOfWeeks(days []model.ScheduleDay) []int {
	out := make([]int, len(days))
	for i, d := range days {
		out[i] = d.DayOfWeek
	}
	return out
}

func startTimes(days []model.ScheduleDay) []string {
	out := make([]string, len(days))
	for i, d := range days {
		out[i] = d.StartTime.String()
	}
	return out
}

func endTimes(days []model.ScheduleDay) []string {
	out := make([]string, len(days))
	for i, d := range days {
		out[i] = d.EndTime.String()
	}
	return out
}

// GetCalendarVersions — версии календаря станка, релевантные периоду
// [from..to]: все с effective_from в периоде ПЛЮС действующая перед from
// (последняя с effective_from < from). Для даты D версия выбирается как
// последняя с effective_from <= D, а не последняя вообще: будущая версия
// не меняет доступность сегодня. exec — пул или tx (чтение в снапшоте).
func (r *Calendar) GetCalendarVersions(ctx context.Context, exec port.Tx, workCenterID int64, from, to model.Date) ([]model.CalendarVersion, error) {
	return r.getCalendarVersions(ctx, exec, workCenterID, from, to.Time())
}

// GetPlanningCalendarVersions includes every future change without a planning horizon.
func (r *Calendar) GetPlanningCalendarVersions(ctx context.Context, exec port.Tx, workCenterID int64, from model.Date) ([]model.CalendarVersion, error) {
	return r.getCalendarVersions(ctx, exec, workCenterID, from, nil)
}

func (r *Calendar) getCalendarVersions(ctx context.Context, exec port.Tx, workCenterID int64, from model.Date, until any) ([]model.CalendarVersion, error) {
	const q = `
		SELECT id, work_center_id, effective_from
		  FROM work_center_calendar_version
		 WHERE work_center_id = $1
		   AND ($3::date IS NULL OR effective_from <= $3::date)
		   AND (effective_from >= $2::date
		        OR effective_from = (SELECT max(effective_from)
		                               FROM work_center_calendar_version
		                              WHERE work_center_id = $1
		                                AND effective_from < $2::date))
		 ORDER BY effective_from
	`
	rows, err := exec.Query(ctx, q, workCenterID, from.Time(), until)
	if err != nil {
		return nil, fmt.Errorf("query work_center_calendar_version: %w", err)
	}

	out := make([]model.CalendarVersion, 0)
	ids := make([]int64, 0, 4)
	for rows.Next() {
		v, err := scanCalendarVersion(rows)
		if err != nil {
			rows.Close()
			return nil, err
		}
		out = append(out, *v)
		ids = append(ids, v.ID)
	}
	if err := rows.Err(); err != nil {
		rows.Close()
		return nil, fmt.Errorf("iterate work_center_calendar_version: %w", err)
	}
	rows.Close()

	if len(ids) == 0 {
		return out, nil
	}
	if err := r.loadDays(ctx, exec, out, ids); err != nil {
		return nil, err
	}
	return out, nil
}

// loadDays — day-строки всех версий одним запросом (ANY по id).
// TIME сканируется строкой (::text) и парсится в ClockTime — детерминированно.
func (r *Calendar) loadDays(ctx context.Context, exec port.Tx, versions []model.CalendarVersion, ids []int64) error {
	rows, err := exec.Query(ctx, `
		SELECT calendar_version_id, day_of_week, start_time::text, end_time::text
		  FROM work_center_calendar_day
		 WHERE calendar_version_id = ANY($1)
		 ORDER BY calendar_version_id, day_of_week
	`, ids)
	if err != nil {
		return fmt.Errorf("query work_center_calendar_day: %w", err)
	}
	defer rows.Close()

	byVersion := make(map[int64][]model.ScheduleDay, len(ids))
	for rows.Next() {
		var (
			versionID int64
			d         model.ScheduleDay
			st, en    string
		)
		if err := rows.Scan(&versionID, &d.DayOfWeek, &st, &en); err != nil {
			return fmt.Errorf("scan work_center_calendar_day: %w", err)
		}
		if d.StartTime, err = model.ParseClockTime(st); err != nil {
			return fmt.Errorf("parse start_time %q: %w", st, err)
		}
		if d.EndTime, err = model.ParseClockTime(en); err != nil {
			return fmt.Errorf("parse end_time %q: %w", en, err)
		}
		byVersion[versionID] = append(byVersion[versionID], d)
	}
	if err := rows.Err(); err != nil {
		return fmt.Errorf("iterate work_center_calendar_day: %w", err)
	}
	for i := range versions {
		versions[i].Days = byVersion[versions[i].ID]
	}
	return nil
}

// HasCalendarVersionOn — есть ли уже версия станка на конкретную дату
// (запись на дату с существующей версией -> 409, не перезаписывать).
func (r *Calendar) HasCalendarVersionOn(ctx context.Context, exec port.Tx, workCenterID int64, date model.Date) (bool, error) {
	var id int64
	err := exec.QueryRow(ctx, `
		SELECT id FROM work_center_calendar_version
		 WHERE work_center_id = $1 AND effective_from = $2::date
	`, workCenterID, date.Time()).Scan(&id)
	if errors.Is(err, pgx.ErrNoRows) {
		return false, nil
	}
	if err != nil {
		return false, fmt.Errorf("check work_center_calendar_version: %w", err)
	}
	return true, nil
}

// GetActiveCalendarDays — day-строки версии, действующей на переданную дату
// (последняя с effective_from <= date). Нет версии -> пустой слайс.
func (r *Calendar) GetActiveCalendarDays(ctx context.Context, exec port.Tx, workCenterID int64, date model.Date) ([]model.ScheduleDay, error) {
	const q = `
		SELECT d.day_of_week, d.start_time::text, d.end_time::text
		  FROM work_center_calendar_version v
		  JOIN work_center_calendar_day d ON d.calendar_version_id = v.id
		 WHERE v.work_center_id = $1
		   AND v.effective_from = (SELECT max(effective_from)
		                             FROM work_center_calendar_version
		                            WHERE work_center_id = $1
		                              AND effective_from <= $2::date)
		 ORDER BY d.day_of_week
	`
	rows, err := exec.Query(ctx, q, workCenterID, date.Time())
	if err != nil {
		return nil, fmt.Errorf("query active calendar days: %w", err)
	}
	defer rows.Close()

	out := make([]model.ScheduleDay, 0)
	for rows.Next() {
		var (
			d      model.ScheduleDay
			st, en string
		)
		if err := rows.Scan(&d.DayOfWeek, &st, &en); err != nil {
			return nil, fmt.Errorf("scan work_center_calendar_day: %w", err)
		}
		if d.StartTime, err = model.ParseClockTime(st); err != nil {
			return nil, fmt.Errorf("parse start_time %q: %w", st, err)
		}
		if d.EndTime, err = model.ParseClockTime(en); err != nil {
			return nil, fmt.Errorf("parse end_time %q: %w", en, err)
		}
		out = append(out, d)
	}
	if err := rows.Err(); err != nil {
		return nil, fmt.Errorf("iterate work_center_calendar_day: %w", err)
	}
	return out, nil
}
