// Преобразования DTO Java к данным компонентов #65.
// Компоненты не должны видеть материалы и служебные поля, которые не входят
// в контракт; версию изделия хранит контейнер.

export const OPERATION_TYPES = [
  "CUTTING",
  "TURNING",
  "MILLING",
  "GRINDING",
  "DRILLING",
  "INSPECTION",
];

export const OPERATION_TYPE_LABELS = {
  CUTTING: "Резка",
  TURNING: "Точение",
  MILLING: "Фрезерование",
  GRINDING: "Шлифование",
  DRILLING: "Сверление",
  INSPECTION: "Контроль",
};

export function operationTypeLabel(type) {
  return OPERATION_TYPE_LABELS[type] ?? type ?? "Неизвестная операция";
}

function toSafeNumber(value, fallback) {
  if (value === null || value === undefined || value === "") return fallback;
  const number = Number(value);
  return Number.isFinite(number) ? number : fallback;
}

function toNullableNumber(value) {
  if (value === null || value === undefined || value === "") return null;
  const number = Number(value);
  return Number.isFinite(number) ? number : null;
}

export function toProductSummary(raw) {
  if (!raw || typeof raw !== "object") return null;
  return {
    id: toSafeNumber(raw.id, null),
    article: typeof raw.article === "string" ? raw.article : "",
    title: typeof raw.title === "string" ? raw.title : "",
    unit: raw.unit === "PCS" || raw.unit == null ? "PCS" : String(raw.unit),
    description: raw.description ?? null,
    material: raw.material ?? null,
    active: raw.active !== false,
    version: toSafeNumber(raw.version, 0),
  };
}

export function toProductDetail(raw) {
  const summary = toProductSummary(raw);
  if (!summary) return null;
  return {
    ...summary,
    lengthMm: toNullableNumber(raw.lengthMm),
    widthMm: toNullableNumber(raw.widthMm),
    heightMm: toNullableNumber(raw.heightMm),
    diameterMm: toNullableNumber(raw.diameterMm),
    imageUrl: raw.imageUrl ?? null,
    operations: toOperationForms(raw.operations),
  };
}

export function toProductForm(product) {
  return {
    article: product?.article ?? "",
    title: product?.title ?? "",
    unit: "PCS",
    description: product?.description ?? "",
    material: product?.material ?? "",
    lengthMm: product?.lengthMm == null ? "" : String(product.lengthMm),
    widthMm: product?.widthMm == null ? "" : String(product.widthMm),
    heightMm: product?.heightMm == null ? "" : String(product.heightMm),
    diameterMm: product?.diameterMm == null ? "" : String(product.diameterMm),
    imageUrl: product?.imageUrl ?? "",
  };
}

export function emptyProductForm() {
  return toProductForm(null);
}

export function toOperationForms(operations) {
  if (!Array.isArray(operations)) return [];
  return operations
    .map((operation, index) => ({
      clientKey:
        operation?.id == null
          ? `server-new-${index}`
          : `existing-${operation.id}`,
      id: operation?.id == null ? null : toSafeNumber(operation.id, null),
      sequenceNumber: toSafeNumber(operation?.sequenceNumber, index + 1),
      operationType: OPERATION_TYPES.includes(operation?.operationType)
        ? operation.operationType
        : "CUTTING",
      timePerUnitSeconds:
        operation?.timePerUnitSeconds == null
          ? ""
          : String(operation.timePerUnitSeconds),
    }))
    .sort((left, right) => left.sequenceNumber - right.sequenceNumber)
    .map((operation, index) => ({ ...operation, sequenceNumber: index + 1 }));
}

// В списке показываем первое предложение, полное описание остаётся в карточке.
export function shortProductDescription(description) {
  const text = (description ?? "").replace(/\s+/gu, " ").trim();
  if (!text) return "Описание не указано";
  const sentence = text.match(/^.*?[.!?](?=\s|$)/u)?.[0] ?? text;
  if (sentence.length <= 120) return sentence;
  const prefix = sentence.slice(0, 119);
  const space = prefix.lastIndexOf(" ");
  return `${prefix.slice(0, space > 60 ? space : 119)}…`;
}

// Java может вернуть operations[0].timePerUnitSeconds; компоненты ожидают
// operations.0.timePerUnitSeconds.
export function normalizeFieldErrors(fieldErrors) {
  const result = {};
  if (!fieldErrors || typeof fieldErrors !== "object") return result;

  for (const [rawKey, rawValue] of Object.entries(fieldErrors)) {
    if (typeof rawValue !== "string" || rawValue.trim() === "") continue;
    let key = rawKey.replace(/\[(\d+)\]/g, ".$1");
    if (key === "imageUrlValid") key = "imageUrl";
    result[key] = rawValue;
  }
  return result;
}
