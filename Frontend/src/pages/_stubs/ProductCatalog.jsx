import { shortProductDescription } from "../../utils/productData";

// Временная заглушка компонента #65 ProductCatalog.
// Контракт: Frontend/docs/components-contract.md, раздел ProductCatalog.

export default function ProductCatalog({
  products,
  loading,
  error,
  onRetry,
  onOpenProduct,
  onAddProduct,
  search,
  onSearchChange,
}) {
  const items = Array.isArray(products) ? products : [];
  const needle = search.trim().toLocaleLowerCase("ru");
  const filtered = needle
    ? items.filter(
        (product) =>
          product.title.toLocaleLowerCase("ru").includes(needle) ||
          product.article.toLocaleLowerCase("ru").includes(needle)
      )
    : items;

  return (
    <section>
      <div className="catalog-toolbar card">
        <label className="search-field">
          Поиск по названию или артикулу
          <input
            type="search"
            value={search}
            onChange={(event) => onSearchChange(event.target.value)}
            placeholder="Например, SHAFT-020"
            disabled={loading}
          />
        </label>
        <span className="muted-text">
          Найдено: {loading ? "…" : filtered.length}
        </span>
      </div>

      {loading && <p className="empty-state">Загрузка каталога…</p>}

      {!loading && error && (
        <div className="card form-card" role="alert">
          <p className="error">{error}</p>
          <div className="inline-actions">
            <button type="button" className="outline-btn" onClick={onRetry}>
              Повторить
            </button>
          </div>
        </div>
      )}

      {!loading && !error && items.length === 0 && (
        <p className="empty-state">Каталог пуст.</p>
      )}

      {!loading && !error && items.length > 0 && filtered.length === 0 && (
        <p className="empty-state">По запросу ничего не найдено.</p>
      )}

      {!loading && !error && filtered.length > 0 && (
        <div className="product-grid">
          {filtered.map((product) => (
            <article className="card product-card" key={product.id}>
              <div className="product-card-header">
                <span className="badge">{product.article || "Без артикула"}</span>
                {!product.active && (
                  <span className="badge status-archive">Архив</span>
                )}
              </div>
              <h3>{product.title || "Без названия"}</h3>
              <p className="product-description">
                {shortProductDescription(product.description)}
              </p>
              <dl className="product-card-meta">
                <div>
                  <dt>Материал</dt>
                  <dd>{product.material || "Не указан"}</dd>
                </div>
                <div>
                  <dt>Единица</dt>
                  <dd>шт.</dd>
                </div>
              </dl>
              <div className="product-card-actions">
                <button
                  type="button"
                  className="outline-btn"
                  onClick={() => onOpenProduct(product.id)}
                >
                  Открыть
                </button>
                <button
                  type="button"
                  disabled={!product.active}
                  onClick={() => onAddProduct(product.id)}
                >
                  В заказ
                </button>
              </div>
            </article>
          ))}
        </div>
      )}
    </section>
  );
}
