package model

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"time"
)

// Типы журнала planning_command (миграция 000008). Пока одна команда;
// новые идемпотентные команды добавляются в CHECK миграции.
const CommandRecalculatePlan = "RECALCULATE_PLAN"

// PlanningCommand — строка журнала идемпотентных команд (#62): повтор
// команды с тем же commandId и тем же телом (request_hash) возвращает
// сохранённый результат без новых записей; то же commandId с другим
// телом — конфликт (ErrIdempotencyKeyReused).
type PlanningCommand struct {
	ID              int64
	CommandId       string
	CommandType     string // CommandRecalculatePlan
	ExternalOrderID int64
	RequestHash     string
	ResultPlanID    int64 // 0, если команда не завершилась (не записывается)
	CreatedAt       time.Time
}

// RecalculatePlanRequest — вход POST /api/plans/orders/{orderId}/recalculate.
// planningRequest — обычный PlanningRequest (включая orderId); orderId пути
// обязан совпадать с planningRequest.orderId (проверяет сервис).
type RecalculatePlanRequest struct {
	CommandId       string          `json:"commandId"       binding:"required"`
	PreviousPlanID  int64           `json:"previousPlanId"  binding:"required,min=1"`
	PlanningRequest PlanningRequest `json:"planningRequest" binding:"required"`
}

// Validate — commandId обязателен и должен быть UUID; вложенный запрос
// валидируется по правилам PlanningRequest.Validate.
func (r RecalculatePlanRequest) Validate() error {
	if err := ValidateUUID(r.CommandId); err != nil {
		return err
	}
	return r.PlanningRequest.Validate()
}

// RecalculatePlanResponse — ответ пересчёта: обычный ProductionPlanResponse
// (новый план в статусе PROPOSED) плюс идентификатор заменённого плана.
// Встраивание даёт плоский JSON: поля плана и replacesPlanId на одном уровне.
type RecalculatePlanResponse struct {
	ProductionPlanResponse
	ReplacesPlanID int64 `json:"replacesPlanId"`
}

// RequestHash — канонический хэш тела планирования для журнала команд:
// sha256 от JSON-маршалинга структуры (порядок полей фиксирован объявлением).
// Повтор запроса с теми же значениями даёт тот же хэш; любое отличие тела —
// другой хэш -> IDEMPOTENCY_KEY_REUSED.
func (r RecalculatePlanRequest) RequestHash() (string, error) {
	b, err := json.Marshal(r.PlanningRequest)
	if err != nil {
		return "", fmt.Errorf("marshal planning request for hash: %w", err)
	}
	sum := sha256.Sum256(b)
	return hex.EncodeToString(sum[:]), nil
}
