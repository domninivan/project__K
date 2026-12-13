import styles from "./Admin.module.css";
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

  if (loading) return <p className={styles.empty} role="status">Загрузка изделий…</p>;

  if (error) {
    return (
      <div className={styles.editor} role="alert">
        <p className={styles.error}>{error}</p>
        <div className={styles.inline}>
          <button type="button" className="outline-btn" onClick={onRetry}>
            Повторить
          </button>
        </div>
      </div>
    );
  }

  if (rows.length === 0) {
    return <p className={styles.empty}>Изделий пока нет.</p>;
  }

  return (
    <div className={styles.table} role="region" aria-label="Изделия" tabIndex={0}>
      <table>
        <thead>
          <tr>
            <th scope="col">Артикул</th>
            <th scope="col">Наименование</th>
            <th scope="col">Единица</th>
            <th scope="col">Версия</th>
            <th scope="col">Состояние</th>
            <th scope="col" className={styles.center}>Действия</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((product) => {
            const busy = busyIds.includes(product.id);
            return (
              <tr key={product.id}>

                <td>{product.article || "—"}</td>
                <td>{product.title || "Без названия"}</td>
                <td>шт. (PCS)</td>
                <td>{product.version}</td>
                <td>
                  {product.active ? (
                    <span className={styles.active}>Активно</span>
                  ) : (
                    <span className={styles.archive}>Архив</span>
                  )}
                </td>
                <td className={styles.actionsCell}>
                  <div className={styles.inline}>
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
                      className="outline-btn"
                      aria-disabled={busy || !product.active}
                      onClick={() => {
                        if (!busy && product.active) onArchive(product);
                      }}
                    >
                      {busy ? "Архивация…" : product.active ? "В архив" : "В архиве"}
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
