import { formatMoscowDateTime } from "../../utils/equipmentFormat";

// Временная заглушка компонента #66 PlanInvalidatedBanner.
// Контракт: Frontend/docs/components-contract-66.md, раздел PlanInvalidatedBanner.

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
    <section className="card order-details" role="alert">
      <h3>План недействителен, требуется пересчёт</h3>
      <p>{reason || "Причина не указана сервером."}</p>
      <p>
        Прежний прогноз завершения: {formatMoscowDateTime(oldFinishAt)}{" "}
        <span className="badge status-archive">устарел</span>
      </p>
      <p>
        Новый срок:{" "}
        {newFinishAt
          ? formatMoscowDateTime(newFinishAt)
          : "Новый срок ещё не рассчитан."}
      </p>
      {onRecalculate && (
        <div className="form-buttons">
          <button type="button" disabled={busy} onClick={onRecalculate}>
            {busy ? "Пересчёт…" : "Пересчитать план"}
          </button>
        </div>
      )}
    </section>
  );
}
