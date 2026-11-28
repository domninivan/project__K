// Приведение ответа Java-планировщика к форме для таблицы и Ганта.
//
// Реальный ответ — ProductionPlanResponse с items[].operations[] и моментами
// времени OffsetDateTime; компоненты показа ожидают плоский список операций
// с полями productTitle/name/machine/start/end/quantity и finishDate.

const OPERATION_TYPE_NAMES = {
  CUTTING: "Резка",
  TURNING: "Точение",
  MILLING: "Фрезерование",
  GRINDING: "Шлифование",
  DRILLING: "Сверление",
  INSPECTION: "Контроль",
};

export function operationTypeName(type) {
  return OPERATION_TYPE_NAMES[type] ?? type ?? "Операция";
}

// OffsetDateTime → "HH:MM" (МСК).
function formatClock(iso) {
  if (!iso) return "";
  return new Intl.DateTimeFormat("ru-RU", {
    timeZone: "Europe/Moscow",
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
  }).format(new Date(iso));
}

// OffsetDateTime → "YYYY-MM-DD" (МСК).
function formatDateOnly(iso) {
  if (!iso) return "";
  return new Intl.DateTimeFormat("sv-SE", {
    timeZone: "Europe/Moscow",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(new Date(iso));
}

// OffsetDateTime → "ДД.ММ.ГГГГ" (для текста «Прогноз завершения»).
export function formatForecastDate(iso) {
  const value = formatDateOnly(iso);
  if (!value) return "—";
  const [year, month, day] = value.split("-");
  return `${day}.${month}.${year}`;
}

// Плоский список операций + finishDate для таблицы и Ганта.
export function flattenPlan(plan, order) {
  const operations = [];
  for (const item of plan?.items ?? []) {
    const product = (order?.items ?? []).find(
      (orderItem) => orderItem.productId === item.productId
    );
    for (const operation of item.operations ?? []) {
      operations.push({
        id: operation.scheduledOperationId ?? `${item.orderItemId}:${operation.sequenceNumber}`,
        productTitle: product?.productTitle ?? `Изделие ${item.productId}`,
        name: operationTypeName(operation.operationType),
        machine: operation.workCenterCode ?? operation.workCenterTitle ?? "",
        start: formatClock(operation.startAt),
        end: formatClock(operation.finishAt),
        quantity: item.quantity,
      });
    }
  }
  return {
    status: plan?.status,
    onTime: plan?.onTime,
    finishDate: formatDateOnly(plan?.plannedFinishAt),
    operations,
  };
}
