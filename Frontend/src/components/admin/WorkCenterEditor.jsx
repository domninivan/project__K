import styles from "../equipment/Equipment.module.css";
import { operationOptions } from "../equipment/equipmentDisplay";
import { useId, useState } from "react";

export default function WorkCenterEditor({
  value,
  fieldErrors = {},
  busy,
  onChange,
  onSubmit,
  onCancel,
}) {
  const id = useId();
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
    if (!operationOptions.some(({ value: type }) => value.operationTypes?.includes(type))) {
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
      <span id={`${id}-${field}-error`} className={styles.error} role="alert">
        {visibleErrors[field]}
      </span>
    );
  }

  return (
    <form className={styles.panel} onSubmit={handleSubmit} noValidate>
      <fieldset disabled={busy}>
        <div className={styles.grid}>
          <label>
            <span id={`${id}-code-label`}>Код *</span>
            <input
              type="text"
              maxLength="50"
              value={value.code}
              aria-invalid={Boolean(visibleErrors.code)}
              aria-labelledby={`${id}-code-label`}
              aria-describedby={visibleErrors.code ? `${id}-code-error` : undefined}
              onChange={(event) => update("code", event.target.value)}
            />
            {renderError("code")}
          </label>

          <label>
            <span id={`${id}-title-label`}>Название *</span>
            <input
              type="text"
              maxLength="200"
              value={value.title}
              aria-invalid={Boolean(visibleErrors.title)}
              aria-labelledby={`${id}-title-label`}
              aria-describedby={visibleErrors.title ? `${id}-title-error` : undefined}
              onChange={(event) => update("title", event.target.value)}
            />
            {renderError("title")}
          </label>
        </div>

        <fieldset className={styles.choices} aria-describedby={visibleErrors.operationTypes ? `${id}-operationTypes-error` : undefined}>
          <legend>Типы операций *</legend>
          {operationOptions.map((operation) => (
            <label key={operation.value} className={styles.inline}>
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

        <p className={styles.hint}>
          Архивация станка может затронуть действующие планы. Перед архивированием проверьте предупреждение.
        </p>

        {visibleErrors.form && (
          <p className={styles.error} role="alert">
            {visibleErrors.form}
          </p>
        )}

        <div className={styles.actions}>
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
