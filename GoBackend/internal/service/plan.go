package service

import (
	"context"
	"fmt"
	"strconv"
	"time"

	"github.com/domninivan/project__K/GoBackend/internal/config"
	"github.com/domninivan/project__K/GoBackend/internal/model"
	"github.com/domninivan/project__K/GoBackend/internal/port"
)

// Зависимости оркестрации плана. Реализации — repository.Plan,
// repository.WorkCenter, repository.Schedule, repository.PlanningState,
// repository.TxManager.
type PlanRepository interface {
	Insert(ctx context.Context, tx port.Tx, plan *model.ProductionPlan) (int64, error)
	InsertItem(ctx context.Context, tx port.Tx, item *model.ProductionPlanItem) (int64, error)
	InsertOperation(ctx context.Context, tx port.Tx, op *model.ScheduledOperation) (int64, error)
	GetBusyOperations(ctx context.Context, tx port.Tx, workCenterID int64, from time.Time) ([]model.ScheduledOperation, error)
	GetByID(ctx context.Context, planID int64) (*model.ProductionPlan, error)
	GetByOrderID(ctx context.Context, orderID int64) (*model.ProductionPlan, error)
	GetItems(ctx context.Context, planID int64) ([]model.ProductionPlanItem, error)
	GetOperations(ctx context.Context, planID int64) ([]model.ScheduledOperationView, error)
	UpdateStatus(ctx context.Context, planID int64, from, to model.PlanStatus) (*model.ProductionPlan, error)
	CancelActiveByOrderID(ctx context.Context, orderID int64) (*model.ProductionPlan, error)

	// Пересчёт INVALIDATED-плана (#62): блокировки и журнал команд.
	GetByIDForUpdate(ctx context.Context, tx port.Tx, planID int64) (*model.ProductionPlan, error)
	FindActiveByOrderID(ctx context.Context, tx port.Tx, orderID int64) (*model.ProductionPlan, error)
	FindReplacementOfPlan(ctx context.Context, tx port.Tx, planID int64) (*model.ProductionPlan, error)
	GetPlanningCommand(ctx context.Context, tx port.Tx, commandId string) (*model.PlanningCommand, error)
	InsertPlanningCommand(ctx context.Context, tx port.Tx, cmd *model.PlanningCommand) (int64, error)
}

// WorkCenterSourceForPlan — минимум, который оркестрации нужен от справочника.
type WorkCenterSourceForPlan interface {
	List(ctx context.Context) ([]model.WorkCenter, error)
}

// ScheduleSourceForPlan — дни версии календаря станка для PlannerInput.
// Версия берётся действующей на дату начала расчёта (последняя с
// effective_from <= даты): будущая версия не меняет доступность сегодня.
type ScheduleSourceForPlan interface {
	GetWorkCenterDays(ctx context.Context, workCenterID int64, onDate model.Date) ([]model.ScheduleDay, error)
}

// PlanChangeSource — журнал plan_change глазами сервиса плана
// (реализация repository.PlanChange). План-чтения #61.
type PlanChangeSource interface {
	GetChangesByPlanID(ctx context.Context, planID int64) ([]model.PlanChange, error)
}

// TxManager — контракт транзакций глазами сервиса (реализация —
// repository.TxManager поверх pgxpool). Сервис знает ГДЕ граница
// бизнес-операции: nil из fn -> COMMIT, ошибка -> ROLLBACK (rollback
// выполняет адаптер, сервис не может забыть). ЧЕМ является транзакция
// (pgx.Tx) сервис не знает — внутрь приходит port.Tx.
type TxManager interface {
	WithTx(ctx context.Context, fn func(tx port.Tx) error) error
}

// Plan — оркестрация: транзакция -> чистый planner -> запись -> коммит.
type Plan struct {
	repo      PlanRepository
	wcSources WorkCenterSourceForPlan
	sched     ScheduleSourceForPlan
	changes   PlanChangeSource
	planning  PlanningStateControl // lock/revision: Create и Recalculate (#62)
	db        TxManager
	cfg       *config.Config
}

func NewPlan(repo PlanRepository, wcSources WorkCenterSourceForPlan,
	sched ScheduleSourceForPlan, changes PlanChangeSource, planning PlanningStateControl,
	db TxManager, cfg *config.Config) *Plan {
	return &Plan{repo: repo, wcSources: wcSources, sched: sched, changes: changes,
		planning: planning, db: db, cfg: cfg}
}

// Create — POST /api/plans.
// Вход: model.PlanningRequest (после binding + req.Validate()).
// Отдаёт: полный model.ProductionPlanResponse.
// Ошибки: ErrInvalidPlanningRequest (400), ErrNoFreeWindow (409),
// ErrConflict (409), ErrNotFound (404), прочие (500).
// Алгоритм: BEGIN -> LockPlanningState -> снимок мира ВНУТРИ tx -> BuildPlan
// -> перепроверка занятости в tx -> Insert/InsertItem/InsertOperation ->
// COMMIT. Начиная с #62 снимок берётся внутри транзакции под общим lock:
// параллельная смена мощностей не может закоммититься между снимком и
// записью (известное ограничение прежних версий устранено).
func (s *Plan) Create(ctx context.Context, req model.PlanningRequest) (*model.ProductionPlanResponse, error) {
	// Ранняя валидация: 400 до того, как что-то записано.
	if err := req.Validate(); err != nil {
		return nil, err
	}

	var saved *model.ProductionPlan
	err := s.db.WithTx(ctx, func(tx port.Tx) error {
		var err error
		// replacesPlanID = nil: обычный план, ничто не заменяет.
		saved, err = s.buildAndSavePlan(ctx, tx, req, nil)
		return err
	})
	if err != nil {
		return nil, err
	}
	// Сборка ответа — после COMMIT: репозиторий читает уже закоммиченные
	// строки через пул, tx ей не нужен.
	return s.buildPlanResponse(ctx, saved)
}

// buildAndSavePlan — общее ядро Create и Recalculate (#62): снимок мира и
// построение плана ВНУТРИ транзакции tx (LockPlanningState должен быть взят
// вызывающим), перепроверка занятости, вставка шапки (replacesPlanID>nil —
// заменяющий план пересчёта), позиций и кусков. Возвращает сохранённую
// шапку (с id и штампами БД). Ошибка в любой точке откатывает tx целиком:
// в БД не остаётся даже шапки плана.
func (s *Plan) buildAndSavePlan(ctx context.Context, tx port.Tx, req model.PlanningRequest, replacesPlanID *int64) (*model.ProductionPlan, error) {
	// --- Снимок мира для чистого планировщика (внутри tx) ---
	wcs, err := s.wcSources.List(ctx)
	if err != nil {
		return nil, fmt.Errorf("list work centers: %w", err)
	}

	in := PlannerInput{
		Request:        req,
		WorkCenters:    wcs,
		WeeklySchedule: make(map[int64][]model.ScheduleDay, len(wcs)),
		Busy:           make(map[int64][]model.ScheduledOperation, len(wcs)),
		Timezone:       s.cfg.Timezone,
	}
	// Версии календаря берутся на дату начала расчёта. Чтения справочника и
	// календарей идут через пул, но это безопасно: записывающие команды
	// держат тот же lock planning_state, что и эта транзакция, поэтому
	// между снимком и COMMIT никто не изменит мощности.
	startDate := model.NewDateFromTime(req.EarliestStartAt)
	for _, wc := range wcs {
		days, err := s.sched.GetWorkCenterDays(ctx, wc.ID, startDate)
		if err != nil {
			return nil, fmt.Errorf("load schedule of wc %d: %w", wc.ID, err)
		}
		in.WeeklySchedule[wc.ID] = days

		// Занятость читается через tx: свои будущие куски ещё не вставлены,
		// чужие активные видны в снапшоте транзакции.
		busy, err := s.repo.GetBusyOperations(ctx, tx, wc.ID, req.EarliestStartAt)
		if err != nil {
			return nil, fmt.Errorf("load busy ops of wc %d: %w", wc.ID, err)
		}
		in.Busy[wc.ID] = busy
	}

	draft, err := BuildPlan(in)
	if err != nil {
		return nil, err // ErrInvalidPlanningRequest | ErrNoFreeWindow
	}

	// Повторная проверка занятости (страховка от команд, меняющих статус
	// без planning_state lock — accept/reject/cancel): конфликт -> 409,
	// tx откатится через WithTx.
	if conflict, err := s.recheckBusy(ctx, tx, draft); err != nil {
		return nil, err
	} else if conflict != "" {
		return nil, fmt.Errorf("%w: %s", model.ErrConflict, conflict)
	}

	draft.Plan.ReplacesPlanID = replacesPlanID
	if _, err := s.repo.Insert(ctx, tx, &draft.Plan); err != nil {
		return nil, err
	}
	itemIDByItemIdx := make(map[int]int64, len(draft.Items))
	for i := range draft.Items {
		it := &draft.Items[i]
		it.ProductionPlanID = draft.Plan.ID
		if _, err := s.repo.InsertItem(ctx, tx, it); err != nil {
			return nil, err
		}
		itemIDByItemIdx[i] = it.ID
	}
	for i := range draft.Operations {
		op := &draft.Operations[i]
		op.ProductionPlanItemID = itemIDByItemIdx[draft.OperationItemIdx[i]]
		if _, err := s.repo.InsertOperation(ctx, tx, op); err != nil {
			return nil, err
		}
	}
	return &draft.Plan, nil
}

// recheckBusy — сравнивает куски draft с занятостью активных планов,
// перечитанной ВНУТРИ транзакции tx. Возвращает непустое описание
// конфликта (для ошибки 409) или "". Считывание идёт через tx — проверка
// должна видеть данные в том же снапшоте, куда затем пишем; свои куски
// ещё не вставлены, поэтому на себя они не указывают.
func (s *Plan) recheckBusy(ctx context.Context, tx port.Tx, draft *PlanDraft) (string, error) {
	if len(draft.Operations) == 0 {
		return "", nil
	}
	// Разбираем куски по станкам и ищем min start (нижняя граница выборки).
	segsByWC := make(map[int64][]model.ScheduledOperation)
	var earliest time.Time
	for _, op := range draft.Operations {
		segsByWC[op.WorkCenterID] = append(segsByWC[op.WorkCenterID], op)
		if earliest.IsZero() || op.StartAt.Before(earliest) {
			earliest = op.StartAt
		}
	}
	for wcID, segs := range segsByWC {
		busy, err := s.repo.GetBusyOperations(ctx, tx, wcID, earliest)
		if err != nil {
			return "", fmt.Errorf("recheck busy ops of wc %d: %w", wcID, err)
		}
		for _, b := range busy {
			for _, seg := range segs {
				if b.StartAt.Before(seg.FinishAt) && seg.StartAt.Before(b.FinishAt) {
					return fmt.Sprintf("wc %d: planned %s..%s overlaps %s..%s (plan item %d)",
						wcID,
						seg.StartAt.Format(time.RFC3339), seg.FinishAt.Format(time.RFC3339),
						b.StartAt.Format(time.RFC3339), b.FinishAt.Format(time.RFC3339),
						b.ProductionPlanItemID), nil
				}
			}
		}
	}
	return "", nil
}

// GetByOrderID — GET /api/plans/orders/{orderId}.
// Отдаёт: полный model.ProductionPlanResponse; нет плана -> model.ErrNotFound (404).
func (s *Plan) GetByOrderID(ctx context.Context, orderID int64) (*model.ProductionPlanResponse, error) {
	plan, err := s.repo.GetByOrderID(ctx, orderID)
	if err != nil {
		return nil, err
	}
	return s.buildPlanResponse(ctx, plan)
}

// Accept — POST /api/plans/{planId}/accept. PROPOSED -> ACCEPTED.
// Недопустимый переход или проигранная гонка -> ErrConflict (409).
func (s *Plan) Accept(ctx context.Context, planID int64) (*model.PlanStatusResponse, error) {
	return s.transition(ctx, planID, model.PlanStatusAccepted)
}

// Reject — POST /api/plans/{planId}/reject. PROPOSED -> REJECTED.
// После reject операции плана не занимают станки (OccupiesCapacity=false).
func (s *Plan) Reject(ctx context.Context, planID int64) (*model.PlanStatusResponse, error) {
	return s.transition(ctx, planID, model.PlanStatusRejected)
}

// CancelByOrder — POST /api/plans/orders/{orderId}/cancel.
// PROPOSED/ACCEPTED -> CANCELLED (по orderId, не по planId).
// Нет активного плана -> ErrNotFound. План в INVALIDATED терминален:
// cancel его не меняет (и не возвращает ошибку, если активного плана нет
// — 404, как раньше).
func (s *Plan) CancelByOrder(ctx context.Context, orderID int64) (*model.PlanStatusResponse, error) {
	plan, err := s.repo.CancelActiveByOrderID(ctx, orderID)
	if err != nil {
		return nil, err
	}
	return &model.PlanStatusResponse{
		PlanID:    plan.ID,
		OrderID:   plan.ExternalOrderID,
		Status:    plan.Status,
		UpdatedAt: plan.UpdatedAt,
	}, nil
}

// Recalculate — POST /api/plans/orders/{orderId}/recalculate (#62):
// новый PROPOSED-план взамен INVALIDATED. Снимок нормативов заказа
// сверяется с прежним планом (состав позиций и операций обязан совпасть —
// нормативы времени и календарь могут быть новыми, история не
// перезаписывается); старый план остаётся INVALIDATED, у нового
// заполняется replaces_plan_id.
//
// Алгоритм: BEGIN -> LockPlanningState -> поиск команды в журнале
// planning_command (повтор с тем же commandId и тем же телом возвращает
// прежний результат без новых записей; то же commandId с другим телом ->
// 409 IDEMPOTENCY_KEY_REUSED) -> блокировка previousPlan FOR UPDATE:
// 404 неверный id/чужой заказ, 409 при статусе != INVALIDATED,
// существующей замене, активном варианте или начавшемся плане -> сверка
// состава заказа -> buildAndSavePlan (снимок в tx, INVALIDATED мощность
// не занимает) -> строка planning_command -> revision++ -> COMMIT.
// Нет окон -> 409 NO_FREE_WINDOW: без шапки, резервов и команды; старый
// план не восстанавливается. При потере ответа Java повторяет запрос с тем
// же commandId и получает тот же план.
func (s *Plan) Recalculate(ctx context.Context, orderID int64, req model.RecalculatePlanRequest) (*model.RecalculatePlanResponse, error) {
	if err := req.Validate(); err != nil {
		return nil, err
	}
	// orderId пути обязан совпадать с orderId тела (иначе поиск команды
	// и журнал команд разъезжаются между заказами).
	if req.PlanningRequest.OrderID != orderID {
		return nil, fmt.Errorf("%w: path orderId %d != planningRequest.orderId %d",
			model.ErrInvalidPlanningRequest, orderID, req.PlanningRequest.OrderID)
	}
	hash, err := req.RequestHash()
	if err != nil {
		return nil, err
	}

	var saved *model.ProductionPlan
	err = s.db.WithTx(ctx, func(tx port.Tx) error {
		if err := s.planning.LockPlanningState(ctx, tx); err != nil {
			return err
		}

		// 1) Идемпотентность: команда с этим commandId уже была?
		existing, err := s.repo.GetPlanningCommand(ctx, tx, req.CommandId)
		if err != nil {
			return err
		}
		if existing != nil {
			if existing.CommandType != model.CommandRecalculatePlan ||
				existing.ExternalOrderID != orderID ||
				existing.RequestHash != hash {
				return fmt.Errorf("%w: commandId %s was used with a different request",
					model.ErrIdempotencyKeyReused, req.CommandId)
			}
			if existing.ResultPlanID == 0 {
				// Команда началась, но не завершилась — tx той попытки
				// откатился вместе с журналом; такая строка невозможна,
				// страхуемся конфликт-ошибкой.
				return fmt.Errorf("%w: command %s has no result plan", model.ErrConflict, req.CommandId)
			}
			// Тот же запрос: вернуть прежний результат без новых записей.
			prevResult, err := s.repo.GetByID(ctx, existing.ResultPlanID)
			if err != nil {
				return err
			}
			saved = prevResult
			return nil
		}

		// 2) Блокировка предыдущего плана: статус/замена/принадлежность
		// проверяются под FOR UPDATE до COMMIT.
		prev, err := s.repo.GetByIDForUpdate(ctx, tx, req.PreviousPlanID)
		if err != nil {
			return err // ErrNotFound -> 404
		}
		if prev.ExternalOrderID != orderID {
			// Чужой заказ = план этого заказа не существует (не раскрываем).
			return fmt.Errorf("%w: plan %d does not belong to order %d",
				model.ErrNotFound, req.PreviousPlanID, orderID)
		}
		if prev.Status != model.PlanStatusInvalidated {
			return fmt.Errorf("%w: plan %d has status %s, only INVALIDATED can be recalculated",
				model.ErrConflict, prev.ID, prev.Status)
		}
		// Существующая замена: replaces_plan_id хранится на новом плане,
		// поэтому ищем план, ссылающийся на prev (UNIQUE гарантирует одну).
		if replacement, err := s.repo.FindReplacementOfPlan(ctx, tx, prev.ID); err != nil {
			return err
		} else if replacement != nil {
			return fmt.Errorf("%w: plan %d already replaced by plan %d",
				model.ErrPlanAlreadyReplaced, prev.ID, replacement.ID)
		}
		if active, err := s.repo.FindActiveByOrderID(ctx, tx, orderID); err != nil {
			return err
		} else if active != nil {
			return fmt.Errorf("%w: order %d already has active plan %d",
				model.ErrConflict, orderID, active.ID)
		}
		// Начавшийся план не пересчитываем по «вымышленным остаткам».
		if prev.PlannedStartAt != nil && !prev.PlannedStartAt.After(time.Now()) {
			return fmt.Errorf("%w: plan %d started at %s",
				model.ErrPlanAlreadyStarted, prev.ID, prev.PlannedStartAt.Format(time.RFC3339))
		}

		// 3) Сверка состава заказа с прежним планом: те же позиции
		// (orderItem/product/quantity) и те же операции (id/последовательность/
		// тип); нормативы времени и календарь могут быть новыми — расчёт
		// идёт по актуальным данным.
		if err := s.checkSnapshot(ctx, prev, &req.PlanningRequest); err != nil {
			return err
		}

		// 4) Построение и запись нового плана (снимок в tx), строка команды,
		// revision++. INVALIDATED-план мощность не занимает, его куски не
		// мешают: планировщик видит только активные планы.
		saved, err = s.buildAndSavePlan(ctx, tx, req.PlanningRequest, &prev.ID)
		if err != nil {
			return err // ErrNoFreeWindow и др.: tx откатится, старый план жив
		}
		if _, err := s.repo.InsertPlanningCommand(ctx, tx, &model.PlanningCommand{
			CommandId:       req.CommandId,
			CommandType:     model.CommandRecalculatePlan,
			ExternalOrderID: orderID,
			RequestHash:     hash,
			ResultPlanID:    saved.ID,
		}); err != nil {
			return err
		}
		_, err = s.planning.IncrementPlanningRevision(ctx, tx)
		return err
	})
	if err != nil {
		return nil, err
	}
	// Сборка ответа — после COMMIT (чтение закоммиченных строк через пул).
	pr, err := s.buildPlanResponse(ctx, saved)
	if err != nil {
		return nil, err
	}
	replaces := int64(0)
	if saved.ReplacesPlanID != nil {
		replaces = *saved.ReplacesPlanID
	}
	return &model.RecalculatePlanResponse{ProductionPlanResponse: *pr, ReplacesPlanID: replaces}, nil
}

// checkSnapshot — сверка запроса пересчёта со «снимком нормативов» прежнего
// плана: состав позиций (orderItem/product/quantity) и операций
// (operationId/sequence/type) обязан совпасть. Расхождение = запрос не про
// этот заказ -> 409; history не перезаписывается, новый план считает тот же
// состав заказа по новым нормативам и календарям.
func (s *Plan) checkSnapshot(ctx context.Context, prev *model.ProductionPlan, req *model.PlanningRequest) error {
	prevItems, err := s.repo.GetItems(ctx, prev.ID)
	if err != nil {
		return fmt.Errorf("load items of previous plan %d: %w", prev.ID, err)
	}
	prevOps, err := s.repo.GetOperations(ctx, prev.ID)
	if err != nil {
		return fmt.Errorf("load operations of previous plan %d: %w", prev.ID, err)
	}

	type itemKey struct {
		orderItemID int64
		productID   int64
		quantity    int
	}
	type opKey struct {
		orderItemID int64
		operationID int64
		seq         int
		opType      model.OperationType
	}

	prevItemSet := make(map[itemKey]struct{}, len(prevItems))
	for _, it := range prevItems {
		prevItemSet[itemKey{it.ExternalOrderItemID, it.ExternalProductID, it.Quantity}] = struct{}{}
	}
	prevOpSet := make(map[opKey]struct{})
	for _, v := range prevOps {
		prevOpSet[opKey{v.OrderItemID, v.ScheduledOperation.ExternalOperationID,
			v.ScheduledOperation.SequenceNumber, v.ScheduledOperation.OperationType}] = struct{}{}
	}

	reqItemSet := make(map[itemKey]struct{}, len(req.Items))
	reqOpSet := make(map[opKey]struct{})
	for _, it := range req.Items {
		k := itemKey{it.OrderItemID, it.ProductID, it.Quantity}
		if _, dup := reqItemSet[k]; dup {
			return fmt.Errorf("%w: duplicate item composition %d/%d/%d",
				model.ErrInvalidPlanningRequest, it.OrderItemID, it.ProductID, it.Quantity)
		}
		reqItemSet[k] = struct{}{}
		for _, op := range it.Operations {
			ok := opKey{it.OrderItemID, op.OperationID, op.SequenceNumber, op.OperationType}
			if _, dup := reqOpSet[ok]; dup {
				return fmt.Errorf("%w: duplicate operation %d of item %d",
					model.ErrInvalidPlanningRequest, op.OperationID, it.OrderItemID)
			}
			reqOpSet[ok] = struct{}{}
		}
	}

	// Симметричная разность множеств: и лишние, и отсутствующие позиции
	// означают, что снимок прежнего плана не соответствует запросу.
	for k := range reqItemSet {
		if _, ok := prevItemSet[k]; !ok {
			return fmt.Errorf("%w: item %d (product %d, qty %d) is not in the snapshot of plan %d",
				model.ErrConflict, k.orderItemID, k.productID, k.quantity, prev.ID)
		}
	}
	for k := range prevItemSet {
		if _, ok := reqItemSet[k]; !ok {
			return fmt.Errorf("%w: snapshot of plan %d contains item %d (product %d, qty %d) missing from the request",
				model.ErrConflict, prev.ID, k.orderItemID, k.productID, k.quantity)
		}
	}
	for k := range reqOpSet {
		if _, ok := prevOpSet[k]; !ok {
			return fmt.Errorf("%w: operation %d (seq %d, %s) of item %d is not in the snapshot of plan %d",
				model.ErrConflict, k.operationID, k.seq, k.opType, k.orderItemID, prev.ID)
		}
	}
	for k := range prevOpSet {
		if _, ok := reqOpSet[k]; !ok {
			return fmt.Errorf("%w: snapshot of plan %d contains operation %d (seq %d, %s) of item %d missing from the request",
				model.ErrConflict, prev.ID, k.operationID, k.seq, k.opType, k.orderItemID)
		}
	}
	return nil
}

// transition — общий сценарий accept/reject: правила переходов проверяет
// домен (CanTransitionTo), атомарность гонки гарантирует CAS в репозитории.
// Двойная проверка не избыточна: CanTransitionTo отвечает за БИЗНЕС-запрет
// (409 с осмысленным "нельзя"), CAS — за ГОНКУ (двое приняли один план).
// INVALIDATED терминален: accept/reject из него дают 409.
func (s *Plan) transition(ctx context.Context, planID int64, to model.PlanStatus) (*model.PlanStatusResponse, error) {
	current, err := s.repo.GetByID(ctx, planID)
	if err != nil {
		return nil, err // ErrNotFound -> 404
	}
	if !current.Status.CanTransitionTo(to) {
		return nil, fmt.Errorf("%w: plan %d cannot transition %s -> %s",
			model.ErrConflict, planID, current.Status, to)
	}
	updated, err := s.repo.UpdateStatus(ctx, planID, current.Status, to)
	if err != nil {
		return nil, err // ErrConflict: статус изменился параллельно
	}
	return &model.PlanStatusResponse{
		PlanID:    updated.ID,
		OrderID:   updated.ExternalOrderID,
		Status:    updated.Status,
		UpdatedAt: updated.UpdatedAt,
	}, nil
}

// GetChanges — GET /api/plans/{planId}/changes: журнал plan_change плана
// (план-чтения #61). Нет плана -> ErrNotFound (404); без изменений ->
// пустой список. Работает и для инвалидированных планов — именно они
// составляют большую часть журнала.
func (s *Plan) GetChanges(ctx context.Context, planID int64) ([]model.PlanChangeResponse, error) {
	plan, err := s.repo.GetByID(ctx, planID)
	if err != nil {
		return nil, err // ErrNotFound -> 404
	}
	rows, err := s.changes.GetChangesByPlanID(ctx, planID)
	if err != nil {
		return nil, fmt.Errorf("load plan_change of plan %d: %w", planID, err)
	}
	out := make([]model.PlanChangeResponse, 0, len(rows))
	for _, c := range rows {
		out = append(out, model.PlanChangeResponse{
			ChangeId:     strconv.FormatInt(c.ID, 10),
			PlanID:       c.PlanID,
			OrderID:      plan.ExternalOrderID,
			CommandId:    c.CommandId,
			ChangeType:   c.ChangeType,
			OldStatus:    c.OldStatus,
			NewStatus:    c.NewStatus,
			WorkCenterID: c.WorkCenterID,
			CreatedAt:    c.CreatedAt,
		})
	}
	return out, nil
}

// buildPlanResponse — внутренний маппинг домена в ProductionPlanResponse
// (общий для Create и GetByOrderID): позиции плана + операции в JOIN
// (ScheduledOperationView), сгруппированные по позициям.
func (s *Plan) buildPlanResponse(ctx context.Context, plan *model.ProductionPlan) (*model.ProductionPlanResponse, error) {
	items, err := s.repo.GetItems(ctx, plan.ID)
	if err != nil {
		return nil, fmt.Errorf("load items of plan %d: %w", plan.ID, err)
	}
	ops, err := s.repo.GetOperations(ctx, plan.ID)
	if err != nil {
		return nil, fmt.Errorf("load operations of plan %d: %w", plan.ID, err)
	}

	opsByItem := make(map[int64][]model.ScheduledOperationView, len(items))
	for _, v := range ops {
		opsByItem[v.ScheduledOperation.ProductionPlanItemID] =
			append(opsByItem[v.ScheduledOperation.ProductionPlanItemID], v)
	}

	onTime := plan.OnTime != nil && *plan.OnTime
	resp := &model.ProductionPlanResponse{
		PlanID:          plan.ID,
		OrderID:         plan.ExternalOrderID,
		PlannedStartAt:  plan.PlannedStartAt,
		PlannedFinishAt: plan.PlannedFinishAt,
		DueDate:         plan.DueDate,
		OnTime:          onTime,
		Status:          plan.Status,
		Items:           make([]model.PlanItemResponse, 0, len(items)),
	}
	for _, it := range items {
		pi := model.PlanItemResponse{
			OrderItemID:     it.ExternalOrderItemID,
			ProductID:       it.ExternalProductID,
			Quantity:        it.Quantity,
			PlannedStartAt:  it.PlannedStartAt,
			PlannedFinishAt: it.PlannedFinishAt,
			Operations:      make([]model.PlanOperationResponse, 0, len(opsByItem[it.ID])),
		}
		for _, v := range opsByItem[it.ID] {
			pi.Operations = append(pi.Operations, model.PlanOperationResponse{
				ScheduledOperationID: v.ScheduledOperation.ID,
				OperationID:          v.ScheduledOperation.ExternalOperationID,
				SequenceNumber:       v.ScheduledOperation.SequenceNumber,
				OperationType:        v.ScheduledOperation.OperationType,
				WorkCenterID:         v.ScheduledOperation.WorkCenterID,
				WorkCenterCode:       v.WorkCenterCode,
				WorkCenterTitle:      v.WorkCenterTitle,
				StartAt:              v.ScheduledOperation.StartAt,
				FinishAt:             v.ScheduledOperation.FinishAt,
			})
		}
		resp.Items = append(resp.Items, pi)
	}
	return resp, nil
}
