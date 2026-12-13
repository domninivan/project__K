import { requestJson } from "./httpClient.js";
import { buildQuery } from "./query.js";

// Сохранённые Java-уведомления (не прямое чтение Go plan_change).
//
// GET /api/notifications → Notification[]; limit/offset pagination.
// GET /api/notifications/unread-count → { count }
// POST /api/notifications/{id}/read → 204, без тела.
//
// Опрос счётчика выполняет контейнер/хук, а не этот модуль.

export async function listNotifications(
  { unreadOnly = false, limit = 50, offset = 0 } = {},
  { signal } = {}
) {
  const query = buildQuery({ unreadOnly, limit, offset });
  const items = await requestJson(`/api/notifications${query}`, { signal });
  if (!Array.isArray(items)) throw new Error("Некорректный список уведомлений Java");
  return { items, nextOffset: offset + items.length, hasMore: items.length === limit };
}

export function getUnreadNotificationCount({ signal } = {}) {
  return requestJson("/api/notifications/unread-count", { signal });
}

export function markNotificationRead(id) {
  return requestJson(`/api/notifications/${encodeURIComponent(id)}/read`, {
    method: "POST",
  });
}
