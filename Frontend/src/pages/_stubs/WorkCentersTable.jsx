// Временная заглушка компонента #66 WorkCentersTable.
// Контракт: Frontend/docs/components-contract-66.md, раздел WorkCentersTable.

const OPERATION_LABELS = {
  CUTTING: "Резка",
  TURNING: "Точение",
  MILLING: "Фрезеровка",
  GRINDING: "Шлифовка",
  DRILLING: "Сверление",
  INSPECTION: "Контроль",
};

function operationLabel(type) {
  return OPERATION_LABELS[type] ?? type;
}

export default function WorkCentersTable({
  workCenters,
  loading,
  error,
  busyIds = [],
  onRetry,
  onEdit,
  onCalendar,
  onArchive,
}) {
  const rows = Array.isArray(workCenters) ? workCenters : [];

  if (loading) return <p className="empty-state">Загрузка станков…</p>;

  if (error) {
    return (
      <div className="card form-card" role="alert">
        <p className="error">{error}</p>
        <div className="inline-actions">
          <button type="button" className="outline-btn" onClick={onRetry}>
            Повторить
          </button>
        </div>
      </div>
    );
  }

  if (rows.length === 0) {
    return <p className="empty-state">Станков пока нет.</p>;
  }

  return (
    <div className="card table-wrap">
      <table>
        <thead>
          <tr>
            <th>Код</th>
            <th>Название</th>
            <th>Операции</th>
            <th>Состояние</th>
            <th>Версия</th>
            <th>Действия</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((workCenter) => {
            const busy = busyIds.includes(workCenter.id);
            return (
              <tr key={workCenter.id}>
                <td>{workCenter.code}</td>
                <td>{workCenter.title}</td>
                <td>
                  {(workCenter.operationTypes ?? [])
                    .map(operationLabel)
                    .join(", ") || "—"}
                </td>
                <td>
                  {workCenter.active ? (
                    <span className="badge status-planned">Активен</span>
                  ) : (
                    <span className="badge status-archive">Архив</span>
                  )}
                </td>
                <td>{workCenter.version}</td>
                <td>
                  <div className="inline-actions compact">
                    <button
                      type="button"
                      className="outline-btn"
                      disabled={busy}
                      onClick={() => onEdit(workCenter.id)}
                    >
                      Изменить
                    </button>
                    <button
                      type="button"
                      className="outline-btn"
                      disabled={busy}
                      onClick={() => onCalendar(workCenter.id)}
                    >
                      Календарь
                    </button>
                    <button
                      type="button"
                      className="danger-btn"
                      disabled={busy || !workCenter.active}
                      onClick={() => onArchive(workCenter)}
                    >
                      {busy ? "Выполняется…" : "Архивировать"}
                    </button>
                  </div>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
