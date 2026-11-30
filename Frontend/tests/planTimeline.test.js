import assert from "node:assert/strict";
import test from "node:test";
import { flattenPlan } from "../src/utils/planDisplay.js";
import { buildTimeline, formatPlanDateTime, formatPlanTime } from "../src/utils/planTimeline.js";
import { multidayPlan, testOrder } from "./fixtures/multidayPlan.js";

test("одна операция из Go отображается как три интервала в трёх днях", () => {
  const { operations } = flattenPlan(multidayPlan, testOrder);
  assert.deepEqual(operations.map((op) => op.scheduledOperationId), [1001, 1002, 1003]);
  assert.deepEqual(operations.map((op) => op.operationId), [10, 10, 10]);
  assert.equal(operations[0].quantity, undefined);
  const days = buildTimeline(operations);
  assert.deepEqual(days.map((day) => day.date), ["2026-11-30", "2026-12-01", "2026-12-02"]);
  assert.deepEqual(days.map((day) => {
    const [part] = day.machines.get("TURN-001");
    return [formatPlanTime(part.start), formatPlanTime(part.end)];
  }), [["09:00", "17:00"], ["09:00", "17:00"], ["09:00", "13:00"]]);
});

const interval = (id, machine, startAt, finishAt) => ({ scheduledOperationId: id, machine, startAt, finishAt });

test("станки делят шкалу дня, перерыв и выходные остаются пустыми", () => {
  const days = buildTimeline([
    interval(1, "A", "2026-12-04T06:00Z", "2026-12-04T08:00Z"),
    interval(2, "A", "2026-12-04T13:00+03:00", "2026-12-04T15:00+03:00"),
    interval(3, "B", "2026-12-04T08:00+03:00", "2026-12-04T17:00+03:00"),
    interval(4, "A", "2026-12-07T09:00+03:00", "2026-12-07T11:00+03:00"),
  ]);
  assert.deepEqual(days.map((day) => day.date), ["2026-12-04", "2026-12-07"]);
  assert.equal(days[0].machines.size, 2);
  const [first, second] = days[0].machines.get("A");
  assert.equal(second.start - first.end, 2 * 3_600_000);
  assert.equal(formatPlanTime(days[0].start), "08:00");
  assert.equal(formatPlanTime(days[0].end), "17:00");
});

test("полночь определяется по Москве и сохраняет исходный идентификатор", () => {
  const op = interval(1, "A", "2026-11-30T20:59:30Z", "2026-11-30T21:00:30Z");
  const days = buildTimeline([op]);
  assert.deepEqual(days.map((day) => day.date), ["2026-11-30", "2026-12-01"]);
  const parts = days.map((day) => day.machines.get("A")[0]);
  assert.equal(parts[0].end, parts[1].start);
  assert.notEqual(parts[0].key, parts[1].key);
  assert.deepEqual(parts.map((part) => part.operation.scheduledOperationId), [1, 1]);
  assert.equal(formatPlanDateTime(op.startAt), "30.11.2026 23:59:30");
  assert.equal(formatPlanDateTime(op.finishAt), "01.12.2026 00:00:30");
});

test("пустые, нулевые, обратные и некорректные интервалы пропускаются", () => {
  const valid = "2026-12-01T09:00:00+03:00";
  assert.deepEqual(buildTimeline(), []);
  assert.deepEqual(buildTimeline([
    null,
    interval(1, "A", valid, valid),
    interval(2, "A", valid, "2026-12-01T08:00:00+03:00"),
    interval(3, "A", "2026-11-31T08:00:00+03:00", valid),
    interval(4, "A", "2026-12-01T08:00:00", valid),
    interval(5, "A", "bad", valid),
  ]), []);
});
