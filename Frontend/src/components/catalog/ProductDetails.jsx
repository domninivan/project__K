import { useState } from "react";
import CatalogState from "./CatalogState";
import styles from "./Catalog.module.css";

const dimensions = [
  ["lengthMm", "Длина"],
  ["widthMm", "Ширина"],
  ["heightMm", "Высота"],
  ["diameterMm", "Диаметр"],
];

function ProductImage({ url, title }) {
  const [unavailable, setUnavailable] = useState(false);
  return (
    <div className={styles.image}>
      {url && !unavailable ? (
        <img src={url} alt={title || "Изделие"} onError={() => setUnavailable(true)} />
      ) : (
        <span>Изображение недоступно</span>
      )}
    </div>
  );
}

export default function ProductDetails({ product, loading, error, onRetry, onAddProduct }) {
  if (loading || error || !product) {
    return <CatalogState loading={loading} error={error} onRetry={onRetry}
      loadingText="Загрузка изделия…" emptyText="Изделие не найдено." />;
  }

  return (
    <article className={styles.panel}>
      <div className={styles.heading}>
        <div>
          <span className={styles.article}>{product.article || "Без артикула"}</span>
          <h2>{product.title || "Без названия"}</h2>
        </div>
        <span className={product.active ? styles.active : styles.archived}>
          {product.active ? "Доступно к заказу" : "Архив"}
        </span>
      </div>
      <ProductImage key={product.imageUrl} url={product.imageUrl} title={product.title} />
      <dl className={styles.properties}>
        <div><dt>Материал</dt><dd>{product.material || "Не указан"}</dd></div>
        <div><dt>Единица измерения</dt><dd>Штука (шт.)</dd></div>
        {dimensions.map(([field, label]) => (
          <div key={field}>
            <dt>{label}</dt>
            <dd>{product[field] > 0 ? `${product[field]} мм` : "Не указан"}</dd>
          </div>
        ))}
      </dl>
      {product.description && <p className={styles.description}>{product.description}</p>}
      {product.active && onAddProduct && (
        <div className={styles.actions}>
          <button type="button" onClick={() => onAddProduct(product.id)}>Добавить в заказ</button>
        </div>
      )}
    </article>
  );
}
