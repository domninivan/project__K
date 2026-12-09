import { useRef, useState } from "react";
import { OPERATION_TYPES, operationTypeLabel } from "../../utils/productData";

// Временная заглушка компонента #65 ProductRouteEditor.
// Контракт: Frontend/docs/components-contract.md, раздел ProductRouteEditor.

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
  const [localErrors, setLocalErrors] = useState({});
  const keyCounter = useRef(0);
  const visibleErrors = { ...fieldErrors, ...localErrors };
  const rows = Array.isArray(operations) ? operations : [];

  function updateRow(index, field, nextValue) {
    onChange(
      rows.map((operation, rowIndex) =>
        rowIndex === index ? { ...operation, [field]: nextValue } : operation
      )
    );
    setLocalErrors((previous) => {
      const key = `operations.${index}.${field}`;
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
        clientKey: `new-${keyCounter.current}-${Date.now()}`,
        id: null,
        sequenceNumber: rows.length + 1,
        operationType: "CUTTING",
        timePerUnitSeconds: "",
      },
    ]);
  }

  function removeRow(index) {
    onChange(withSequenceNumbers(rows.filter((_, rowIndex) => rowIndex !== index)));
    setLocalErrors({});
  }

  function moveRow(index, offset) {
    const target = index + offset;
    if (target < 0 || target >= rows.length) return;
    const next = [...rows];
    [next[index], next[target]] = [next[target], next[index]];
    onChange(withSequenceNumbers(next));
    setLocalErrors({});
  }

  function handleSubmit(event) {
    event.preventDefault();
    if (busy) return;

    const errors = {};
    if (rows.length === 0) {
      errors.operations = "Добавьте хотя бы одну операцию";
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

  function rowError(index, field) {
    const message = visibleErrors[`operations.${index}.${field}`];
    if (!message) return null;
    return (
      <span className="error" role="alert">
        {message}
      </span>
    );
  }

  return (
    <form className="card form-card" onSubmit={handleSubmit} noValidate>
      <fieldset disabled={busy}>
        <h3>Маршрут и нормативы</h3>
        <p className="field-hint">
          Норматив указывается в секундах на одну штуку. Порядок строк задаёт
          последовательность операций.
        </p>

        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>№</th>
                <th>Тип операции</th>
                <th>Секунд на штуку</th>
                <th className="center">Порядок</th>
                <th className="center">Действия</th>
              </tr>
            </thead>
            <tbody>
              {rows.length === 0 && (
                <tr>
                  <td colSpan="5" className="empty-state">
                    Добавьте операции маршрута
                  </td>
                </tr>
              )}
              {rows.map((operation, index) => (
                <tr key={operation.clientKey}>
                  <td>{index + 1}</td>
                  <td>
                    <select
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
                      aria-label={`Секунд на штуку, операция № ${index + 1}`}
                      aria-invalid={Boolean(
                        visibleErrors[`operations.${index}.timePerUnitSeconds`]
                      )}
                      onChange={(event) =>
                        updateRow(index, "timePerUnitSeconds", event.target.value)
                      }
                    />
                    {rowError(index, "timePerUnitSeconds")}
                  </td>
                  <td className="center">
                    <div className="inline-actions compact">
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
                  <td className="center">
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
          <p className="error" role="alert">
            {visibleErrors.operations}
          </p>
        )}
        {visibleErrors.form && (
          <p className="error" role="alert">
            {visibleErrors.form}
          </p>
        )}

        <div className="form-buttons route-buttons">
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
