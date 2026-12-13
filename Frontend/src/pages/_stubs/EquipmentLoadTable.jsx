import {
  formatSecondsAsHours,
  formatUtilizationPercent,
} from "../../utils/equipmentFormat";

// Временная заглушка компонента #66 EquipmentLoadTable.
// Контракт: Frontend/docs/components-contract-66.md, раздел EquipmentLoadTable.

function numeric(value) {
  return typeof value === "number" ? value : Number(value) || 0;
}

function totalsRow(totals) {
  if (!totals) return null;
  return {
    workCenterId: "totals",
    workCenterCode: "Итого",
    workCenterTitle: "",
    availableSeconds: numeric(totals.availableSeconds),
    acceptedSeconds: numeric(totals.acceptedSeconds),
    proposedSeconds: numeric(totals.proposedSeconds),
    freeSeconds: numeric(totals.freeSeconds),
    utilizationPercent: totals.utilizationPercent,
  };
}

export default function EquipmentLoadTable({
  rows,
  totals,
  loading,
  error,
  onRetry,
  onOpenDays,
}) {
  const data = Array.isArray(rows) ? rows : [];

  if (loading) return <p className="empty-state">Загрузка данных…</p>;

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
    return <p className="empty-state">За период данных нет.</p>;
  }

  const summary = totalsRow(totals);

  return (
    <div className="card table-wrap">
      <table>
        <thead>
          <tr>
            <th>Станок</th>
            <th>Фонд, ч</th>
            <th>Утверждено, ч</th>
            <th>Предварительно, ч</th>
            <th>Свободно, ч</th>
            <th>Загрузка</th>
            <th />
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
              <th>{summary.workCenterCode}</th>
              <th>{formatSecondsAsHours(summary.availableSeconds)}</th>
              <th>{formatSecondsAsHours(summary.acceptedSeconds)}</th>
              <th>{formatSecondsAsHours(summary.proposedSeconds)}</th>
              <th>{formatSecondsAsHours(summary.freeSeconds)}</th>
              <th>{formatUtilizationPercent(summary.utilizationPercent)}</th>
              <th />
            </tr>
          )}
        </tbody>
      </table>
    </div>
  );
}
