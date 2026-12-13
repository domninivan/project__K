import { requestJson } from "./httpClient.js";
import { buildQuery } from "./query.js";

// Сохранённые Java-уведомления (не прямое чтение Go plan_change).
//
// GET /api/notifications → { items: [...], nextAfterId, hasMore }
// GET /api/notifications/unread-count → { count }
// POST /api/notifications/{id}/read → обновлённое уведомление.
//
// Опрос счётчика выполняет контейнер/хук, а не этот модуль.

export function listNotifications(
  { unreadOnly = false, limit = 50, afterId = 0 } = {},
  { signal } = {}
) {
  const query = buildQuery({ unreadOnly, limit, afterId });
  return requestJson(`/api/notifications${query}`, { signal });
}

export function getUnreadNotificationCount({ signal } = {}) {
  return requestJson("/api/notifications/unread-count", { signal });
}

export function markNotificationRead(id) {
  return requestJson(`/api/notifications/${encodeURIComponent(id)}/read`, {
    method: "POST",
  });
}
