package model

import "time"

type WorkCenter struct {
	ID             int64      `json:"id"`
	Code           string     `json:"code"`
	Title          string     `json:"title"`
	Active         bool       `json:"active"`
	Version        int64      `json:"version"`
	ArchivedAt     *time.Time `json:"archivedAt"`
	OperationTypes []string   `json:"operationTypes"`
}

type CreateWorkCenterRequest struct {
	Code           string   `json:"code"            binding:"required,min=1,max=32"`
	Title          string   `json:"title"           binding:"required,min=1,max=100"`
	Active         *bool    `json:"active"`
	OperationTypes []string `json:"operationTypes" binding:"required,min=1,max=20,dive,required,min=1,max=20"`
}

func (r CreateWorkCenterRequest) IsActiveOrDefault() bool {
	if r.Active == nil {
		return true
	}
	return *r.Active
}

// UpdateWorkCenterRequest — вход PUT /api/work-centers/{id}:
// справочные поля + оптимистичная блокировка по version. commandId
// необязателен (#61): при инвалидировании планов попадает в журнал
// plan_change, пустой заменяется серверным UUID.
type UpdateWorkCenterRequest struct {
	Code            string   `json:"code"            binding:"required,min=1,max=32"`
	Title           string   `json:"title"           binding:"required,min=1,max=100"`
	OperationTypes  []string `json:"operationTypes"  binding:"max=20,dive,required,min=1,max=20"`
	ExpectedVersion int64    `json:"expectedVersion" binding:"required,min=1"`
	CommandId       string   `json:"commandId"`
}

// ArchiveWorkCenterRequest — вход POST /api/work-centers/{id}/archive.
// archivedAt назначает сервер (текущий момент), задним числом задавать нельзя.
type ArchiveWorkCenterRequest struct {
	ExpectedVersion int64  `json:"expectedVersion" binding:"required,min=1"`
	CommandId       string `json:"commandId"`
}
