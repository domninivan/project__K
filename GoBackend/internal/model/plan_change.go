package model

import (
	"crypto/rand"
	"fmt"
	"time"
)

// Причины (change_type) журнала plan_change — те же значения, что описывают
// затронутые планы в ответе preview (Reason-константы сервиса дублируют их).
const (
	ChangeCalendarChanged      = "CALENDAR_CHANGED"
	ChangeWorkCenterArchived   = "WORK_CENTER_ARCHIVED"
	ChangeOperationTypeRemoved = "OPERATION_TYPE_REMOVED"
)

// PlanChange — строка журнала plan_change (миграция 000007, #61): план
// инвалидирован командой изменения мощностей. Одна команда может
// инвалидировать несколько планов — по строке на план, у всех один commandId.
type PlanChange struct {
	ID                 int64
	PlanID             int64
	OrderID            int64 // external_order_id шапки плана (для ответов)
	CommandId          string
	ChangeType         string // ChangeCalendarChanged | ChangeWorkCenterArchived | ChangeOperationTypeRemoved
	OldStatus          PlanStatus
	NewStatus          PlanStatus // всегда INVALIDATED (CHECK в схеме)
	OldPlannedStartAt  *time.Time
	OldPlannedFinishAt *time.Time
	WorkCenterID       int64  // 0, если команда не привязана к станку
	CalendarVersionID  *int64 // заполнено только для CALENDAR_CHANGED
	CreatedAt          time.Time
}

// PlanChangeResponse — элемент ответа GET /api/plans/{planId}/changes.
type PlanChangeResponse struct {
	ChangeId     string     `json:"changeId"`
	PlanID       int64      `json:"planId"`
	OrderID      int64      `json:"orderId"`
	CommandId    string     `json:"commandId"`
	ChangeType   string     `json:"changeType"`
	OldStatus    PlanStatus `json:"oldStatus"`
	NewStatus    PlanStatus `json:"newStatus"`
	WorkCenterID int64      `json:"workCenterId"`
	CreatedAt    time.Time  `json:"createdAt"`
}

// NewUUID — генерация UUID v4 (commandId, если клиент не задал свой).
func NewUUID() (string, error) {
	var b [16]byte
	if _, err := rand.Read(b[:]); err != nil {
		return "", fmt.Errorf("generate uuid: %w", err)
	}
	b[6] = (b[6] & 0x0f) | 0x40 // версия 4
	b[8] = (b[8] & 0x3f) | 0x80 // вариант RFC 4122
	h := fmt.Sprintf("%x", b[:])
	return h[0:8] + "-" + h[8:12] + "-" + h[12:16] + "-" + h[16:20] + "-" + h[20:32], nil
}
