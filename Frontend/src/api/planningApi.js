import { requestJson } from "./httpClient.js";

// Рассчитывает производственный план заказа.
// Возвращает ProductionPlanResponse: { planId, orderId, plannedStartAt,
// plannedFinishAt, dueDate, onTime, status, items: [...] }.
export async function calculatePlan(orderId) {
  return requestJson(`/api/planner/orders/${orderId}`, {
    method: "POST",
  });
}

// Возвращает текущий план заказа (404, если план ещё не рассчитан).
export async function getOrderPlan(orderId) {
  return requestJson(`/api/planner/orders/${orderId}`);
}

export function proposeOrderDate(orderId, planId, comment) {
  return requestJson(`/api/planner/orders/${orderId}/date-proposal`, {
    method: "POST", body: JSON.stringify({ planId, comment }),
  });
}

export function acceptPlan(planId) {
  return requestJson(`/api/planner/plans/${planId}/accept`, { method: "POST" });
}
