import { useEffect, useId, useRef } from "react";

// Временная заглушка компонента #66 ScheduleImpactDialog.
// Контракт: Frontend/docs/components-contract-66.md, раздел ScheduleImpactDialog.

export default function ScheduleImpactDialog({
  open,
  affectedPlans,
  busy,
  error,
  onApply,
  onCancel,
}) {
  const titleId = useId();
  const applyRef = useRef(null);
  const plans = Array.isArray(affectedPlans) ? affectedPlans : [];

  useEffect(() => {
    if (!open) return;
    const previouslyFocused = document.activeElement;
    applyRef.current?.focus();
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
      <div className="dialog card" role="dialog" aria-modal="true" aria-labelledby={titleId}>
        <h3 id={titleId}>Последствия изменения календаря</h3>

        {plans.length === 0 ? (
          <p>Действующие планы не нарушаются.</p>
        ) : (
          <>
            <p>
              Затронутые планы станут недействительными. Их потребуется
              пересчитать; автоматически ничего не меняется.
            </p>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>План</th>
                    <th>Заказ</th>
                    <th>Причина</th>
                  </tr>
                </thead>
                <tbody>
                  {plans.map((plan) => (
                    <tr key={plan.planId}>
                      <td>{plan.planId}</td>
                      <td>{plan.orderId}</td>
                      <td>{plan.reason}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        )}

        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}

        <div className="form-buttons">
          <button type="button" className="secondary" disabled={busy} onClick={onCancel}>
            Отмена
          </button>
          <button
            ref={applyRef}
            type="button"
            className="danger-btn"
            disabled={busy}
            onClick={onApply}
          >
            {busy ? "Применение…" : "Применить календарь"}
          </button>
        </div>
      </div>
    </div>
  );
}
