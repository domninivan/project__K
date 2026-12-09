import { useEffect, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { saveProductRoute } from "../api/adminProductsApi";
import { getProduct } from "../api/productsApi";
import {
  normalizeFieldErrors,
  toProductDetail,
  toOperationForms,
} from "../utils/productData";
import ProductRouteEditor from "./_stubs/ProductRouteEditor";

export default function AdminProductRoutePage() {
  const { productId } = useParams();
  const [product, setProduct] = useState(null);
  const [operations, setOperations] = useState([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [fieldErrors, setFieldErrors] = useState({});
  const [busy, setBusy] = useState(false);
  const [submitError, setSubmitError] = useState(null);
  const [success, setSuccess] = useState(null);
  const requestSeq = useRef(0);

  async function loadProduct() {
    const request = ++requestSeq.current;
    setLoading(true);
    setLoadError(null);
    setNotFound(false);
    try {
      const data = await getProduct(productId);
      if (request !== requestSeq.current) return;
      const detail = toProductDetail(data);
      if (!detail) throw new Error("Сервер вернул пустую карточку изделия.");
      setProduct(detail);
      setOperations(toOperationForms(detail.operations));
    } catch (failure) {
      if (request !== requestSeq.current) return;
      setProduct(null);
      setOperations([]);
      if (failure.status === 404) {
        setNotFound(true);
      } else {
        setLoadError(`Не удалось загрузить маршрут: ${failure.message}`);
      }
    } finally {
      if (request === requestSeq.current) setLoading(false);
    }
  }

  useEffect(() => {
    setFieldErrors({});
    setSubmitError(null);
    setSuccess(null);
    loadProduct();
  }, [productId]);

  function handleOperationsChange(nextOperations) {
    setOperations(nextOperations);
    setSuccess(null);
  }

  async function handleSave(nextOperations) {
    if (busy || !product) return;

    setBusy(true);
    setSubmitError(null);
    setFieldErrors({});
    setSuccess(null);
    try {
      const saved = await saveProductRoute(productId, {
        expectedVersion: product.version,
        operations: nextOperations,
      });
      const detail = toProductDetail(saved);
      if (!detail) throw new Error("Сервер вернул пустую карточку изделия.");
      setProduct(detail);
      setOperations(toOperationForms(detail.operations));
      setSuccess("Маршрут сохранён.");
    } catch (failure) {
      // При 409 форма остаётся заполненной. Автоматического повторного PUT нет.
      setFieldErrors(normalizeFieldErrors(failure.fieldErrors));
      if (failure.status === 409) {
        setSubmitError(
          `Конфликт версии: ${failure.message}. Маршрут не сохранён; обновите карточку и повторите.`
        );
      } else {
        setSubmitError(failure.message);
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="order-page">
      <Link to="/admin/products" className="back-link">
        ← К изделиям
      </Link>

      <div className="page-header">
        <div>
          <h2>Маршрут изделия</h2>
          {product && (
            <p>
              {product.article || "Без артикула"} · {product.title} · версия{" "}
              {product.version}
              {!product.active && " · архив"}
            </p>
          )}
        </div>
        {product && (
          <Link
            to={`/admin/products/${product.id}`}
            className="button-link outline-btn"
          >
            Карточка изделия
          </Link>
        )}
      </div>

      {loading && <p className="empty-state">Загрузка маршрута…</p>}

      {!loading && loadError && (
        <div className="card form-card" role="alert">
          <p className="error">{loadError}</p>
          <div className="inline-actions">
            <button type="button" className="outline-btn" onClick={loadProduct}>
              Повторить
            </button>
          </div>
        </div>
      )}

      {!loading && notFound && (
        <div className="card form-card">
          <h3>Изделие не найдено</h3>
          <p className="empty-state">
            Возможно, карточка была удалена или ссылка устарела.
          </p>
        </div>
      )}

      {!loading && !loadError && !notFound && (
        <>
          {success && (
            <p className="flash-success" role="status">
              {success}
            </p>
          )}
          {submitError && (
            <p className="error" role="alert">
              {submitError}
            </p>
          )}
          <ProductRouteEditor
            operations={operations}
            fieldErrors={fieldErrors}
            busy={busy}
            onChange={handleOperationsChange}
            onSave={handleSave}
          />
        </>
      )}
    </div>
  );
}
