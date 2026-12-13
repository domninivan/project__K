package service

import (
	"context"
	"fmt"
	"sort"
	"strings"
	"time"

	"github.com/domninivan/project__K/GoBackend/internal/model"
	"github.com/domninivan/project__K/GoBackend/internal/port"
)

// WorkCenterRepository — зависимости справочника станков
// (реализация repository.WorkCenter). Методы записи принимают tx:
// транзакцию и общий lock planning_state открывает сервис.
type WorkCenterRepository interface {
	List(ctx context.Context) ([]model.WorkCenter, error)
	GetByID(ctx context.Context, id int64) (*model.WorkCenter, error)
	Create(ctx context.Context, tx port.Tx, req model.CreateWorkCenterRequest) (*model.WorkCenter, error)
	Update(ctx context.Context, tx port.Tx, id int64, req model.UpdateWorkCenterRequest) (*model.WorkCenter, error)
	Archive(ctx context.Context, tx port.Tx, id int64, archivedAt time.Time) (*model.WorkCenter, error)
	// LockByID/TouchVersion — календарь — свойство станка: PUT schedule
	// тоже блокирует станок и поднимает version под expectedVersion-контролем.
	LockByID(ctx context.Context, tx port.Tx, id int64) (*model.WorkCenter, error)
	TouchVersion(ctx context.Context, tx port.Tx, id int64) (*model.WorkCenter, error)
}

type WorkCenter struct {
	repo     WorkCenterRepository
	planning PlanningStateControl
	impact   CapacityImpactSource
	changes  PlanChangeJournal // журнал plan_change + инвалидирование планов (#61)
	db       TxManager
	tz       *time.Location
	nowFn    func() time.Time // переопределяется в тестах
}

func NewWorkCenter(repo WorkCenterRepository, planning PlanningStateControl,
	impact CapacityImpactSource, changes PlanChangeJournal, db TxManager, tz *time.Location) *WorkCenter {
	return &WorkCenter{repo: repo, planning: planning, impact: impact, changes: changes,
		db: db, tz: tz, nowFn: time.Now}
}

// List — прежний контракт GET /api/work-centers (все строки; фильтр
// includeInactive решается на handler-уровне, чтение одно).
func (s *WorkCenter) List(ctx context.Context) ([]model.WorkCenter, error) {
	return s.repo.List(ctx)
}

// Get — GET /api/work-centers/{id}. Нет -> model.ErrNotFound (404).
// Архивный станок читается из истории (чтение не ограничиваем).
func (s *WorkCenter) Get(ctx context.Context, id int64) (*model.WorkCenter, error) {
	return s.repo.GetByID(ctx, id)
}

// Create — POST /api/work-centers. Тот же lock, что у остальных изменяющих
// мощности команд: planning_state -> work_center -> запись -> revision++.
func (s *WorkCenter) Create(ctx context.Context, req model.CreateWorkCenterRequest) (*model.WorkCenter, error) {
	req.Code = strings.TrimSpace(req.Code)
	req.Title = strings.TrimSpace(req.Title)
	if req.Code == "" || req.Title == "" {
		return nil, model.ErrInvalidPlanningRequest // 400: пустые после trim
	}
	req.OperationTypes = dedup(req.OperationTypes)
	types, err := normalizeOperationTypes(req.OperationTypes)
	if err != nil {
		return nil, err
	}
	if len(types) == 0 {
		return nil, model.ErrEmptyOperationTypes
	}
	req.OperationTypes = toStrings(types)

	var wc *model.WorkCenter
	err = s.db.WithTx(ctx, func(tx port.Tx) error {
		if err := s.planning.LockPlanningState(ctx, tx); err != nil {
			return err
		}
		if wc, err = s.repo.Create(ctx, tx, req); err != nil {
			return err
		}
		_, err := s.planning.IncrementPlanningRevision(ctx, tx)
		return err
	})
	if err != nil {
		return nil, err
	}
	return wc, nil
}

// Update — PUT /api/work-centers/{id}: code/title/operationTypes +
// expectedVersion (оптимистичная блокировка; изменение даже только названия
// поднимает version). Алгоритм: BEGIN -> LockPlanningState -> LockByID ->
// проверка version -> валидация -> запись -> revision++ -> COMMIT.
// Ошибка в любой точке — полный rollback. Удаление типа операции, задевающее
// активные планы, не запрещается (#61): затронутые планы переводятся в
// INVALIDATED со строками журнала plan_change в той же транзакции; запрещает
// только уже начавшийся план (409 PLAN_ALREADY_STARTED).
func (s *WorkCenter) Update(ctx context.Context, id int64, req model.UpdateWorkCenterRequest) (*model.WorkCenter, error) {
	req.Code = strings.TrimSpace(req.Code)
	req.Title = strings.TrimSpace(req.Title)
	if req.Code == "" || req.Title == "" {
		return nil, model.ErrInvalidPlanningRequest
	}
	req.OperationTypes = dedup(req.OperationTypes)
	types, err := normalizeOperationTypes(req.OperationTypes)
	if err != nil {
		return nil, err
	}
	req.OperationTypes = toStrings(types)
	// commandId (#61): задаётся клиентом (UUID) или генерируется сервером;
	// попадает в журнал plan_change только при инвалидировании планов.
	commandId, err := commandIdOrDefault(req.CommandId)
	if err != nil {
		return nil, err
	}

	var wc *model.WorkCenter
	err = s.db.WithTx(ctx, func(tx port.Tx) error {
		if err := s.planning.LockPlanningState(ctx, tx); err != nil {
			return err
		}
		locked, err := s.repo.LockByID(ctx, tx, id)
		if err != nil {
			return err
		}
		if err := checkExpectedVersion(locked, req.ExpectedVersion); err != nil {
			return err
		}
		if locked.Active && len(types) == 0 {
			return fmt.Errorf("%w: active work center %d needs at least one operation type", model.ErrEmptyOperationTypes, id)
		}
		removed := removedTypes(locked.OperationTypes, types)
		if len(removed) > 0 {
			affected, err := FindAffectedPlans(ctx, tx, s.impact, id, ProposedCapacityConfig{
				RemovedTypes:  removed,
				EffectiveFrom: model.NewDateFromTime(s.nowFn().In(s.tz)),
			}, s.tz, s.nowFn())
			if err != nil {
				return err
			}
			// Атомарное применение (#61): задетые планы -> INVALIDATED + журнал.
			if len(affected) > 0 {
				if _, err = invalidateAffectedPlans(ctx, tx, s.changes, affected,
					commandId, id, nil); err != nil {
					return err
				}
			}
		}
		if wc, err = s.repo.Update(ctx, tx, id, req); err != nil {
			return err
		}
		_, err = s.planning.IncrementPlanningRevision(ctx, tx)
		return err
	})
	if err != nil {
		return nil, err
	}
	return wc, nil
}

// Archive — POST /api/work-centers/{id}/archive. Отключение немедленное:
// archived_at назначает сервер (текущий момент), задним числом нельзя;
// повторная архивация archived_at не меняет. Восстановление из архива
// в #59 не входит. Активные планы не запрещают архивирование (#61):
// затронутые планы переводятся в INVALIDATED со строками журнала
// plan_change в той же транзакции; запрещает только уже начавшийся план.
func (s *WorkCenter) Archive(ctx context.Context, id int64, req model.ArchiveWorkCenterRequest) (*model.WorkCenter, error) {
	commandId, err := commandIdOrDefault(req.CommandId)
	if err != nil {
		return nil, err
	}
	var wc *model.WorkCenter
	err = s.db.WithTx(ctx, func(tx port.Tx) error {
		if err := s.planning.LockPlanningState(ctx, tx); err != nil {
			return err
		}
		locked, err := s.repo.LockByID(ctx, tx, id)
		if err != nil {
			return err
		}
		if err := checkExpectedVersion(locked, req.ExpectedVersion); err != nil {
			return err
		}
		if !locked.Active {
			// Повторная архивация не меняет данных (archived_at сохраняется).
			wc = locked
			return nil
		}
		affected, err := FindAffectedPlans(ctx, tx, s.impact, id, ProposedCapacityConfig{
			Archive: true,
		}, s.tz, s.nowFn())
		if err != nil {
			return err
		}
		if wc, err = s.repo.Archive(ctx, tx, id, s.nowFn()); err != nil {
			return err
		}
		// Атомарное применение (#61): задетые планы -> INVALIDATED + журнал.
		if len(affected) > 0 {
			if _, err = invalidateAffectedPlans(ctx, tx, s.changes, affected,
				commandId, id, nil); err != nil {
				return err
			}
		}
		_, err = s.planning.IncrementPlanningRevision(ctx, tx)
		return err
	})
	if err != nil {
		return nil, err
	}
	return wc, nil
}

// ---------------------------------------------------------------------------
// Валидация и хелперы
// ---------------------------------------------------------------------------

// checkExpectedVersion — оптимистичная блокировка по version станка.
func checkExpectedVersion(wc *model.WorkCenter, expectedVersion int64) error {
	if wc.Version != expectedVersion {
		return fmt.Errorf("%w: work center %d has version %d, expected %d",
			model.ErrVersionConflict, wc.ID, wc.Version, expectedVersion)
	}
	return nil
}

// commandIdOrDefault — commandId команды (#61): клиентский UUID или
// сгенерированный сервером. Невалидный клиентский -> 400 ErrInvalidCommandId.
func commandIdOrDefault(commandId string) (string, error) {
	if commandId == "" {
		return model.NewUUID()
	}
	if err := model.ValidateUUID(commandId); err != nil {
		return "", err
	}
	return commandId, nil
}

// normalizeOperationTypes — только допустимые model.OperationType, без дублей
// (дубли выправляются, порядок сохраняется); невалидное значение -> 400.
func normalizeOperationTypes(in []string) ([]model.OperationType, error) {
	seen := make(map[model.OperationType]struct{}, len(in))
	out := make([]model.OperationType, 0, len(in))
	for _, raw := range in {
		t := model.OperationType(strings.TrimSpace(raw))
		if !t.IsValid() {
			return nil, fmt.Errorf("%w: %q", model.ErrInvalidOperationTypes, raw)
		}
		if _, dup := seen[t]; dup {
			continue
		}
		seen[t] = struct{}{}
		out = append(out, t)
	}
	return out, nil
}

// removedTypes — типы, исчезающие из станка (старые минус новые).
func removedTypes(old []string, new []model.OperationType) []model.OperationType {
	set := make(map[model.OperationType]struct{}, len(new))
	for _, t := range new {
		set[t] = struct{}{}
	}
	out := make([]model.OperationType, 0)
	for _, t := range old {
		if _, ok := set[model.OperationType(t)]; !ok {
			out = append(out, model.OperationType(t))
		}
	}
	sort.Slice(out, func(i, j int) bool { return out[i] < out[j] })
	return out
}

func toStrings(in []model.OperationType) []string {
	out := make([]string, len(in))
	for i, t := range in {
		out[i] = string(t)
	}
	return out
}

func dedup(in []string) []string {
	if len(in) < 2 {
		return in
	}
	seen := make(map[string]struct{}, len(in))
	out := make([]string, 0, len(in))
	for _, v := range in {
		if _, ok := seen[v]; ok {
			continue
		}
		seen[v] = struct{}{}
		out = append(out, v)
	}
	return out
}
