import { buildTimeline, formatPlanDateTime, formatPlanTime } from "../../utils/planTimeline";

const colors = ["#4338ca", "#047857", "#b45309", "#0369a1", "#be185d", "#7e22ce", "#b91c1c", "#0f766e"];
const productKey = (operation) => String(operation.productId ?? operation.productTitle ?? "Изделие");

export default function PlanGantt({ plan }) {
  const days = buildTimeline(plan?.operations);
  if (!days.length) return <p>Нет интервалов для диаграммы.</p>;
  const products = new Map();
  for (const day of days) {
    for (const parts of day.machines.values()) {
      for (const { operation } of parts) {
        products.set(productKey(operation), operation.productTitle || "Изделие");
      }
    }
  }
  const palette = new Map([...products.keys()].sort().map((key, index) => [key, colors[index % colors.length]]));

  return (
    <section className="plan-gantt">
      <h3>График операций (МСК)</h3>
      <ul className="gantt-legend" aria-label="Цвета изделий">
        {[...products].map(([key, title]) => (
          <li key={key} style={{ "--gantt-color": palette.get(key) }}>
            <span className="gantt-swatch" aria-hidden="true" />{title}
          </li>
        ))}
      </ul>
      {days.map((day) => {
        const position = (time) => (time - day.start) / (day.end - day.start) * 100;
        return (
          <section className="gantt-day" key={day.date}>
            <h4><time dateTime={day.date}>{day.date.split("-").reverse().join(".")}</time></h4>
            <div className="table-wrap" tabIndex={0} aria-label={`Шкала на ${day.date}, МСК`}>
              <div className="gantt-scroll">
                <div className="gantt-row">
                  <span>Станок</span>
                  <div className="gantt-axis">
                    {day.ticks.map((tick) => (
                      <span key={tick} className="gantt-tick" style={{ left: `${position(tick)}%` }}>
                        {tick === day.dayEnd ? "24:00" : formatPlanTime(tick)}
                      </span>
                    ))}
                  </div>
                </div>
                {[...day.machines].map(([machine, parts]) => (
                  <div className="gantt-row" key={machine}>
                    <span className="gantt-machine" title={machine}>{machine}</span>
                    <div className="gantt-track">
                      {day.ticks.slice(1, -1).map((tick) => (
                        <span key={tick} className="gantt-gridline" style={{ left: `${position(tick)}%` }} />
                      ))}
                      {parts.map(({ key, operation, start, end }) => {
                        const interval = `${formatPlanDateTime(operation.startAt)} — ${formatPlanDateTime(operation.finishAt)} (МСК)`;
                        const details = `${operation.productTitle} · ${operation.name} · ${machine} · ${interval}`;
                        return (
                          <span key={key} className="gantt-bar" role="img" tabIndex={0}
                            title={details} aria-label={details}
                            data-scheduled-operation-id={operation.scheduledOperationId}
                            style={{ "--gantt-color": palette.get(productKey(operation)), left: `${position(start)}%`, width: `${position(end) - position(start)}%` }}>
                            <span className="gantt-bar-label" aria-hidden="true">{operation.productTitle} · {operation.name}</span>
                          </span>
                        );
                      })}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          </section>
        );
      })}
    </section>
  );
}
