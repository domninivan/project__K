package handler

import (
	"context"
	"errors"
	"log/slog"
	"net/http"

	"github.com/gin-gonic/gin"

	"github.com/domninivan/project__K/GoBackend/internal/middleware"
	"github.com/domninivan/project__K/GoBackend/internal/model"
)

// WorkCenterService — контракт справочника станков глазами хендлера
// (реализация service.WorkCenter).
type WorkCenterService interface {
	List(ctx context.Context) ([]model.WorkCenter, error)
	Get(ctx context.Context, id int64) (*model.WorkCenter, error)
	Create(ctx context.Context, req model.CreateWorkCenterRequest) (*model.WorkCenter, error)
	Update(ctx context.Context, id int64, req model.UpdateWorkCenterRequest) (*model.WorkCenter, error)
	Archive(ctx context.Context, id int64, req model.ArchiveWorkCenterRequest) (*model.WorkCenter, error)
}

type WorkCenter struct {
	svc         WorkCenterService
	scheduleSvc ScheduleService
	log         *slog.Logger
}

func NewWorkCenter(svc WorkCenterService, scheduleSvc ScheduleService, log *slog.Logger) *WorkCenter {
	return &WorkCenter{svc: svc, scheduleSvc: scheduleSvc, log: log}
}

// ListWorkCenters — GET /api/work-centers[?includeInactive=true].
// Без параметра — прежний контракт списка (не меняем неявно); архивный
// станок отфильтровывается в BuildPlan независимо от списка.
func (h *WorkCenter) ListWorkCenters(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	items, err := h.svc.List(c.Request.Context())
	if err != nil {
		log.Error("list work centers failed", "err", err)
		c.JSON(http.StatusInternalServerError, gin.H{"error": "failed to list work centers"})
		return
	}
	if c.Query("includeInactive") != "true" {
		active := make([]model.WorkCenter, 0, len(items))
		for _, wc := range items {
			if wc.Active {
				active = append(active, wc)
			}
		}
		items = active
	}
	c.JSON(http.StatusOK, items)
}

// GetWorkCenter — GET /api/work-centers/{id} (новый метод #59:
// ответ в формате объекта станка, ошибки — {code,message}).
func (h *WorkCenter) GetWorkCenter(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	id, ok := pathID(c, "id")
	if !ok {
		return
	}
	wc, err := h.svc.Get(c.Request.Context(), id)
	if err != nil {
		respondCapacityError(c, log, "get work center", err)
		return
	}
	c.JSON(http.StatusOK, wc)
}

// CreateWorkCenter — POST /api/work-centers. Прежний контракт сохранён
// (201 + объект, {"error": ...} при конфликте кода).
func (h *WorkCenter) CreateWorkCenter(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	var req model.CreateWorkCenterRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		log.Warn("invalid request body", "err", err)
		c.JSON(http.StatusBadRequest, gin.H{"error": err.Error()})
		return
	}

	wc, err := h.svc.Create(c.Request.Context(), req)
	if err != nil {
		switch {
		case errors.Is(err, model.ErrConflict):
			log.Warn("work center code conflict", "err", err)
			c.JSON(http.StatusConflict, gin.H{"error": "work center with this code already exists"})
		case isBadRequest(err):
			log.Warn("create work center rejected", "err", err)
			c.JSON(http.StatusBadRequest, gin.H{"error": err.Error()})
		default:
			log.Error("create work center failed", "err", err)
			c.JSON(http.StatusInternalServerError, gin.H{"error": "failed to create work center"})
		}
		return
	}
	c.JSON(http.StatusCreated, wc)
}

// UpdateWorkCenter — PUT /api/work-centers/{id} (новый метод #59):
// code/title/operationTypes + expectedVersion, ответ/ошибки {code,message}.
func (h *WorkCenter) UpdateWorkCenter(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	id, ok := pathID(c, "id")
	if !ok {
		return
	}
	var req model.UpdateWorkCenterRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		log.Warn("invalid request body", "err", err)
		respondCapacityError(c, log, "update work center", err)
		return
	}
	wc, err := h.svc.Update(c.Request.Context(), id, req)
	if err != nil {
		respondCapacityError(c, log, "update work center", err)
		return
	}
	c.JSON(http.StatusOK, wc)
}

// ArchiveWorkCenter — POST /api/work-centers/{id}/archive (новый метод #59):
// expectedVersion + commandId UUID. Отключение немедленное; archived_at
// назначает сервер. DELETE не публикуется.
func (h *WorkCenter) ArchiveWorkCenter(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	id, ok := pathID(c, "id")
	if !ok {
		return
	}
	var req model.ArchiveWorkCenterRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		log.Warn("invalid request body", "err", err)
		respondCapacityError(c, log, "archive work center", err)
		return
	}
	wc, err := h.svc.Archive(c.Request.Context(), id, req)
	if err != nil {
		respondCapacityError(c, log, "archive work center", err)
		return
	}
	c.JSON(http.StatusOK, wc)
}

// GetSchedule — GET /api/work-centers/{id}/schedule: дни действующей
// версии календаря (на текущую дату Europe/Moscow).
func (h *WorkCenter) GetSchedule(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	id, ok := pathID(c, "id")
	if !ok {
		return
	}
	var resp *model.WorkCenterScheduleResponse
	var err error
	if c.Query("on") != "" {
		on, ok := queryDate(c, log, "on")
		if !ok {
			return
		}
		resp, err = h.scheduleSvc.WorkCenterScheduleOn(c.Request.Context(), id, on)
	} else {
		resp, err = h.scheduleSvc.WorkCenterSchedule(c.Request.Context(), id)
	}
	if err != nil {
		respondCapacityError(c, log, "get work center schedule", err)
		return
	}
	c.JSON(http.StatusOK, resp)
}

// PreviewCalendarChange — POST /api/work-centers/{id}/schedule/preview:
// то же тело, что у PUT, но ничего не записывает. Возвращает affectedPlans.
func (h *WorkCenter) PreviewCalendarChange(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	id, ok := pathID(c, "id")
	if !ok {
		return
	}
	var req model.CalendarChangeRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		log.Warn("invalid request body", "err", err)
		respondCapacityError(c, log, "preview calendar change", err)
		return
	}
	resp, err := h.scheduleSvc.PreviewCalendarChange(c.Request.Context(), id, req)
	if err != nil {
		respondCapacityError(c, log, "preview calendar change", err)
		return
	}
	c.JSON(http.StatusOK, resp)
}

// ReplaceSchedule — PUT /api/work-centers/{id}/schedule: запись новой версии
// календаря с даты действия (тело идентично preview).
func (h *WorkCenter) ReplaceSchedule(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	id, ok := pathID(c, "id")
	if !ok {
		return
	}
	var req model.CalendarChangeRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		log.Warn("invalid request body", "err", err)
		respondCapacityError(c, log, "apply calendar change", err)
		return
	}
	resp, err := h.scheduleSvc.ApplyCalendarChange(c.Request.Context(), id, req)
	if err != nil {
		respondCapacityError(c, log, "apply calendar change", err)
		return
	}
	c.JSON(http.StatusOK, resp)
}

// GetAvailability — GET /api/work-centers/{id}/availability?from=&to=:
// раскрытие версий календаря в конкретные даты (from/to = YYYY-MM-DD).
func (h *WorkCenter) GetAvailability(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	id, ok := pathID(c, "id")
	if !ok {
		return
	}
	from, ok := queryDate(c, log, "from")
	if !ok {
		return
	}
	to, ok := queryDate(c, log, "to")
	if !ok {
		return
	}
	resp, err := h.scheduleSvc.Availability(c.Request.Context(), id, from, to)
	if err != nil {
		respondCapacityError(c, log, "get availability", err)
		return
	}
	c.JSON(http.StatusOK, resp)
}

// queryDate — обязательный query-параметр даты YYYY-MM-DD; кривой -> 400.
func queryDate(c *gin.Context, log *slog.Logger, name string) (model.Date, bool) {
	raw := c.Query(name)
	if raw == "" {
		c.JSON(http.StatusBadRequest, gin.H{"error": "missing " + name + " query parameter (YYYY-MM-DD)"})
		return model.Date{}, false
	}
	d, err := model.ParseDate(raw)
	if err != nil {
		log.Warn("invalid query parameter", "name", name, "value", raw, "err", err)
		c.JSON(http.StatusBadRequest, gin.H{"error": "invalid " + name + " query parameter: " + err.Error()})
		return model.Date{}, false
	}
	return d, true
}

// isBadRequest — ошибки домена, которые в ПРЕЖНИХ эндпоинтах отвечают
// {"error": ...} со статусом 400.
func isBadRequest(err error) bool {
	return errors.Is(err, model.ErrInvalidOperationTypes) ||
		errors.Is(err, model.ErrEmptyOperationTypes) ||
		errors.Is(err, model.ErrInvalidPlanningRequest) ||
		errors.Is(err, model.ErrInvalidCommandId)
}

// respondCapacityError — единый маппинг доменных ошибок НОВЫХ методов #59+
// на формат {code, message, ...}: 400 кривой запрос, 404 нет объекта,
// 409 конфликт домена/версии/начавшегося плана, 500 прочее.
// Затронутые активные планы больше не отклоняют команду (#61: они
// инвалидировались атомарно), поэтому кейса ACTIVE_PLANS_AFFECTED нет.
func respondCapacityError(c *gin.Context, log *slog.Logger, action string, err error) {
	switch {
	case errors.Is(err, model.ErrInvalidScheduleDay),
		errors.Is(err, model.ErrInvalidDate),
		errors.Is(err, model.ErrPastEffectiveFrom),
		errors.Is(err, model.ErrInvalidCommandId),
		errors.Is(err, model.ErrInvalidOperationTypes),
		errors.Is(err, model.ErrEmptyOperationTypes):
		log.Warn(action+" rejected", "err", err)
		c.JSON(http.StatusBadRequest, gin.H{"code": model.CodeError(err), "message": err.Error()})
	case errors.Is(err, model.ErrNotFound):
		log.Warn(action+" rejected", "err", err)
		c.JSON(http.StatusNotFound, gin.H{"code": "NOT_FOUND", "message": "work center not found"})
	case errors.Is(err, model.ErrVersionConflict),
		errors.Is(err, model.ErrArchived),
		errors.Is(err, model.ErrPlanAlreadyStarted),
		errors.Is(err, model.ErrConflict):
		log.Warn(action+" rejected", "err", err)
		c.JSON(http.StatusConflict, gin.H{"code": model.CodeError(err), "message": err.Error()})
	default:
		log.Error(action+" failed", "err", err)
		c.JSON(http.StatusInternalServerError, gin.H{"code": "INTERNAL", "message": "internal error"})
	}
}
