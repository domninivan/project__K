import assert from "node:assert/strict";
import test from "node:test";
import { respondToOrderDate } from "../src/api/ordersApi.js";
import { proposeOrderDate, acceptPlan } from "../src/api/planningApi.js";
import { clientCommands, plannerCommands } from "../src/utils/dateAgreement.js";

const plan = { planId: 101, status: "PROPOSED", plannedFinishAt: "2026-12-02T17:00:00+03:00" };
const order = { status: "NEW", calculationState: "LINKED", planId: 101, planStatus: "PROPOSED",
  cancellationState: "NONE", proposalStatus: "NONE" };

test("утверждение становится доступным только после согласия на текущий план", () => {
  assert.equal(plannerCommands(order, plan).propose, true);
  const pending = { ...order, proposalStatus: "PENDING", proposalPlanId: 101, proposedDate: "2026-12-02" };
  assert.equal(plannerCommands(pending, plan).accept, false);
  assert.equal(clientCommands(pending).respond, true);
  const accepted = { ...pending, proposalStatus: "ACCEPTED", agreedDate: "2026-12-02" };
  assert.equal(plannerCommands(accepted, plan).accept, true);
  assert.equal(plannerCommands(accepted, { ...plan, planId: 102 }).accept, false);
  assert.equal(plannerCommands({ ...accepted, cancellationState: "PENDING" }, plan).accept, false);
  assert.equal(clientCommands({ ...pending, planId: 102 }).respond, false);
});

test("отказ и повторный расчёт зависят от подтверждённого состояния Java", () => {
  const rejected = { ...order, proposalStatus: "REJECTED", proposalPlanId: 101 };
  assert.equal(clientCommands(rejected).retryRejection, true);
  assert.equal(plannerCommands(rejected, plan).calculate, false);
  const released = { ...rejected, calculationState: "NOT_CALCULATED", planStatus: "REJECTED", canCalculate: true };
  assert.equal(clientCommands(released).retryRejection, false);
  assert.equal(plannerCommands(released, plan).calculate, true);
  const newPlan = { ...plan, planId: 102 };
  assert.equal(plannerCommands({ ...rejected, planId: 102 }, newPlan).propose, true);
});

test("команды используют контракт Java и сохраняют ошибку 409", async (t) => {
  t.mock.method(globalThis, "fetch", async () => new Response(null, { status: 204 }));
  const restoreStorage = Object.getOwnPropertyDescriptor(globalThis, "sessionStorage");
  Object.defineProperty(globalThis, "sessionStorage", { configurable: true, value: { getItem: () => "test-token" } });
  t.after(() => {
    if (restoreStorage) Object.defineProperty(globalThis, "sessionStorage", restoreStorage);
    else delete globalThis.sessionStorage;
  });
  await proposeOrderDate(15, 101, "Срок по плану");
  await respondToOrderDate(15, 101, false, "Нужен другой срок");
  await acceptPlan(101);
  const requests = fetch.mock.calls.map(({ arguments: [url, options] }) =>
    [url, options.method, options.body && JSON.parse(options.body)]);
  assert.deepEqual(requests, [
    ["/api/planner/orders/15/date-proposal", "POST", { planId: 101, comment: "Срок по плану" }],
    ["/api/orders/15/date-response", "POST", { planId: 101, accepted: false, comment: "Нужен другой срок" }],
    ["/api/planner/plans/101/accept", "POST", undefined],
  ]);
  fetch.mock.mockImplementation(async () => Response.json({ message: "План изменился" }, { status: 409 }));
  await assert.rejects(() => respondToOrderDate(15, 101, true, ""), { status: 409, message: "План изменился" });
});
