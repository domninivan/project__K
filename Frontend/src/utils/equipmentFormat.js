// Форматирование данных загрузки оборудования для отображения.
//
// Важно: здесь только форматирование. Фронт не считает рабочие смены,
// не пересчитывает проценты и не усредняет их по дням — эти значения
// приходят с сервера (#63). Время показываем явно в Europe/Moscow,
// а не в локальной зоне браузера.

export const EQUIPMENT_TIMEZONE = "Europe/Moscow";

const dateTimeFormatter = new Intl.DateTimeFormat("ru-RU", {
  timeZone: EQUIPMENT_TIMEZONE,
  day: "2-digit",
  month: "2-digit",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
});

const dateFormatter = new Intl.DateTimeFormat("ru-RU", {
  timeZone: EQUIPMENT_TIMEZONE,
  day: "2-digit",
  month: "2-digit",
  year: "numeric",
});

// RFC3339 → «дд.мм.гггг чч:мм» в МСК. null/пусто/невалидная дата → «—».
export function formatMoscowDateTime(value) {
  if (!value) return "—";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "—";
  return dateTimeFormatter.format(date);
}

// YYYY-MM-DD или RFC3339 → «дд.мм.гггг» в МСК.
export function formatMoscowDate(value) {
  if (!value) return "—";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "—";
  return dateFormatter.format(date);
}

// Секунды → часы с двумя знаками только для отображения.
export function formatSecondsAsHours(seconds) {
  if (seconds === null || seconds === undefined) return "—";
  const value = Number(seconds);
  if (!Number.isFinite(value)) return "—";
  return (value / 3600).toFixed(2);
}

// Процент приходит с сервера. null при нулевом фонде → «—», не «0%».
export function formatUtilizationPercent(percent) {
  if (percent === null || percent === undefined) return "—";
  const value = Number(percent);
  if (!Number.isFinite(value)) return "—";
  return `${value.toLocaleString("ru-RU", { maximumFractionDigits: 2 })}%`;
}
