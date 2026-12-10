import { useEffect, useId, useRef } from "react";

// Временная заглушка компонента #65 ConfirmActionDialog.
// Контракт: Frontend/docs/components-contract.md, раздел ConfirmActionDialog.

export default function ConfirmActionDialog({
  open,
  title,
  description,
  busy,
  onConfirm,
  onCancel,
}) {
  const titleId = useId();
  const descriptionId = useId();
  const confirmRef = useRef(null);

  useEffect(() => {
    if (!open) return;
    const previouslyFocused = document.activeElement;
    confirmRef.current?.focus();
    return () => {
      if (previouslyFocused instanceof HTMLElement) previouslyFocused.focus();
    };
  }, [open]);

  useEffect(() => {
    if (!open) return;
    function onKeyDown(event) {
      if (event.key === "Escape" && !busy) {
        event.preventDefault();
        onCancel();
      }
    }
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [open, busy, onCancel]);

  if (!open) return null;

  return (
    <div
      className="dialog-backdrop"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && !busy) onCancel();
      }}
    >
      <div
        className="dialog card"
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={descriptionId}
      >
        <h3 id={titleId}>{title}</h3>
        <p id={descriptionId} className="dialog-description">
          {description}
        </p>
        <div className="form-buttons">
          <button
            type="button"
            className="secondary"
            disabled={busy}
            onClick={onCancel}
          >
            Отмена
          </button>
          <button
            ref={confirmRef}
            type="button"
            className="danger-btn"
            disabled={busy}
            onClick={onConfirm}
          >
            {busy ? "Выполняется…" : "Подтвердить"}
          </button>
        </div>
      </div>
    </div>
  );
}
