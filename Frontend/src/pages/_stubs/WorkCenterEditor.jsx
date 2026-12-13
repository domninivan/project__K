import { useState } from "react";

// Временная заглушка компонента #66 WorkCenterEditor.
// Контракт: Frontend/docs/components-contract-66.md, раздел WorkCenterEditor.

export const OPERATION_TYPES = [
  { value: "CUTTING", label: "Резка" },
  { value: "TURNING", label: "Точение" },
  { value: "MILLING", label: "Фрезеровка" },
  { value: "GRINDING", label: "Шлифовка" },
  { value: "DRILLING", label: "Сверление" },
  { value: "INSPECTION", label: "Контроль" },
];

export default function WorkCenterEditor({
  value,
  fieldErrors = {},
  busy,
  onChange,
  onSubmit,
  onCancel,
}) {
  const [localErrors, setLocalErrors] = useState({});
  const visibleErrors = { ...fieldErrors, ...localErrors };

  function update(field, nextValue) {
    onChange({ ...value, [field]: nextValue });
    setLocalErrors((previous) => {
      if (!previous[field]) return previous;
      const next = { ...previous };
      delete next[field];
      return next;
    });
  }

  function toggleOperation(type) {
    const current = value.operationTypes ?? [];
    const next = current.includes(type)
      ? current.filter((item) => item !== type)
      : [...current, type];
    update("operationTypes", next);
  }

  function handleSubmit(event) {
    event.preventDefault();
    if (busy) return;

    const errors = {};
    if (!value.code?.trim()) errors.code = "Укажите код станка";
    if (!value.title?.trim()) errors.title = "Укажите название";
    if ((value.operationTypes ?? []).length === 0) {
      errors.operationTypes = "Выберите хотя бы один тип операции";
    }
    setLocalErrors(errors);
    if (Object.keys(errors).length > 0) return;

    onSubmit({
      code: value.code.trim(),
      title: value.title.trim(),
      operationTypes: [...value.operationTypes],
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
        <div className="form-grid">
          <label>
            Код *
            <input
              type="text"
              maxLength="50"
              value={value.code}
              aria-invalid={Boolean(visibleErrors.code)}
              onChange={(event) => update("code", event.target.value)}
            />
            {renderError("code")}
          </label>

          <label>
            Название *
            <input
              type="text"
              maxLength="200"
              value={value.title}
              aria-invalid={Boolean(visibleErrors.title)}
              onChange={(event) => update("title", event.target.value)}
            />
            {renderError("title")}
          </label>
        </div>

        <fieldset className="form-fields">
          <legend>Типы операций *</legend>
          {OPERATION_TYPES.map((operation) => (
            <label key={operation.value} className="inline-actions">
              <input
                type="checkbox"
                checked={(value.operationTypes ?? []).includes(operation.value)}
                onChange={() => toggleOperation(operation.value)}
              />
              {operation.label}
            </label>
          ))}
          {renderError("operationTypes")}
        </fieldset>

        <p className="field-hint">
          Отключение станка выполняется отдельной архивацией с предупреждением о
          планах; обычный checkbox активности не используется.
        </p>

        {visibleErrors.form && (
          <p className="error" role="alert">
            {visibleErrors.form}
          </p>
        )}

        <div className="form-buttons">
          <button type="button" className="secondary" disabled={busy} onClick={onCancel}>
            Отмена
          </button>
          <button type="submit" disabled={busy}>
            {busy ? "Сохранение…" : "Сохранить"}
          </button>
        </div>
      </fieldset>
    </form>
  );
}
