import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { isMock } from "../config/dataMode";
import {
  listNotifications,
  markNotificationRead,
} from "../api/notificationsApi";
import {
  equipmentErrorMessage,
  toNotification,
  toNotificationList,
} from "../utils/equipmentData";
import { notifyNotificationsChanged } from "../utils/notificationEvents";
import NotificationList from "../components/notifications/NotificationList";

const PAGE_SIZE = 50;

function MockNotice() {
  return (
    <div className="order-page">
      <div className="page-header">
        <div>
          <h2>Уведомления</h2>
          <p>Сохранённые уведомления Java о недействительности планов и смене срока.</p>
        </div>
      </div>
      <p className="empty-state">
        Уведомления доступны в режиме Java API. В демонстрационном режиме данные
        намеренно не подставляются.
      </p>
    </div>
  );
}

function ApiNotificationsPage() {
  const navigate = useNavigate();

  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [actionError, setActionError] = useState(null);
  const [busyIds, setBusyIds] = useState([]);
  const [nextOffset, setNextOffset] = useState(0);
  const [hasMore, setHasMore] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);

  const abortRef = useRef(null);
  const mounted = useRef(true);
  const loadMoreRef = useRef(false);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      abortRef.current?.abort();
    };
  }, []);

  async function load() {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;

    setLoading(true);
    setError(null);
    setActionError(null);
    try {
      const data = await listNotifications(
        { unreadOnly: false, limit: PAGE_SIZE, offset: 0 },
        { signal: controller.signal }
      );
      if (controller.signal.aborted || !mounted.current) return;
      setItems(toNotificationList(data?.items));
      setNextOffset(Number(data?.nextOffset) || 0);
      setHasMore(Boolean(data?.hasMore));
    } catch (failure) {
      if (failure?.name === "AbortError" || controller.signal.aborted) return;
      if (!mounted.current) return;
      setItems([]);
      setError(
        equipmentErrorMessage(failure, "Не удалось загрузить уведомления")
      );
    } finally {
      if (!controller.signal.aborted && mounted.current) setLoading(false);
    }
  }

  useEffect(() => {
    load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function loadMore() {
    if (!hasMore || loadingMore || loadMoreRef.current) return;
    loadMoreRef.current = true;
    setLoadingMore(true);
    setActionError(null);
    try {
      const data = await listNotifications({
        unreadOnly: false,
        limit: PAGE_SIZE,
        offset: nextOffset,
      });
      if (!mounted.current) return;
      const nextItems = toNotificationList(data?.items);
      setItems((previous) => {
        const known = new Set(previous.map((item) => item.id));
        return [...previous, ...nextItems.filter((item) => !known.has(item.id))];
      });
      setNextOffset(Number(data?.nextOffset) || nextOffset);
      setHasMore(Boolean(data?.hasMore));
    } catch (failure) {
      if (!mounted.current) return;
      setActionError(
        equipmentErrorMessage(failure, "Не удалось загрузить следующие уведомления")
      );
    } finally {
      loadMoreRef.current = false;
      if (mounted.current) setLoadingMore(false);
    }
  }

  async function handleRead(notificationId) {
    if (busyIds.includes(notificationId)) return;

    setBusyIds((previous) => [...previous, notificationId]);
    setActionError(null);
    try {
      const updated = await markNotificationRead(notificationId);
      if (!mounted.current) return;

      if (updated && typeof updated === "object" && updated.id != null) {
        const next = toNotification(updated);
        setItems((previous) =>
          previous.map((item) => (item.id === notificationId ? next : item))
        );
      } else {
        // Пустой ответ: не имитируем readAt, перечитываем список.
        await load();
      }
      // Счётчик в Header обновляется сразу после успешной отметки.
      notifyNotificationsChanged();
    } catch (failure) {
      if (!mounted.current) return;
      setActionError(
        equipmentErrorMessage(failure, "Не удалось отметить уведомление")
      );
    } finally {
      if (mounted.current) {
        setBusyIds((previous) =>
          previous.filter((id) => id !== notificationId)
        );
      }
    }
  }

  return (
    <div className="order-page">
      <div className="page-header">
        <div>
          <h2>Уведомления</h2>
          <p>
            Недействительность плана и изменение срока. Это сохранённые
            уведомления Java, а не прямое чтение журнала Go.
          </p>
        </div>
        <button
          type="button"
          className="outline-btn"
          disabled={loading}
          onClick={load}
        >
          Обновить
        </button>
      </div>

      {actionError && (
        <p className="error" role="alert">
          {actionError}
        </p>
      )}

      <NotificationList
        items={items}
        loading={loading}
        error={error}
        busyIds={busyIds}
        onRetry={load}
        onRead={handleRead}
        onOpenOrder={(orderId) => navigate(`/orders/${orderId}`)}
      />

      {!loading && !error && hasMore && (
        <div className="form-buttons">
          <button
            type="button"
            className="outline-btn"
            disabled={loadingMore}
            onClick={loadMore}
          >
            {loadingMore ? "Загрузка…" : "Загрузить ещё"}
          </button>
        </div>
      )}
    </div>
  );
}

export default function NotificationsPage() {
  if (isMock) return <MockNotice />;
  return <ApiNotificationsPage />;
}
