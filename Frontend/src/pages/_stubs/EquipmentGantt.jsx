import { formatMoscowDate, formatMoscowDateTime } from "../../utils/equipmentFormat";

// Временная заглушка компонента #66 EquipmentGantt.
// Контракт: Frontend/docs/components-contract-66.md, раздел EquipmentGantt.
//
// Упрощённое представление до появления визуального Ганта: все станки и
// операции за период, разделение по дням, статусы и переход к заказу.

const timeFormatter = new Intl.DateTimeFormat("ru-RU", {
  timeZone: "Europe/Moscow",
  hour: "2-digit",
  minute: "2-digit",
});

function dayKey(value) {
  if (!value) return "";
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Europe/Moscow",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(new Date(value));
}

function timeLabel(value) {
  if (!value) return "—";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "—";
  return timeFormatter.format(date);
}

export default function EquipmentGantt({ schedule, timezone, onOpenOrder }) {
  if (!schedule) {
    return <p className="empty-state">Нет данных для диаграммы.</p>;
  }

  const workCenters = Array.isArray(schedule.workCenters) ? schedule.workCenters : [];
  const hasOperations = workCenters.some(
    (workCenter) => (workCenter.operations ?? []).length > 0
  );

  if (!hasOperations) {
    return <p className="empty-state">За период операций нет.</p>;
  }

  return (
    <div className="card">
      <div className="page-header">
        <div>
          <h3>Общая загрузка станков</h3>
          <p className="field-hint">
            Период {formatMoscowDate(schedule.from)} — {formatMoscowDate(schedule.to)},
            время в зоне {timezone || schedule.timezone}.
          </p>
        </div>
      </div>

      <div className="inline-actions">
        <span className="badge status-planned">Утверждён — сплошной</span>
        <span className="badge">Предварительный — контур</span>
      </div>

      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Станок</th>
              <th>День</th>
              <th>Заказ</th>
              <th>Операция</th>
              <th>Начало (МСК)</th>
              <th>Окончание (МСК)</th>
              <th>Статус</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {workCenters.map((workCenter) => {
              const operations = [...(workCenter.operations ?? [])].sort(
                (left, right) =>
                  new Date(left.startAt).getTime() -
                  new Date(right.startAt).getTime()
              );
              return operations.map((operation, index) => {
                const crossesMidnight =
                  dayKey(operation.startAt) !== dayKey(operation.finishAt);
                return (
                  <tr key={`${workCenter.workCenterId}-${operation.scheduledOperationId}`}>
                    <td>
                      {index === 0
                        ? `${workCenter.workCenterCode} — ${workCenter.workCenterTitle}`
                        : ""}
                    </td>
                    <td>
                      {formatMoscowDate(operation.startAt)}
                      {crossesMidnight && " (через полночь)"}
                    </td>
                    <td>{operation.orderId}</td>
                    <td>
                      {operation.operationType} · шаг {operation.sequenceNumber}
                    </td>
                    <td>{timeLabel(operation.startAt)}</td>
                    <td>{formatMoscowDateTime(operation.finishAt)}</td>
                    <td>
                      {operation.planStatus === "ACCEPTED" ? (
                        <span className="badge status-planned">Утверждён</span>
                      ) : (
                        <span className="badge">Предварительный</span>
                      )}
                    </td>
                    <td>
                      <button
                        type="button"
                        className="outline-btn"
                        onClick={() => onOpenOrder(operation.orderId)}
                      >
                        Заказ
                      </button>
                    </td>
                  </tr>
                );
              });
            })}
          </tbody>
        </table>
      </div>
    </div>
  );
}
