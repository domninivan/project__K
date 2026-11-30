import { buildTimeline, formatPlanDateTime, formatPlanTime } from "../../utils/planTimeline";

export default function PlanGantt({ plan }) {
  const days = buildTimeline(plan?.operations);
  if (!days.length) return <p>Нет интервалов для диаграммы.</p>;

  return (
    <section className="plan-gantt">
      <h3>График операций (МСК)</h3>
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
                            style={{ left: `${position(start)}%`, width: `${position(end) - position(start)}%` }}>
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
