// Приведение ответов Java к типам контракта #66.
//
// Контейнеры страниц используют эти функции, чтобы компоненты получали
// предсказуемые поля: operationTypes всегда массив, дни календаря — с
// временем HH:mm, сортировка по дню недели, отсутствие дней = выходные.

function toClock(value) {
  if (typeof value !== "string" || value === "") return "";
  return value.slice(0, 5);
}

export function toWorkCenter(dto) {
  if (!dto || typeof dto !== "object") return null;
  return {
    id: dto.id,
    code: dto.code ?? "",
    title: dto.title ?? "",
    active: dto.active !== false,
    operationTypes: Array.isArray(dto.operationTypes) ? dto.operationTypes : [],
    version: dto.version,
    archivedAt: dto.archivedAt ?? null,
  };
}

export function toWorkCenterList(data) {
  return (Array.isArray(data) ? data : []).map(toWorkCenter).filter(Boolean);
}

export function toWorkCenterForm(dto) {
  const workCenter = toWorkCenter(dto);
  return {
    code: workCenter?.code ?? "",
    title: workCenter?.title ?? "",
    operationTypes: workCenter?.operationTypes ?? [],
  };
}

export function toCalendarDays(dto) {
  const days = Array.isArray(dto?.days) ? dto.days : [];
  return days
    .filter((day) => day && typeof day.dayOfWeek === "number")
    .map((day) => ({
      dayOfWeek: day.dayOfWeek,
      startTime: toClock(day.startTime),
      endTime: toClock(day.endTime),
    }))
    .sort((left, right) => left.dayOfWeek - right.dayOfWeek);
}

export function toCalendarForm(dto, fallbackDate) {
  return {
    effectiveFrom: dto?.effectiveFrom ?? fallbackDate ?? "",
    days: toCalendarDays(dto),
  };
}

export function toNotification(dto) {
  if (!dto || typeof dto !== "object") return null;
  return {
    id: dto.id,
    orderId: dto.orderId,
    type: dto.type ?? "ORDER_DATE_CHANGED",
    reason: dto.reason ?? "",
    oldDate: dto.oldDate ?? null,
    newDate: dto.newDate ?? null,
    createdAt: dto.createdAt ?? null,
    readAt: dto.readAt ?? null,
  };
}

export function toNotificationList(data) {
  return (Array.isArray(data) ? data : []).map(toNotification).filter(Boolean);
}

// Планы, затронутые изменением календаря/архивацией. Формат может прийти
// в успешном ответе или в details ошибки 409.
export function toAffectedPlans(value) {
  if (!value) return [];
  if (Array.isArray(value)) return value.filter(Boolean);
  if (Array.isArray(value.affectedPlans)) return value.affectedPlans.filter(Boolean);
  if (Array.isArray(value.details)) return value.details.filter(Boolean);
  if (Array.isArray(value.details?.affectedPlans)) {
    return value.details.affectedPlans.filter(Boolean);
  }
  return [];
}

// Известные ограничения объясняем пользователю без внутренних сообщений Go.
export function equipmentErrorMessage(failure, prefix) {
  if (failure?.code === "PLAN_ALREADY_STARTED") {
    return "Время начала одного из производственных планов с этим станком уже наступило. Поэтому изменить оборудование или календарь сейчас нельзя. Обратитесь к планировщику. Данные не изменены.";
  }
  const message = failure?.message || "Неизвестная ошибка";
  const code = failure?.code ? ` Код: ${failure.code}.` : "";
  return `${prefix ? `${prefix}: ` : ""}${message}${code}`;
}
