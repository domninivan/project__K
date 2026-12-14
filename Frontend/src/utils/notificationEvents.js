// Лёгкое событие «уведомления изменились».
//
// Нужно, чтобы счётчик в Header обновился сразу после успешной отметки
// «прочитано» на странице уведомлений, не заводя отдельный контекст.

const EVENT_NAME = "app:notifications-changed";

export function notifyNotificationsChanged() {
  if (typeof window !== "undefined") {
    window.dispatchEvent(new Event(EVENT_NAME));
  }
}

export function subscribeNotificationsChanged(handler) {
  if (typeof window === "undefined") {
    return () => {};
  }
  window.addEventListener(EVENT_NAME, handler);
  return () => window.removeEventListener(EVENT_NAME, handler);
}
