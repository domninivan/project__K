import styles from "./Equipment.module.css";
import {
  formatSecondsAsHours,
  formatUtilizationPercent,
} from "./equipmentDisplay";

export default function EquipmentDaysTable({ days, loading, error, onRetry }) {
  const data = Array.isArray(days) ? days : [];

  if (loading) return <p className={styles.empty} role="status">Загрузка детализации…</p>;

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

  if (data.length === 0) {
    return <p className={styles.empty}>Детализация по дням пуста.</p>;
  }

  return (
    <div className={styles.table} role="region" aria-label="Загрузка по дням" tabIndex={0}>
      <table>
        <thead>
          <tr>
            <th scope="col">Дата</th>
            <th scope="col">Фонд, ч</th>
            <th scope="col">Утверждено, ч</th>
            <th scope="col">Предварительно, ч</th>
            <th scope="col">Свободно, ч</th>
            <th scope="col">Загрузка</th>
          </tr>
        </thead>
        <tbody>
          {data.map((day) => (
            <tr key={day.date}>
              <td>{day.date}</td>
              <td>{formatSecondsAsHours(day.availableSeconds)}</td>
              <td>{formatSecondsAsHours(day.acceptedSeconds)}</td>
              <td>{formatSecondsAsHours(day.proposedSeconds)}</td>
              <td>{formatSecondsAsHours(day.freeSeconds)}</td>
              <td>{formatUtilizationPercent(day.utilizationPercent)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
