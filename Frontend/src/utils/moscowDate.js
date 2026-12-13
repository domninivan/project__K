// Календарные даты для API и форм.
//
// Москва — UTC+3 круглый год, поэтому смещение задаётся явно строкой
// «+03:00». Локальная полночь браузера не используется: это важно для
// периодов и для даты начала действия календаря.

export const MOSCOW_OFFSET = "+03:00";

// Сегодняшняя календарная дата в МСК, YYYY-MM-DD.
export function todayInMoscow() {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Europe/Moscow",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(new Date());
}

export function isValidIsoDate(value) {
  return typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value);
}

// Прибавляет дни к YYYY-MM-DD без участия зоны браузера.
export function addDays(isoDate, days) {
  if (!isValidIsoDate(isoDate)) return isoDate;
  const [year, month, day] = isoDate.split("-").map(Number);
  const date = new Date(Date.UTC(year, month - 1, day) + days * 86400000);
  return [
    date.getUTCFullYear(),
    String(date.getUTCMonth() + 1).padStart(2, "0"),
    String(date.getUTCDate()).padStart(2, "0"),
  ].join("-");
}

export function maxIsoDate(left, right) {
  return left >= right ? left : right;
}

// Начало календарного дня в МСК: 2026-12-14 → 2026-12-14T00:00:00+03:00.
export function moscowDayStart(isoDate) {
  return `${isoDate}T00:00:00${MOSCOW_OFFSET}`;
}

// Исключающая граница: конец дня to → начало следующего дня в МСК.
export function moscowDayExclusiveEnd(isoDate) {
  return `${addDays(isoDate, 1)}T00:00:00${MOSCOW_OFFSET}`;
}
