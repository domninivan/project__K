import { OPERATION_TYPES, operationTypeLabel } from "../../utils/productData.js";
import { formatPlanDateTime } from "../../utils/planTimeline.js";

export const operationOptions = OPERATION_TYPES.map((value) => ({ value, label: operationTypeLabel(value) }));

export const formatMoscowDateTime = formatPlanDateTime;

export function formatMoscowDate(value) {
  if (/^\d{4}-\d{2}-\d{2}$/.test(value ?? "")) return value.split("-").reverse().join(".");
  return formatPlanDateTime(value).split(" ")[0];
}

export function formatSecondsAsHours(seconds) {
  return Number.isFinite(seconds) ? (seconds / 3600).toFixed(2).replace(".", ",") : "—";
}

export function formatUtilizationPercent(percent) {
  return Number.isFinite(percent) ? `${percent.toLocaleString("ru-RU", { maximumFractionDigits: 2 })}%` : "—";
}
