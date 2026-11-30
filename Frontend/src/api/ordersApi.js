import { requestJson } from "./httpClient.js";

// Возвращает массив заказов.
export async function getOrders() {
  return requestJson("/api/orders");
}

// Возвращает один заказ по id. Если заказ не найден, сервер отвечает 404.
export async function getOrderById(id) {
  return requestJson(`/api/orders/${id}`);
}

export function respondToOrderDate(orderId, planId, accepted, comment) {
  return requestJson(`/api/orders/${orderId}/date-response`, {
    method: "POST", body: JSON.stringify({ planId, accepted, comment }),
  });
}

// Создаёт заказ. payload уже имеет вид:
// { dueDate, comment, items: [{ productId, quantity }] }.
export async function createOrder(payload) {
  return requestJson("/api/orders", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
    },
    body: JSON.stringify(payload),
  });
}

// Отменяет заказ. Возвращает заказ со статусом CANCELLED.
export async function cancelOrder(id) {
  return requestJson(`/api/orders/${id}`, {
    method: "DELETE",
  });
}
