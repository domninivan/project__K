import {
  formatSecondsAsHours,
  formatUtilizationPercent,
} from "../../utils/equipmentFormat";

// Временная заглушка компонента #66 EquipmentDaysTable.
// Контракт: Frontend/docs/components-contract-66.md, раздел EquipmentDaysTable.

export default function EquipmentDaysTable({ days, loading, error, onRetry }) {
  const data = Array.isArray(days) ? days : [];

  if (loading) return <p className="empty-state">Загрузка детализации…</p>;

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

  if (data.length === 0) {
    return <p className="empty-state">Детализация по дням пуста.</p>;
  }

  return (
    <div className="card table-wrap">
      <table>
        <thead>
          <tr>
            <th>Дата</th>
            <th>Фонд, ч</th>
            <th>Утверждено, ч</th>
            <th>Предварительно, ч</th>
            <th>Свободно, ч</th>
            <th>Загрузка</th>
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
