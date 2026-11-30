import { parsePlanTime } from "./planTimeline.js";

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

// OffsetDateTime → "YYYY-MM-DD" (МСК).
function formatDateOnly(iso) {
  const instant = parsePlanTime(iso);
  if (!Number.isFinite(instant)) return "";
  return new Intl.DateTimeFormat("sv-SE", {
    timeZone: "Europe/Moscow",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(instant);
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
    const orderItems = order?.items ?? [];
    const product = orderItems.find((orderItem) => orderItem.id === item.orderItemId)
      ?? orderItems.find((orderItem) => orderItem.productId === item.productId);
    for (const operation of item.operations ?? []) {
      operations.push({
        id: operation.scheduledOperationId ?? `${item.orderItemId}:${operations.length}`,
        scheduledOperationId: operation.scheduledOperationId,
        operationId: operation.operationId,
        productId: item.productId,
        productTitle: product?.productTitle ?? `Изделие ${item.productId}`,
        name: operationTypeName(operation.operationType),
        machine: operation.workCenterCode ?? operation.workCenterTitle ?? "",
        startAt: operation.startAt,
        finishAt: operation.finishAt,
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
