import styles from "../equipment/Equipment.module.css";
import { formatMoscowDateTime } from "../equipment/equipmentDisplay";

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

  if (loading) return <p className={styles.empty} role="status">Загрузка уведомлений…</p>;

  if (error) {
    return (
      <div className={styles.panel} role="alert">
        <p className={styles.error}>{error}</p>
        <div className={styles.inline}>
          <button type="button" className="outline-btn" onClick={onRetry}>
            Повторить
          </button>
        </div>
      </div>
    );
  }

  if (rows.length === 0) {
    return <p className={styles.empty}>Уведомлений пока нет.</p>;
  }

  return (
    <div className={styles.table} role="region" aria-label="Уведомления" tabIndex={0}>
      <table>
        <thead>
          <tr>
            <th scope="col">Заказ</th>
            <th scope="col">Событие</th>
            <th scope="col">Причина</th>
            <th scope="col">Прежний срок</th>
            <th scope="col">Новый срок</th>
            <th scope="col">Создано</th>
            <th scope="col">Состояние</th>
            <th scope="col">Действия</th>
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
                    <span className={styles.archive}>Прочитано</span>
                  ) : (
                    <span className={styles.new}>Не прочитано</span>
                  )}
                </td>
                <td>
                  <div className={styles.inline}>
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
                        {busy ? "Отмечаем…" : "Отметить прочитанным"}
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
