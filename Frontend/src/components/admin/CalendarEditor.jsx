import { useId, useRef, useState } from "react";
import { equipmentDate } from "../../utils/equipmentTimeline";
import styles from "../equipment/Equipment.module.css";

const weekdays = ["Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье"];
const clockFields = [["startTime", "Начало"], ["endTime", "Конец"]];
const clockPattern = /^(?:[01]\d|2[0-3]):[0-5]\d$/;

export default function CalendarEditor({ value, version, busy, fieldErrors = {}, onChange, onPreview }) {
  const id = useId();
  const previewButton = useRef(null);
  const [localErrors, setLocalErrors] = useState({});
  const errors = { ...fieldErrors, ...localErrors };
  const days = value.days ?? [];
  const today = equipmentDate(Date.now());

  function update(patch) {
    setLocalErrors({});
    onChange({ ...value, ...patch });
  }

  function replaceDay(dayOfWeek, day) {
    const next = days.filter((item) => item.dayOfWeek !== dayOfWeek);
    if (day) next.push(day);
    update({ days: next.sort((left, right) => left.dayOfWeek - right.dayOfWeek) });
  }

  function handleSubmit(event) {
    event.preventDefault();
    if (busy) return;

    const next = {};
    if (!value.effectiveFrom) next.effectiveFrom = "Укажите дату начала действия";
    else if (value.effectiveFrom < equipmentDate(Date.now())) {
      next.effectiveFrom = "Дата не может быть раньше сегодняшней (МСК)";
    }

    for (const { dayOfWeek, startTime, endTime } of days) {
      if (!clockPattern.test(startTime ?? "") || !clockPattern.test(endTime ?? "")) {
        next[`day-${dayOfWeek}`] = "Укажите начало и конец смены";
      } else if (startTime >= endTime) {
        next[`day-${dayOfWeek}`] = "Начало должно быть раньше конца";
      }
    }

    setLocalErrors(next);
    if (Object.keys(next).length) return;
    previewButton.current.focus();
    onPreview({ effectiveFrom: value.effectiveFrom, days: [...days].sort((a, b) => a.dayOfWeek - b.dayOfWeek) });
  }

  return (
    <form className={styles.panel} noValidate onSubmit={handleSubmit}>
      <h3>Календарь станка</h3>
      <p className={styles.hint}>Версия станка: {version}. Время МСК. Смена заканчивается в день начала.</p>
      <fieldset disabled={busy}>
        <label htmlFor={`${id}-date`}>Действует с *</label>
        <input id={`${id}-date`} type="date" min={today} value={value.effectiveFrom} required
          aria-invalid={Boolean(errors.effectiveFrom)}
          aria-describedby={errors.effectiveFrom ? `${id}-date-error` : undefined}
          onChange={(event) => update({ effectiveFrom: event.target.value })} />
        {errors.effectiveFrom && <p id={`${id}-date-error`} className={styles.error} role="alert">{errors.effectiveFrom}</p>}
        {days.length === 0 && (
          <p className={styles.warning} role="status">Полностью нерабочая неделя. Станок недоступен для планирования.</p>
        )}
        <div className={styles.table} role="region" aria-label="Календарь на неделю" tabIndex={0}>
          <table>
            <thead>
              <tr><th scope="col">День</th><th scope="col">Работает</th><th scope="col">Начало</th><th scope="col">Конец</th></tr>
            </thead>
            <tbody>
              {weekdays.map((weekday, index) => {
                const dayOfWeek = index + 1;
                const dayIndex = days.findIndex((entry) => entry.dayOfWeek === dayOfWeek);
                const day = days[dayIndex];
                const dayError = errors[`day-${dayOfWeek}`];
                const dayErrorId = `${id}-day-${dayOfWeek}-error`;
                return (
                  <tr key={weekday}>
                    <th scope="row">
                      {weekday}
                      {dayError && <span id={dayErrorId} className={styles.error} role="alert">{dayError}</span>}
                    </th>
                    <td>
                      <input type="checkbox" checked={Boolean(day)} aria-label={`${weekday} — рабочий день`}
                        onChange={(event) => replaceDay(dayOfWeek, event.target.checked
                          ? { dayOfWeek, startTime: "09:00", endTime: "18:00" } : null)} />
                    </td>
                    {clockFields.map(([field, label]) => {
                      const message = day && errors[`days.${dayIndex}.${field}`];
                      const errorId = `${id}-${dayOfWeek}-${field}-error`;
                      return (
                        <td key={field}>
                          <input type="time" value={day?.[field] ?? ""} disabled={!day} aria-label={`${weekday} — ${label.toLowerCase()}`}
                            aria-invalid={Boolean(message || dayError)}
                            aria-describedby={message ? errorId : (dayError ? dayErrorId : undefined)}
                            onChange={(event) => replaceDay(dayOfWeek, { ...day, [field]: event.target.value })} />
                          {message && <span id={errorId} className={styles.error} role="alert">{message}</span>}
                        </td>
                      );
                    })}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        {(errors.days || errors.form) && <p className={styles.error} role="alert">{errors.days || errors.form}</p>}
      </fieldset>
      <div className={styles.actions}>
        <button ref={previewButton} type="submit" aria-disabled={Boolean(busy)}>
          {busy ? "Проверка…" : "Проверить последствия"}
        </button>
      </div>
    </form>
  );
}
