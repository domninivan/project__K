import styles from "../equipment/Equipment.module.css";
import { formatMoscowDateTime } from "../equipment/equipmentDisplay";

export default function PlanInvalidatedBanner({
  planStatus,
  reason,
  oldFinishAt,
  newFinishAt,
  busy,
  onRecalculate,
}) {
  if (planStatus !== "INVALIDATED") return null;

  return (
    <section className={styles.warning} role="alert">
      <h3>План недействителен, требуется пересчёт</h3>
      <p>{reason || "Причина не указана сервером."}</p>
      <p>
        Прежний прогноз завершения: {formatMoscowDateTime(oldFinishAt)}{" "}
        <span className={styles.archive}>устарел</span>
      </p>
      <p>{newFinishAt ? `Новый срок: ${formatMoscowDateTime(newFinishAt)}` : "Новый срок ещё не рассчитан."}</p>
      {onRecalculate && (
        <div className={styles.actions}>
          <button type="button" disabled={busy} onClick={onRecalculate}>
            {busy ? "Пересчёт…" : "Пересчитать план"}
          </button>
        </div>
      )}
    </section>
  );
}
