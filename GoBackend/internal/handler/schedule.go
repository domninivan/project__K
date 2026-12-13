package handler

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"strconv"
	"time"

	"github.com/gin-gonic/gin"

	"github.com/domninivan/project__K/GoBackend/internal/middleware"
	"github.com/domninivan/project__K/GoBackend/internal/model"
)

// ScheduleService — контракт расписаний/Ганта/загрузки глазами хендлера
// (реализация service.Schedule).
type ScheduleService interface {
	WorkCenterScheduleOn(ctx context.Context, workCenterID int64, on model.Date) (*model.WorkCenterScheduleResponse, error)
	WorkCenterSchedule(ctx context.Context, workCenterID int64) (*model.WorkCenterScheduleResponse, error)
	PreviewCalendarChange(ctx context.Context, workCenterID int64, req model.CalendarChangeRequest) (*model.CalendarPreviewResponse, error)
	ApplyCalendarChange(ctx context.Context, workCenterID int64, req model.CalendarChangeRequest) (*model.CalendarApplyResponse, error)
	Availability(ctx context.Context, workCenterID int64, from, to model.Date) (*model.AvailabilityResponse, error)
	GeneralSchedule(ctx context.Context, from, to time.Time, filters model.UtilizationFilters) (*model.ScheduleResponse, error)
	// Загрузка за период (#63) — общий расчёт для фронта и отчёта 1С.
	Utilization(ctx context.Context, from, to time.Time, filters model.UtilizationFilters) (*model.UtilizationResponse, error)
	WorkCenterUtilizationDays(ctx context.Context, workCenterID int64, from, to time.Time) (*model.WorkCenterUtilizationDaysResponse, error)
}

type Schedule struct {
	svc ScheduleService
	log *slog.Logger
}

func NewSchedule(svc ScheduleService, log *slog.Logger) *Schedule {
	return &Schedule{svc: svc, log: log}
}

// GetSchedule — GET /api/schedule?from=&to= (общий Гант). from/to — RFC3339
// со смещением, напр. 2026-11-21T00:00:00+03:00. Фильтры (#63, опциональные
// и совместные): workCenterId (int64), operationType (например TURNING).
func (h *Schedule) GetSchedule(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	from, ok := queryTime(c, log, "from")
	if !ok {
		return
	}
	to, ok := queryTime(c, log, "to")
	if !ok {
		return
	}
	filters, ok := queryFilters(c, log)
	if !ok {
		return
	}

	resp, err := h.svc.GeneralSchedule(c.Request.Context(), from, to, filters)
	if err != nil {
		h.respondScheduleError(c, log, "get schedule", err)
		return
	}
	c.JSON(http.StatusOK, resp)
}

// GetUtilization — GET /api/utilization?from=&to=[&workCenterId=][&operationType=]
// (#63): загрузка станков за период, общий расчёт для фронта и отчёта 1С
// (через Java). Период [from, to), максимум 366*24 ч; раскладка по дням —
// в timezone проекта (Europe/Moscow).
func (h *Schedule) GetUtilization(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	from, to, filters, ok := queryUtilizationPeriod(c, log)
	if !ok {
		return
	}
	resp, err := h.svc.Utilization(c.Request.Context(), from, to, filters)
	if err != nil {
		h.respondScheduleError(c, log, "get utilization", err)
		return
	}
	c.JSON(http.StatusOK, resp)
}

// GetWorkCenterUtilizationDays — GET /api/work-centers/{id}/utilization/days
// (#63): детализация загрузки станка по дням.
func (h *Schedule) GetWorkCenterUtilizationDays(c *gin.Context) {
	log := h.log.With("request_id", middleware.RequestIDFrom(c))

	workCenterID, ok := pathID(c, "id")
	if !ok {
		return
	}
	from, to, _, ok := queryUtilizationPeriod(c, log)
	if !ok {
		return
	}
	resp, err := h.svc.WorkCenterUtilizationDays(c.Request.Context(), workCenterID, from, to)
	if err != nil {
		h.respondScheduleError(c, log, "get utilization days", err)
		return
	}
	c.JSON(http.StatusOK, resp)
}

// queryFilters — опциональные workCenterId/operationType (#63).
func queryFilters(c *gin.Context, log *slog.Logger) (model.UtilizationFilters, bool) {
	var f model.UtilizationFilters
	if raw := c.Query("workCenterId"); raw != "" {
		id, err := strconv.ParseInt(raw, 10, 64)
		if err != nil || id < 1 {
			log.Warn("invalid workCenterId filter", "value", raw)
			c.JSON(http.StatusBadRequest, gin.H{"error": "invalid workCenterId query parameter"})
			return f, false
		}
		f.WorkCenterID = id
	}
	if raw := c.Query("operationType"); raw != "" {
		t := model.OperationType(raw)
		if !t.IsValid() {
			log.Warn("invalid operationType filter", "value", raw)
			c.JSON(http.StatusBadRequest, gin.H{"error": "invalid operationType query parameter"})
			return f, false
		}
		f.OperationType = t
	}
	return f, true
}

// queryUtilizationPeriod — from/to (обязательные RFC3339) + фильтры для
// utilization-эндпоинтов (#63). Правила периода проверяет сервис.
func queryUtilizationPeriod(c *gin.Context, log *slog.Logger) (time.Time, time.Time, model.UtilizationFilters, bool) {
	from, ok := queryTime(c, log, "from")
	if !ok {
		return time.Time{}, time.Time{}, model.UtilizationFilters{}, false
	}
	to, ok := queryTime(c, log, "to")
	if !ok {
		return time.Time{}, time.Time{}, model.UtilizationFilters{}, false
	}
	filters, ok := queryFilters(c, log)
	if !ok {
		return time.Time{}, time.Time{}, model.UtilizationFilters{}, false
	}
	return from, to, filters, true
}

// respondScheduleError — единый маппинг ошибок расписаний/загрузки:
// 400 кривой период/фильтр, 404 нет станка, 409 SCHEDULE_INCONSISTENT
// (с planId/scheduledOperationId), 500 прочее.
func (h *Schedule) respondScheduleError(c *gin.Context, log *slog.Logger, action string, err error) {
	var inconsistent *model.InconsistentScheduleError
	switch {
	case errors.As(err, &inconsistent):
		log.Warn(action+" inconsistent", "err", err)
		c.JSON(http.StatusConflict, gin.H{
			"error":                err.Error(),
			"code":                 model.CodeError(err),
			"planId":               inconsistent.PlanID,
			"scheduledOperationId": inconsistent.ScheduledOperationID,
		})
	case errors.Is(err, model.ErrInvalidDate),
		errors.Is(err, model.ErrInvalidOperationTypes),
		errors.Is(err, model.ErrInvalidScheduleDay):
		log.Warn(action+" rejected", "err", err)
		c.JSON(http.StatusBadRequest, gin.H{"error": err.Error()})
	case errors.Is(err, model.ErrNotFound):
		log.Warn(action+" not found", "err", err)
		c.JSON(http.StatusNotFound, gin.H{"error": "not found"})
	default:
		log.Error(action+" failed", "err", err)
		c.JSON(http.StatusInternalServerError, gin.H{"error": "internal error"})
	}
}

// queryTime — обязательный RFC3339 query-параметр; кривой формат -> 400.
func queryTime(c *gin.Context, log *slog.Logger, name string) (time.Time, bool) {
	raw := c.Query(name)
	if raw == "" {
		c.JSON(http.StatusBadRequest, gin.H{"error": "missing " + name + " query parameter (RFC3339)"})
		return time.Time{}, false
	}
	t, err := time.Parse(time.RFC3339, raw)
	if err != nil {
		log.Warn("invalid query parameter", "name", name, "value", raw, "err", err)
		c.JSON(http.StatusBadRequest, gin.H{"error": "invalid " + name + " query parameter: " + err.Error()})
		return time.Time{}, false
	}
	return t, true
}
