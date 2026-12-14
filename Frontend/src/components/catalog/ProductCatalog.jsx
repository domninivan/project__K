import CatalogState from "./CatalogState";
import styles from "./Catalog.module.css";
import { shortProductDescription } from "../../utils/productData";

export default function ProductCatalog({
  products = [], loading, error, onRetry, onOpenProduct, onAddProduct,
  search = "", onSearchChange,
}) {
  const query = search.trim().toLocaleLowerCase("ru");
  const matches = products.filter(({ title, article }) =>
    [title, article].some((text) => (text ?? "").toLocaleLowerCase("ru").includes(query))
  );
  const showResults = !loading && !error && matches.length > 0;

  return (
    <section aria-label="Каталог изделий">
      <div className={`${styles.panel} ${styles.toolbar}`}>
        <label className={styles.search}>
          Поиск по названию или артикулу
          <input type="search" value={search} disabled={loading}
            onChange={(event) => onSearchChange(event.target.value)} />
        </label>
        {!loading && !error && <span className={styles.muted} role="status">Найдено: {matches.length}</span>}
      </div>
      {showResults ? (
        <ul className={styles.list}>
          {matches.map((product) => (
            <li className={styles.item} key={product.id}>
              <button type="button" className={styles.productLink} onClick={() => onOpenProduct(product.id)}>
                <span className={styles.article}>{product.article || "Без артикула"}</span>
                <span>
                  <strong>{product.title || "Без названия"}</strong>
                  <span className={styles.muted}>{product.material || "Материал не указан"} · шт.</span>
                  {product.description && <span className={styles.summary}>{shortProductDescription(product.description)}</span>}
                  {!product.active && <span className={styles.archived}>Архив</span>}
                </span>
              </button>
              {product.active && onAddProduct && (
                <button type="button" className="outline-btn" onClick={() => onAddProduct(product.id)}>
                  Добавить в заказ
                </button>
              )}
            </li>
          ))}
        </ul>
      ) : (
        <CatalogState loading={loading} error={error} onRetry={onRetry} loadingText="Загрузка каталога…"
          emptyText={products.length ? "По запросу ничего не найдено." : "Каталог пуст."} />
      )}
    </section>
  );
}
