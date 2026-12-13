import styles from "./Admin.module.css";
import { useId, useRef, useState } from "react";
import { OPERATION_TYPES, operationTypeLabel } from "../../utils/productData";

function withSequenceNumbers(operations) {
  return operations.map((operation, index) => ({
    ...operation,
    sequenceNumber: index + 1,
  }));
}

export default function ProductRouteEditor({
  operations,
  fieldErrors = {},
  busy,
  onChange,
  onSave,
}) {
  const errorPrefix = useId();
  const [localErrors, setLocalErrors] = useState({});
  const keyCounter = useRef(0);
  const [hiddenServerErrors, setHiddenServerErrors] = useState(null);
  const visibleErrors = { ...fieldErrors, ...localErrors };
  if (hiddenServerErrors?.source === fieldErrors) {
    for (const key of hiddenServerErrors.keys) {
      if (!localErrors[key]) delete visibleErrors[key];
    }
  }
  const rows = Array.isArray(operations) ? operations : [];

  function hideServerErrors(keys) {
    setHiddenServerErrors((previous) => ({
      source: fieldErrors,
      keys: [...new Set([...(previous?.source === fieldErrors ? previous.keys : []), ...keys])],
    }));
  }

  function updateRow(index, field, nextValue) {
    const key = `operations.${index}.${field}`;
    if (fieldErrors[key]) hideServerErrors([key]);
    onChange(
      rows.map((operation, rowIndex) =>
        rowIndex === index ? { ...operation, [field]: nextValue } : operation
      )
    );
    setLocalErrors((previous) => {
      if (!previous[key]) return previous;
      const next = { ...previous };
      delete next[key];
      return next;
    });
  }

  function addRow() {
    if (rows.length >= 100) {
      setLocalErrors({ operations: "В маршруте не может быть больше 100 операций" });
      return;
    }
    keyCounter.current += 1;
    setLocalErrors({});
    onChange([
      ...rows,
      {
        clientKey: `route-new-${errorPrefix}-${keyCounter.current}`,
        id: null,
        sequenceNumber: rows.length + 1,
        operationType: "CUTTING",
        timePerUnitSeconds: "",
      },
    ]);
  }

  function hideIndexedErrors() {
    const keys = Object.keys(fieldErrors).filter((key) => key.startsWith("operations."));
    if (keys.length) hideServerErrors(keys);
  }

  function removeRow(index) {
    hideIndexedErrors();
    onChange(withSequenceNumbers(rows.filter((_, rowIndex) => rowIndex !== index)));
    setLocalErrors({});
  }

  function moveRow(index, offset) {
    const target = index + offset;
    if (target < 0 || target >= rows.length) return;
    const next = [...rows];
    [next[index], next[target]] = [next[target], next[index]];
    hideIndexedErrors();
    onChange(withSequenceNumbers(next));
    setLocalErrors({});
  }

  function handleSubmit(event) {
    event.preventDefault();
    if (busy) return;

    const errors = {};
    if (rows.length === 0) {
      errors.operations = "Добавьте хотя бы одну операцию";
    } else if (rows.length > 100) {
      errors.operations = "В маршруте не может быть больше 100 операций";
    }

    rows.forEach((operation, index) => {
      if (!OPERATION_TYPES.includes(operation.operationType)) {
        errors[`operations.${index}.operationType`] = "Выберите тип операции";
      }
      const seconds = String(operation.timePerUnitSeconds ?? "").trim();
      const secondsNumber = Number(seconds);
      if (
        !/^\d+$/.test(seconds) ||
        !Number.isSafeInteger(secondsNumber) ||
        secondsNumber <= 0 ||
        secondsNumber > 2_147_483_647
      ) {
        errors[`operations.${index}.timePerUnitSeconds`] =
          "Введите целое число секунд больше 0";
      }
    });

    setLocalErrors(errors);
    if (Object.keys(errors).length > 0) return;

    onSave(
      rows.map((operation, index) => ({
        id: operation.id ?? null,
        sequenceNumber: index + 1,
        operationType: operation.operationType,
        timePerUnitSeconds: Number(operation.timePerUnitSeconds),
      }))
    );
  }

  function rowErrorId(index, field) {
    return visibleErrors[`operations.${index}.${field}`] ? `${errorPrefix}-${index}-${field}` : undefined;
  }

  function rowError(index, field) {
    const message = visibleErrors[`operations.${index}.${field}`];
    if (!message) return null;
    return (
      <span id={rowErrorId(index, field)} className={styles.error} role="alert">
        {message}
      </span>
    );
  }

  return (
    <form className={styles.editor} onSubmit={handleSubmit} noValidate>
      <fieldset disabled={busy}>
        <h3>Маршрут и нормативы</h3>
        <p className={styles.hint}>
          Норматив указывается в секундах на одну штуку. Порядок строк задаёт
          последовательность операций.
        </p>

        <div className={`${styles.table} ${styles.routeTable}`} role="region" aria-label="Операции маршрута" tabIndex={0}>
          <table>
            <thead>
              <tr>
                <th scope="col">№</th>
                <th scope="col">Тип операции</th>
                <th scope="col">Секунд на одну штуку</th>
                <th scope="col" className={styles.center}>Порядок</th>
                <th scope="col" className={styles.center}>Действия</th>
              </tr>
            </thead>
            <tbody>
              {rows.length === 0 && (
                <tr>
                  <td colSpan="5" className={styles.empty}>
                    Добавьте операции маршрута
                  </td>
                </tr>
              )}
              {rows.map((operation, index) => (
                <tr key={operation.clientKey}>
                  <td>{index + 1}{rowError(index, "sequenceNumber")}</td>
                  <td>
                    <select
                      aria-describedby={rowErrorId(index, "operationType")}
                      aria-label={`Тип операции № ${index + 1}`}
                      value={operation.operationType}
                      aria-invalid={Boolean(
                        visibleErrors[`operations.${index}.operationType`]
                      )}
                      onChange={(event) =>
                        updateRow(index, "operationType", event.target.value)
                      }
                    >
                      {OPERATION_TYPES.map((type) => (
                        <option key={type} value={type}>
                          {operationTypeLabel(type)}
                        </option>
                      ))}
                    </select>
                    {rowError(index, "operationType")}
                  </td>
                  <td>
                    <input
                      type="text"
                      inputMode="numeric"
                      value={operation.timePerUnitSeconds}
                      aria-describedby={rowErrorId(index, "timePerUnitSeconds")}
                      aria-label={`Секунд на одну штуку, операция № ${index + 1}`}
                      aria-invalid={Boolean(
                        visibleErrors[`operations.${index}.timePerUnitSeconds`]
                      )}
                      onChange={(event) =>
                        updateRow(index, "timePerUnitSeconds", event.target.value)
                      }
                    />
                    {rowError(index, "timePerUnitSeconds")}
                  </td>
                  <td className={styles.center}>
                    <div className={styles.inline}>
                      <button
                        type="button"
                        className="outline-btn"
                        aria-label={`Поднять операцию № ${index + 1}`}
                        disabled={index === 0}
                        onClick={() => moveRow(index, -1)}
                      >
                        ↑
                      </button>
                      <button
                        type="button"
                        className="outline-btn"
                        aria-label={`Опустить операцию № ${index + 1}`}
                        disabled={index === rows.length - 1}
                        onClick={() => moveRow(index, 1)}
                      >
                        ↓
                      </button>
                    </div>
                  </td>
                  <td className={styles.center}>
                    <button
                      type="button"
                      className="delete-btn"
                      onClick={() => removeRow(index)}
                    >
                      Удалить
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        {visibleErrors.operations && (
          <p className={styles.error} role="alert">
            {visibleErrors.operations}
          </p>
        )}
        {visibleErrors.form && (
          <p className={styles.error} role="alert">
            {visibleErrors.form}
          </p>
        )}

        <p className={styles.notice}>Новые нормативы не меняют снимки маршрута уже рассчитанных заказов.</p>
        <div className={styles.actions}>
          <button type="button" className="outline-btn" onClick={addRow}>
            + Добавить операцию
          </button>
          <button type="submit" disabled={busy}>
            {busy ? "Сохранение…" : "Сохранить маршрут"}
          </button>
        </div>
      </fieldset>
    </form>
  );
}
