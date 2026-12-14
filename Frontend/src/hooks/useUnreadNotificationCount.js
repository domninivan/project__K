import { useCallback, useEffect, useRef, useState } from "react";
import { getUnreadNotificationCount } from "../api/notificationsApi.js";
import { subscribeNotificationsChanged } from "../utils/notificationEvents.js";

const POLL_INTERVAL_MS = 30000;

// Счётчик непрочитанных уведомлений для Header.
//
// - опрос раз в 30 секунд только в видимой вкладке;
// - обновление на focus/visibilitychange и после успешной отметки;
// - при hidden таймер останавливается, при unmount/logout убирается;
// - одновременные одинаковые запросы не запускаются;
// - таймер не выполняет пересчёт, архивацию или PUT.
export function useUnreadNotificationCount({ enabled }) {
  const [count, setCount] = useState(0);
  const [error, setError] = useState(null);

  const inFlight = useRef(false);
  const mounted = useRef(true);
  const enabledRef = useRef(enabled);
  const timerRef = useRef(null);

  enabledRef.current = enabled;

  const refresh = useCallback(async () => {
    if (!enabledRef.current || inFlight.current) return;
    if (typeof document !== "undefined" && document.visibilityState === "hidden") {
      return;
    }

    inFlight.current = true;
    try {
      const data = await getUnreadNotificationCount();
      if (!mounted.current || !enabledRef.current) return;
      const next = Number(data?.count);
      setCount(Number.isFinite(next) && next >= 0 ? next : 0);
      setError(null);
    } catch (failure) {
      if (!mounted.current || !enabledRef.current) return;
      if (failure?.name === "AbortError") return;
      setError(failure?.message || "Не удалось получить счётчик уведомлений");
    } finally {
      inFlight.current = false;
    }
  }, []);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  useEffect(() => {
    if (!enabled) {
      setCount(0);
      setError(null);
      return undefined;
    }

    function stopTimer() {
      if (timerRef.current != null) {
        clearInterval(timerRef.current);
        timerRef.current = null;
      }
    }

    function startTimer() {
      stopTimer();
      timerRef.current = setInterval(() => {
        if (document.visibilityState === "visible") refresh();
      }, POLL_INTERVAL_MS);
    }

    function onVisibilityChange() {
      if (document.visibilityState === "visible") {
        refresh();
        startTimer();
      } else {
        // В скрытой вкладке опрос прекращается.
        stopTimer();
      }
    }

    function onFocus() {
      if (document.visibilityState === "visible") refresh();
    }

    function onOnline() {
      refresh();
    }

    if (document.visibilityState === "visible") {
      refresh();
      startTimer();
    }

    document.addEventListener("visibilitychange", onVisibilityChange);
    window.addEventListener("focus", onFocus);
    window.addEventListener("online", onOnline);
    const unsubscribe = subscribeNotificationsChanged(refresh);

    return () => {
      stopTimer();
      document.removeEventListener("visibilitychange", onVisibilityChange);
      window.removeEventListener("focus", onFocus);
      window.removeEventListener("online", onOnline);
      unsubscribe();
    };
  }, [enabled, refresh]);

  return { count, error, refresh };
}
