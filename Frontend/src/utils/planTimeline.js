const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const timeZone = "Europe/Moscow";
const dateFormat = new Intl.DateTimeFormat("sv-SE", {
  timeZone, year: "numeric", month: "2-digit", day: "2-digit",
});
const timeFormat = new Intl.DateTimeFormat("ru-RU", {
  timeZone, hour: "2-digit", minute: "2-digit", hourCycle: "h23",
});
const preciseTimeFormat = new Intl.DateTimeFormat("ru-RU", {
  timeZone, hour: "2-digit", minute: "2-digit", second: "2-digit", hourCycle: "h23",
});
const offsetFormat = new Intl.DateTimeFormat("en", { timeZone, timeZoneName: "longOffset" });

export function parsePlanTime(value) {
  if (typeof value !== "string") return NaN;
  const match = /^(\d{4}-\d{2}-\d{2})T(?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d(?:\.\d+)?)?(?:Z|[+-]\d{2}:\d{2})$/.exec(value);
  if (!match) return NaN;
  const day = Date.parse(`${match[1]}T00:00:00Z`);
  if (!Number.isFinite(day) || new Date(day).toISOString().slice(0, 10) !== match[1]) return NaN;
  return Date.parse(value);
}

export function formatPlanTime(instant) {
  if (!Number.isFinite(instant)) return "—";
  const clock = instant % 60_000 === 0 ? timeFormat : preciseTimeFormat;
  return clock.format(instant);
}

export function formatPlanDateTime(value) {
  const instant = parsePlanTime(value);
  if (!Number.isFinite(instant)) return "—";
  const date = dateFormat.format(instant).split("-").reverse().join(".");
  return `${date} ${formatPlanTime(instant)}`;
}

function midnight(date, dayOffset = 0) {
  const utc = Date.parse(`${date}T00:00:00Z`) + dayOffset * DAY;
  const zone = offsetFormat.formatToParts(utc).find((part) => part.type === "timeZoneName").value;
  const offset = zone === "GMT" ? "Z" : zone.slice(3);
  return Date.parse(`${new Date(utc).toISOString().slice(0, 10)}T00:00:00${offset}`);
}

export function buildTimeline(operations) {
  const days = new Map();
  (Array.isArray(operations) ? operations : []).forEach((operation, index) => {
    const start = parsePlanTime(operation?.startAt);
    const finish = parsePlanTime(operation?.finishAt);
    if (!Number.isFinite(start) || !Number.isFinite(finish) || finish <= start) return;

    let partStart = start;
    let partIndex = 0;
    while (partStart < finish) {
      const date = dateFormat.format(partStart);
      const dayStart = midnight(date);
      const dayEnd = midnight(date, 1);
      const partEnd = Math.min(finish, dayEnd);
      if (partEnd <= partStart || !Number.isFinite(partEnd)) break;

      if (!days.has(date)) days.set(date, { date, dayStart, dayEnd, machines: new Map() });
      const day = days.get(date);
      const machine = operation.machine || "Станок не указан";
      if (!day.machines.has(machine)) day.machines.set(machine, []);
      day.machines.get(machine).push({
        operation,
        key: `${operation.scheduledOperationId ?? operation.id ?? index}:${date}:${partIndex}:${index}`,
        start: partStart,
        end: partEnd,
      });
      partStart = partEnd;
      partIndex += 1;
    }
  });

  return [...days.values()].sort((a, b) => a.dayStart - b.dayStart).map((day) => {
    let start = day.dayEnd;
    let end = day.dayStart;
    for (const parts of day.machines.values()) {
      parts.sort((a, b) => a.start - b.start || a.end - b.end);
      for (const part of parts) {
        start = Math.min(start, part.start);
        end = Math.max(end, part.end);
      }
    }
    start = day.dayStart + Math.floor((start - day.dayStart) / HOUR) * HOUR;
    end = Math.min(day.dayEnd, day.dayStart + Math.ceil((end - day.dayStart) / HOUR) * HOUR);
    const step = end - start > 12 * HOUR ? 4 * HOUR : end - start > 6 * HOUR ? 2 * HOUR : HOUR;
    const ticks = [start];
    for (let tick = start + step; tick <= end - step / 2; tick += step) ticks.push(tick);
    ticks.push(end);
    return { ...day, start, end, ticks };
  });
}
