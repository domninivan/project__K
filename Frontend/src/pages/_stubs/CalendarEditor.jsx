import { useState } from "react";

// Временная заглушка компонента #66 CalendarEditor.
// Контракт: Frontend/docs/components-contract-66.md, раздел CalendarEditor.
//
// Отсутствие дня в days — выходной; days=[] — полностью нерабочая неделя.
// Компонент только валидирует форму и запрашивает preview; применение
// выполняет ScheduleImpactDialog после отдельного подтверждения.

const WEEKDAYS = [
  { value: 1, label: "Понедельник" },
  { value: 2, label: "Вторник" },
  { value: 3, label: "Среда" },
  { value: 4, label: "Четверг" },
  { value: 5, label: "Пятница" },
  { value: 6, label: "Суббота" },
  { value: 7, label: "Воскресенье" },
];

const DEFAULT_START = "09:00";
const DEFAULT_END = "18:00";

function todayInMoscow() {
  // en-CA даёт YYYY-MM-DD; зона задана явно, локальная полночь не участвует.
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Europe/Moscow",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(new Date());
}

function sortDays(days) {
  return [...days].sort((left, right) => left.dayOfWeek - right.dayOfWeek);
}

export default function CalendarEditor({
  value,
  version,
  busy,
  fieldErrors = {},
  onChange,
  onPreview,
}) {
  const [localErrors, setLocalErrors] = useState({});
  const visibleErrors = { ...fieldErrors, ...localErrors };
  const days = Array.isArray(value.days) ? value.days : [];

  function dayByNumber(dayOfWeek) {
    return days.find((day) => day.dayOfWeek === dayOfWeek);
  }

  function update(nextValue) {
    onChange(nextValue);
    setLocalErrors((previous) => {
      if (Object.keys(previous).length === 0) return previous;
      return {};
    });
  }

  function toggleDay(dayOfWeek, working) {
    const nextDays = working
      ? sortDays([
          ...days.filter((day) => day.dayOfWeek !== dayOfWeek),
          { dayOfWeek, startTime: DEFAULT_START, endTime: DEFAULT_END },
        ])
      : days.filter((day) => day.dayOfWeek !== dayOfWeek);
    update({ ...value, days: nextDays });
  }

  function updateDay(dayOfWeek, field, nextValue) {
    const nextDays = sortDays(
      days.map((day) =>
        day.dayOfWeek === dayOfWeek ? { ...day, [field]: nextValue } : day
      )
    );
    update({ ...value, days: nextDays });
  }

  function handleSubmit(event) {
    event.preventDefault();
    if (busy) return;

    const errors = {};
    if (!value.effectiveFrom) {
      errors.effectiveFrom = "Укажите дату начала действия";
    } else if (value.effectiveFrom < todayInMoscow()) {
      errors.effectiveFrom = "Дата не может быть раньше сегодняшней (МСК)";
    }

    for (const day of days) {
      if (!day.startTime || !day.endTime) {
        errors[`days.${day.dayOfWeek}`] = "Укажите начало и конец смены";
      } else if (day.startTime >= day.endTime) {
        errors[`days.${day.dayOfWeek}`] = "Начало должно быть раньше конца";
      }
    }

    setLocalErrors(errors);
    if (Object.keys(errors).length > 0) return;

    onPreview({
      effectiveFrom: value.effectiveFrom,
      days: sortDays(days),
    });
  }

  function renderError(field) {
    if (!visibleErrors[field]) return null;
    return (
      <span className="error" role="alert">
        {visibleErrors[field]}
      </span>
    );
  }

  return (
    <form className="card form-card" onSubmit={handleSubmit} noValidate>
      <fieldset disabled={busy}>
        <div className="page-header">
          <div>
            <h3>Календарь станка</h3>
            <p className="field-hint">
              Версия станка: {version}. Время указывается по МСК, ночные смены
              не поддерживаются.
            </p>
          </div>
        </div>

        <label>
          Действует с *
          <input
            type="date"
            min={todayInMoscow()}
            value={value.effectiveFrom}
            aria-invalid={Boolean(visibleErrors.effectiveFrom)}
            onChange={(event) =>
              update({ ...value, effectiveFrom: event.target.value })
            }
          />
          {renderError("effectiveFrom")}
        </label>

        {days.length === 0 && (
          <p className="error" role="alert">
            Полностью нерабочая неделя: станок не будет доступен для
            планирования.
          </p>
        )}

        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>День</th>
                <th>Работает</th>
                <th>Начало</th>
                <th>Конец</th>
              </tr>
            </thead>
            <tbody>
              {WEEKDAYS.map((weekday) => {
                const day = dayByNumber(weekday.value);
                return (
                  <tr key={weekday.value}>
                    <td>{weekday.label}</td>
                    <td>
                      <input
                        type="checkbox"
                        checked={Boolean(day)}
                        onChange={(event) =>
                          toggleDay(weekday.value, event.target.checked)
                        }
                      />
                    </td>
                    <td>
                      <input
                        type="time"
                        value={day?.startTime ?? ""}
                        disabled={!day}
                        onChange={(event) =>
                          updateDay(weekday.value, "startTime", event.target.value)
                        }
                      />
                    </td>
                    <td>
                      <input
                        type="time"
                        value={day?.endTime ?? ""}
                        disabled={!day}
                        onChange={(event) =>
                          updateDay(weekday.value, "endTime", event.target.value)
                        }
                      />
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>

        {days.map((day) => (
          <div key={day.dayOfWeek}>{renderError(`days.${day.dayOfWeek}`)}</div>
        ))}

        {visibleErrors.form && (
          <p className="error" role="alert">
            {visibleErrors.form}
          </p>
        )}

        <div className="form-buttons">
          <button type="submit" disabled={busy}>
            {busy ? "Проверка…" : "Проверить последствия"}
          </button>
        </div>
      </fieldset>
    </form>
  );
}
