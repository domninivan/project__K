// Временная заглушка компонента #65 AdminProductsTable.
// Контракт: Frontend/docs/components-contract.md, раздел AdminProductsTable.

export default function AdminProductsTable({
  products,
  loading,
  error,
  busyIds = [],
  onEdit,
  onEditRoute,
  onArchive,
  onRetry,
}) {
  const rows = Array.isArray(products) ? products : [];

  if (loading) return <p className="empty-state">Загрузка изделий…</p>;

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
    return <p className="empty-state">Изделий пока нет.</p>;
  }

  return (
    <div className="card table-wrap">
      <table>
        <thead>
          <tr>
            <th>ID</th>
            <th>Артикул</th>
            <th>Наименование</th>
            <th>Единица</th>
            <th>Версия</th>
            <th>Состояние</th>
            <th className="center">Действия</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((product) => {
            const busy = busyIds.includes(product.id);
            return (
              <tr key={product.id}>
                <td>{product.id}</td>
                <td>{product.article || "—"}</td>
                <td>{product.title || "Без названия"}</td>
                <td>шт.</td>
                <td>{product.version}</td>
                <td>
                  {product.active ? (
                    <span className="badge status-planned">Активно</span>
                  ) : (
                    <span className="badge status-archive">Архив</span>
                  )}
                </td>
                <td className="order-actions-cell">
                  <div className="order-actions">
                    <button
                      type="button"
                      className="outline-btn"
                      disabled={busy}
                      onClick={() => onEdit(product.id)}
                    >
                      Изменить
                    </button>
                    <button
                      type="button"
                      className="outline-btn"
                      disabled={busy}
                      onClick={() => onEditRoute(product.id)}
                    >
                      Маршрут
                    </button>
                    <button
                      type="button"
                      className="danger-btn"
                      disabled={busy || !product.active}
                      onClick={() => onArchive(product)}
                    >
                      {busy ? "Архивация…" : "В архив"}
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
