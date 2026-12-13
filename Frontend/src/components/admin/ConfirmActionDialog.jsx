import { useId, useLayoutEffect, useRef } from "react";
import styles from "./Admin.module.css";

export default function ConfirmActionDialog({ open, title, description, busy, onConfirm, onCancel }) {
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
    <dialog
      ref={dialogRef}
      className={styles.dialog}
      aria-labelledby={titleId}
      aria-describedby={descriptionId}
      aria-busy={Boolean(busy)}
      onCancel={(event) => {
        event.preventDefault();
        if (!busy) onCancel();
      }}
    >
      <h3 id={titleId}>{title}</h3>
      <p id={descriptionId}>{description}</p>
      <div className={styles.actions}>
        <button ref={cancelRef} className="outline-btn" type="button" disabled={busy} onClick={onCancel}>
          Отмена
        </button>
        <button type="button" disabled={busy} onClick={onConfirm}>
          {busy ? "Выполняется…" : "Подтвердить"}
        </button>
      </div>
    </dialog>
  );
}
