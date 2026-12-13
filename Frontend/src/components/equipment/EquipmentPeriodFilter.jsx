import { useId } from "react";
import styles from "./Equipment.module.css";
import { operationOptions } from "./equipmentDisplay";
export default function EquipmentPeriodFilter({
  value,
  workCenters,
  busy,
  onChange,
  onApply,
}) {
  const rangeErrorId = useId();
  const centers = Array.isArray(workCenters) ? workCenters : [];

  function update(field, nextValue) {
    onChange({ ...value, [field]: nextValue });
  }

  const start = Date.parse(`${value.from}T00:00:00Z`);
  const end = Date.parse(`${value.to}T00:00:00Z`);
  const span = (end - start) / 86_400_000 + 1;
  const rangeError = span < 1 ? "Дата окончания не может быть раньше даты начала."
    : span > 366 ? "Выберите период не длиннее 366 дней." : null;

  return (
    <form
      className={styles.panel}
      onSubmit={(event) => {
        event.preventDefault();
        if (busy || rangeError || !value.from || !value.to) return;
        onApply();
      }}
    >
      <fieldset disabled={busy}>
        <div className={styles.grid}>
          <label>
            С *
            <input
              type="date" required
              value={value.from}
              aria-invalid={Boolean(rangeError)}
              aria-describedby={rangeError ? rangeErrorId : undefined}
              onChange={(event) => update("from", event.target.value)}
            />
          </label>

          <label>
            По (включительно) *
            <input
              type="date" required
              value={value.to}
              aria-invalid={Boolean(rangeError)}
              aria-describedby={rangeError ? rangeErrorId : undefined}
              onChange={(event) => update("to", event.target.value)}
            />
          </label>

          <label>
            Станок
            <select
              value={value.workCenterId}
              onChange={(event) => update("workCenterId", event.target.value)}
            >
              <option value="">Все станки</option>
              {centers.map((workCenter) => (
                <option key={workCenter.id} value={String(workCenter.id)}>
                  {workCenter.code} — {workCenter.title}
                </option>
              ))}
            </select>
          </label>

          <label>
            Тип операции
            <select
              value={value.operationType}
              onChange={(event) => update("operationType", event.target.value)}
            >
              <option value="">Все типы</option>
              {operationOptions.map((operation) => (
                <option key={operation.value} value={operation.value}>
                  {operation.label}
                </option>
              ))}
            </select>
          </label>
        </div>

        <p className={styles.hint}>Даты включительно, время МСК.</p>

        {rangeError && (
          <p id={rangeErrorId} className={styles.error} role="alert">{rangeError}</p>
        )}

        <div className={styles.actions}>
          <button type="submit" disabled={busy || Boolean(rangeError)}>
            {busy ? "Загрузка…" : "Применить"}
          </button>
        </div>
      </fieldset>
    </form>
  );
}
