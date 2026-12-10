import { useEffect, useState } from "react";
import { operationTypeLabel } from "../../utils/productData";

// Временная заглушка компонента #65 ProductDetails.
// Контракт: Frontend/docs/components-contract.md, раздел ProductDetails.

function formatDimension(value) {
  return value == null ? "Не указан" : `${value} мм`;
}

export default function ProductDetails({
  product,
  loading,
  error,
  onRetry,
  onAddProduct,
}) {
  const [imageFailed, setImageFailed] = useState(false);

  useEffect(() => {
    setImageFailed(false);
  }, [product?.imageUrl]);

  if (loading) return <p className="empty-state">Загрузка изделия…</p>;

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

  if (!product) {
    return <p className="empty-state">Изделие не найдено.</p>;
  }

  return (
    <article className="card order-details">
      <div className="product-details-heading">
        <div>
          <p className="muted-text">{product.article || "Без артикула"}</p>
          <h2>{product.title || "Без названия"}</h2>
        </div>
        <div className="product-details-badges">
          {!product.active && <span className="badge status-archive">Архив</span>}
          <span className="badge">Версия {product.version}</span>
        </div>
      </div>

      <div className="product-details-layout">
        <div className="product-image-box">
          {product.imageUrl && !imageFailed ? (
            <img
              src={product.imageUrl}
              alt={product.title || "Изображение изделия"}
              onError={() => setImageFailed(true)}
            />
          ) : (
            <span className="muted-text">Изображение не загружено</span>
          )}
        </div>

        <div>
          <p className="product-description">
            {product.description || "Описание не указано"}
          </p>
          <dl className="product-facts">
            <div>
              <dt>Единица измерения</dt>
              <dd>шт. (PCS)</dd>
            </div>
            <div>
              <dt>Материал</dt>
              <dd>{product.material || "Не указан"}</dd>
            </div>
            <div>
              <dt>Длина</dt>
              <dd>{formatDimension(product.lengthMm)}</dd>
            </div>
            <div>
              <dt>Ширина</dt>
              <dd>{formatDimension(product.widthMm)}</dd>
            </div>
            <div>
              <dt>Высота</dt>
              <dd>{formatDimension(product.heightMm)}</dd>
            </div>
            <div>
              <dt>Диаметр</dt>
              <dd>{formatDimension(product.diameterMm)}</dd>
            </div>
          </dl>
        </div>
      </div>

      <h3>Маршрут и нормативы</h3>
      {product.operations.length === 0 ? (
        <p className="empty-state">Маршрут изделия не задан.</p>
      ) : (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>№</th>
                <th>Операция</th>
                <th>Секунд на штуку</th>
              </tr>
            </thead>
            <tbody>
              {product.operations.map((operation) => (
                <tr key={operation.clientKey}>
                  <td>{operation.sequenceNumber}</td>
                  <td>{operationTypeLabel(operation.operationType)}</td>
                  <td>{operation.timePerUnitSeconds || "—"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      <div className="form-buttons">
        <button
          type="button"
          disabled={!product.active}
          onClick={() => onAddProduct(product.id)}
        >
          Добавить в заказ
        </button>
      </div>
    </article>
  );
}
