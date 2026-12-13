import { parsePlanTime } from "./planTimeline.js";

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
export const MOSCOW = "Europe/Moscow";

function dateFormatter(timeZone) {
  return new Intl.DateTimeFormat("sv-SE", { timeZone, year: "numeric", month: "2-digit", day: "2-digit" });
}

export function resolveEquipmentZone(timeZone) {
  try {
    return dateFormatter(timeZone || MOSCOW).resolvedOptions().timeZone;
  } catch {
    return MOSCOW;
  }
}

export function equipmentDate(instant) {
  return dateFormatter(MOSCOW).format(instant);
}

function localMidnight(day, zoneOffset) {
  const utc = Date.parse(`${day}T00:00:00Z`);
  let instant = utc;
  for (let attempt = 0; attempt < 3; attempt += 1) {
    const offsetName = zoneOffset.formatToParts(instant).find(({ type }) => type === "timeZoneName").value;
    const offset = offsetName === "GMT" ? "Z" : offsetName.slice(3);
    const next = Date.parse(`${day}T00:00:00${offset}`);
    if (next === instant) break;
    instant = next;
  }
  return instant;
}

function nextCalendarDate(day) {
  return new Date(Date.parse(`${day}T00:00:00Z`) + DAY).toISOString().slice(0, 10);
}

function placeInterval(byDate, rowIndex, source, finishAt, from, to, date, place) {
  const sourceStart = parsePlanTime(source?.startAt);
  const sourceEnd = parsePlanTime(finishAt);
  if (!Number.isFinite(sourceStart) || !Number.isFinite(sourceEnd)) return;

  let start = Math.max(sourceStart, from);
  const finish = Math.min(sourceEnd, to);
  while (start < finish) {
    const day = byDate.get(date.format(start));
    if (!day) break;
    const end = Math.min(finish, day.end);
    if (end <= start) break;
    place(day.rows[rowIndex], start, end);
    start = end;
  }
}

function assignLanes(operations) {
  const availableAfter = [];
  operations.sort((left, right) => left.start - right.start || left.end - right.end);
  for (const part of operations) {
    const freeLane = availableAfter.findIndex((finish) => finish <= part.start);
    part.lane = freeLane === -1 ? availableAfter.length : freeLane;
    availableAfter[part.lane] = part.end;
  }
  return Math.max(1, availableAfter.length);
}

export function positionInEquipmentDay(start, end, day) {
  const duration = day.end - day.start;
  return { left: `${(start - day.start) * 100 / duration}%`, width: `${(end - start) * 100 / duration}%` };
}

export function buildEquipmentTimeline(schedule, timezone = schedule?.timezone) {
  const from = parsePlanTime(schedule?.from);
  const to = parsePlanTime(schedule?.to);
  const centers = schedule?.workCenters ?? [];
  if (!(from < to) || !centers.length || to - from > 367 * DAY) return [];

  const timeZone = resolveEquipmentZone(timezone);
  const date = dateFormatter(timeZone);
  const zoneOffset = new Intl.DateTimeFormat("en", { timeZone, timeZoneName: "longOffset" });
  const byDate = new Map();

  for (let key = date.format(from), start = localMidnight(key, zoneOffset); start < to;) {
    const nextDate = nextCalendarDate(key);
    const end = localMidnight(nextDate, zoneOffset);
    if (!(end > start)) break;
    const ticks = [];
    for (let tick = start; tick < end; tick += 3 * HOUR) ticks.push(tick);
    ticks.push(end);
    byDate.set(key, {
      date: key, start, end, ticks,
      rows: centers.map((center) => ({ center, working: [], operations: [] })),
    });
    key = nextDate;
    start = end;
  }

  centers.forEach((center, rowIndex) => {
    (center.workingIntervals ?? []).forEach((interval) => {
      placeInterval(byDate, rowIndex, interval, interval?.endAt, from, to, date,
        (row, start, end) => row.working.push({ start, end }));
    });
    (center.operations ?? []).forEach((operation, index) => {
      placeInterval(byDate, rowIndex, operation, operation?.finishAt, from, to, date,
        (row, start, end) => row.operations.push({ operation, index, start, end }));
    });
  });
  const days = [...byDate.values()];
  for (const day of days) {
    for (const row of day.rows) row.lanes = assignLanes(row.operations);
  }
  return days;
}
