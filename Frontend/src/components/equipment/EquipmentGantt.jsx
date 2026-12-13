import { useMemo, useState } from "react";
import { operationTypeLabel } from "../../utils/productData";
import {
  buildEquipmentTimeline, positionInEquipmentDay, resolveEquipmentZone,
} from "../../utils/equipmentTimeline";
import styles from "./Equipment.module.css";

const orderColors = ["#4338a8", "#0c6354", "#245685", "#864326", "#7d3573", "#5a550e", "#8d3746"];

function orderColor(orderId) {
  let index = 0;
  for (const character of String(orderId)) index = (index * 31 + character.charCodeAt(0)) % orderColors.length;
  return orderColors[index];
}

function EquipmentDay({ day, time, dateTime, onOpenOrder }) {
  const [focused, setFocused] = useState(null);
  const [hovered, setHovered] = useState(null);
  const detail = hovered ?? focused;
  const dateLabel = day.date.split("-").reverse().join(".");
  return (
    <section className={styles.day} aria-label={dateLabel}>
      <h4>{dateLabel}</h4>
      <div className={styles.ganttScroll} role="region" aria-label={`Шкала загрузки на ${dateLabel}`} tabIndex={0}>
        <div className={styles.timeline}>
          <div className={styles.timelineRow}>
            <strong>Станок</strong>
            <div className={styles.axis} aria-hidden="true">
              {day.ticks.map((tick, index) => (
                <span key={tick} style={{ left: positionInEquipmentDay(tick, tick, day).left }}>
                  {index === day.ticks.length - 1 ? "24:00" : time.format(tick)}
                </span>
              ))}
            </div>
          </div>
          {day.rows.map(({ center, working, operations, lanes }) => (
            <div className={styles.timelineRow} key={center.workCenterId}>
              <div className={styles.machine}>
                <strong>{center.workCenterCode}</strong>
                <span>{center.workCenterTitle}</span>
              </div>
              <div className={styles.track} style={{ "--lanes": lanes }}>
                {working.map(({ start, end }, index) => (
                  <span key={index} aria-hidden="true" className={styles.working} style={positionInEquipmentDay(start, end, day)} />
                ))}
                {day.ticks.slice(1, -1).map((tick) => (
                  <span key={tick} aria-hidden="true" className={styles.guide} style={{ left: positionInEquipmentDay(tick, tick, day).left }} />
                ))}
                {operations.map(({ operation, index, start, end, lane }) => {
                  const type = operationTypeLabel(operation.operationType);
                  const proposed = operation.planStatus === "PROPOSED";
                  const status = proposed ? "Предварительный" : "Утверждён";
                  const label = `Заказ №${operation.orderId} · ${center.workCenterCode} ${center.workCenterTitle} · ${type} · ${dateTime.format(start)} — ${dateTime.format(end)} · ${status}`;
                  return (
                    <button type="button" className={`${styles.bar} ${proposed ? styles.proposed : styles.accepted}`}
                      key={`${operation.scheduledOperationId}:${day.date}:${index}`}
                      style={{ ...positionInEquipmentDay(start, end, day), "--lane": lane, "--order-color": orderColor(operation.orderId) }}
                      data-operation-id={operation.scheduledOperationId}
                      aria-label={label} title={label}
                      onFocus={() => setFocused(label)} onBlur={() => setFocused(null)}
                      onPointerEnter={() => setHovered(label)} onPointerLeave={() => setHovered(null)}
                      onClick={() => onOpenOrder(operation.orderId)}>
                      №{operation.orderId} · {type}
                    </button>
                  );
                })}
              </div>
            </div>
          ))}
        </div>
      </div>
      {detail && <p className={styles.operationDetail}>{detail}</p>}
    </section>
  );
}

export default function EquipmentGantt({ schedule, timezone, onOpenOrder }) {
  const timeZone = resolveEquipmentZone(timezone || schedule?.timezone);
  const days = useMemo(() => buildEquipmentTimeline(schedule, timeZone), [schedule, timeZone]);
  const { time, dateTime } = useMemo(() => {
    const clock = { timeZone, hour: "2-digit", minute: "2-digit", hourCycle: "h23" };
    return {
      time: new Intl.DateTimeFormat("ru-RU", clock),
      dateTime: new Intl.DateTimeFormat("ru-RU", { ...clock, day: "2-digit", month: "2-digit", year: "numeric" }),
    };
  }, [timeZone]);

  if (!days.length) return <p className={styles.empty}>Нет данных для диаграммы.</p>;

  return (
    <section className={styles.panel} aria-label="График загрузки станков">
      <h3>График загрузки станков</h3>
      <p className={styles.hint}>Время: {timeZone === "Europe/Moscow" ? "МСК" : timeZone}</p>
      <ul className={styles.legend}>
        <li><span className={styles.accepted} />Утверждённый план</li>
        <li><span className={styles.proposed} />Предварительный резерв</li>
        <li><span className={styles.offHours} />Нерабочее время</li>
      </ul>
      {days.map((day) => <EquipmentDay key={day.date} day={day} time={time} dateTime={dateTime} onOpenOrder={onOpenOrder} />)}
    </section>
  );
}
