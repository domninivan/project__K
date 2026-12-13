import styles from "./Equipment.module.css";
import {
  formatSecondsAsHours,
  formatUtilizationPercent,
} from "./equipmentDisplay";

export default function EquipmentLoadTable({
  rows,
  totals,
  loading,
  error,
  onRetry,
  onOpenDays,
}) {
  const data = Array.isArray(rows) ? rows : [];

  if (loading) return <p className={styles.empty} role="status">Загрузка данных…</p>;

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
    return <p className={styles.empty}>За период данных нет.</p>;
  }

  const summary = totals;

  return (
    <div className={styles.table} role="region" aria-label="Загрузка станков" tabIndex={0}>
      <table>
        <thead>
          <tr>
            <th scope="col">Станок</th>
            <th scope="col">Фонд, ч</th>
            <th scope="col">Утверждено, ч</th>
            <th scope="col">Предварительно, ч</th>
            <th scope="col">Свободно, ч</th>
            <th scope="col">Загрузка</th>
            <th scope="col" />
          </tr>
        </thead>
        <tbody>
          {data.map((row) => (
            <tr key={row.workCenterId}>
              <td>
                {row.workCenterCode} — {row.workCenterTitle}
              </td>
              <td>{formatSecondsAsHours(row.availableSeconds)}</td>
              <td>{formatSecondsAsHours(row.acceptedSeconds)}</td>
              <td>{formatSecondsAsHours(row.proposedSeconds)}</td>
              <td>{formatSecondsAsHours(row.freeSeconds)}</td>
              <td>{formatUtilizationPercent(row.utilizationPercent)}</td>
              <td>
                <button
                  type="button"
                  className="outline-btn"
                  onClick={() => onOpenDays(row.workCenterId)}
                >
                  По дням
                </button>
              </td>
            </tr>
          ))}
          {summary && (
            <tr>
              <th scope="col">Итого</th>
              <th scope="col">{formatSecondsAsHours(summary.availableSeconds)}</th>
              <th scope="col">{formatSecondsAsHours(summary.acceptedSeconds)}</th>
              <th scope="col">{formatSecondsAsHours(summary.proposedSeconds)}</th>
              <th scope="col">{formatSecondsAsHours(summary.freeSeconds)}</th>
              <th scope="col">{formatUtilizationPercent(summary.utilizationPercent)}</th>
              <th scope="col" />
            </tr>
          )}
        </tbody>
      </table>
    </div>
  );
}
