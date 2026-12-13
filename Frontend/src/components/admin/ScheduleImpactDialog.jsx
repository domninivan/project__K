import { useId, useLayoutEffect, useRef } from "react";
import styles from "../equipment/Equipment.module.css";

export default function ScheduleImpactDialog({
  open, affectedPlans = [], busy, error, onApply, onCancel,
}) {
  const titleId = useId();
  const descriptionId = useId();
  const dialogRef = useRef(null);
  const cancelRef = useRef(null);

  useLayoutEffect(() => {
    if (!open) return;
    const dialog = dialogRef.current;
    const trigger = document.activeElement;
    dialog.showModal();
    cancelRef.current.focus();
    return () => {
      dialog.close();
      if (trigger instanceof HTMLElement && trigger.isConnected) trigger.focus();
    };
  }, [open]);

  return (
    <dialog ref={dialogRef} className={styles.dialog}
      aria-labelledby={titleId} aria-describedby={descriptionId} aria-busy={Boolean(busy)}
      onCancel={(event) => {
        event.preventDefault();
        if (!busy) onCancel();
      }}>
      <h3 id={titleId}>Последствия изменения календаря</h3>
      <p id={descriptionId}>
        {affectedPlans.length
          ? "После применения эти планы станут недействительными и потребуют пересчёта."
          : "Действующие планы не нарушаются."}
      </p>
      {affectedPlans.length > 0 && (
        <div className={styles.table} role="region" aria-label="Затронутые планы" tabIndex={0}>
          <table>
            <thead><tr><th scope="col">План</th><th scope="col">Заказ</th><th scope="col">Причина</th></tr></thead>
            <tbody>
              {affectedPlans.map(({ planId, orderId, reason }) => (
                <tr key={planId}><td>№{planId}</td><td>№{orderId}</td><td>{reason || "—"}</td></tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {error && <p className={styles.error} role="alert">{error}</p>}
      <div className={styles.actions}>
        <button ref={cancelRef} className="outline-btn" type="button" disabled={busy} onClick={onCancel}>Отмена</button>
        <button type="button" disabled={busy} onClick={onApply}>
          {busy ? "Применение…" : "Применить изменения"}
        </button>
      </div>
    </dialog>
  );
}
