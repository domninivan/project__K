import { formatMoscowDateTime } from "../../utils/equipmentFormat";

// Временная заглушка компонента #66 NotificationList.
// Контракт: Frontend/docs/components-contract-66.md, раздел NotificationList.

const TYPE_LABELS = {
  PLAN_INVALIDATED: "План недействителен",
  ORDER_DATE_CHANGED: "Изменение срока",
};

export default function NotificationList({
  items,
  loading,
  error,
  busyIds = [],
  onRetry,
  onRead,
  onOpenOrder,
}) {
  const rows = Array.isArray(items) ? items : [];

  if (loading) return <p className="empty-state">Загрузка уведомлений…</p>;

  if (error) {
    return (
      <div className="card form-card" role="alert">
        <p className="error">{error}</p>
        <div className="inline-actions">
          <button type="button" className="outline-btn" onClick={onRetry}>
            Повторить
          </button>
        </div>
      </div>
    );
  }

  if (rows.length === 0) {
    return <p className="empty-state">Уведомлений пока нет.</p>;
  }

  return (
    <div className="card table-wrap">
      <table>
        <thead>
          <tr>
            <th>Заказ</th>
            <th>Событие</th>
            <th>Причина</th>
            <th>Прежний срок</th>
            <th>Новый срок</th>
            <th>Создано</th>
            <th>Состояние</th>
            <th>Действия</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((notification) => {
            const busy = busyIds.includes(notification.id);
            return (
              <tr key={notification.id}>
                <td>{notification.orderId}</td>
                <td>{TYPE_LABELS[notification.type] ?? notification.type}</td>
                <td>{notification.reason || "—"}</td>
                <td>{formatMoscowDateTime(notification.oldFinishAt)}</td>
                <td>
                  {notification.newFinishAt
                    ? formatMoscowDateTime(notification.newFinishAt)
                    : "Новый срок ещё не рассчитан"}
                </td>
                <td>{formatMoscowDateTime(notification.createdAt)}</td>
                <td>
                  {notification.readAt ? (
                    <span className="badge">Прочитано</span>
                  ) : (
                    <span className="badge status-new">Не прочитано</span>
                  )}
                </td>
                <td>
                  <div className="inline-actions compact">
                    <button
                      type="button"
                      className="outline-btn"
                      onClick={() => onOpenOrder(notification.orderId)}
                    >
                      Открыть заказ
                    </button>
                    {!notification.readAt && (
                      <button
                        type="button"
                        className="outline-btn"
                        disabled={busy}
                        onClick={() => onRead(notification.id)}
                      >
                        {busy ? "Отмечаем…" : "Прочитано"}
                      </button>
                    )}
                  </div>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
