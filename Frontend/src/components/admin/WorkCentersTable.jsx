import styles from "../equipment/Equipment.module.css";
import { operationTypeLabel } from "../../utils/productData";

export default function WorkCentersTable({
  workCenters,
  loading,
  error,
  busyIds = [],
  onRetry,
  onEdit,
  onCalendar,
  onArchive,
}) {
  const rows = Array.isArray(workCenters) ? workCenters : [];

  if (loading) return <p className={styles.empty} role="status">Загрузка станков…</p>;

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
    return <p className={styles.empty}>Станков пока нет.</p>;
  }

  return (
    <div className={styles.table} role="region" aria-label="Станки" tabIndex={0}>
      <table>
        <thead>
          <tr>
            <th scope="col">Код</th>
            <th scope="col">Название</th>
            <th scope="col">Операции</th>
            <th scope="col">Состояние</th>
            <th scope="col">Версия</th>
            <th scope="col">Действия</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((workCenter) => {
            const busy = busyIds.includes(workCenter.id);
            return (
              <tr key={workCenter.id}>
                <td>{workCenter.code}</td>
                <td>{workCenter.title}</td>
                <td>
                  {(workCenter.operationTypes ?? [])
                    .map(operationTypeLabel)
                    .join(", ") || "—"}
                </td>
                <td>
                  {workCenter.active ? (
                    <span className={styles.active}>Активен</span>
                  ) : (
                    <span className={styles.archive}>Архив</span>
                  )}
                </td>
                <td>{workCenter.version}</td>
                <td>
                  <div className={styles.inline}>
                    <button
                      type="button"
                      className="outline-btn"
                      disabled={busy}
                      onClick={() => onEdit(workCenter.id)}
                    >
                      Изменить
                    </button>
                    <button
                      type="button"
                      className="outline-btn"
                      disabled={busy}
                      onClick={() => onCalendar(workCenter.id)}
                    >
                      Календарь
                    </button>
                    <button
                      type="button"
                      className="danger-btn"
                      disabled={busy || !workCenter.active}
                      onClick={() => onArchive(workCenter)}
                    >
                      {busy ? "Выполняется…" : "Архивировать"}
                    </button>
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
