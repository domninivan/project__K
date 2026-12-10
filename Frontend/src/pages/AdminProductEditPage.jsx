import { useEffect, useRef, useState } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router-dom";
import { createProduct, updateProduct } from "../api/adminProductsApi";
import { getProduct } from "../api/productsApi";
import {
  emptyProductForm,
  normalizeFieldErrors,
  toProductDetail,
  toProductForm,
} from "../utils/productData";
import ProductEditor from "./_stubs/ProductEditor";
import ConfirmActionDialog from "./_stubs/ConfirmActionDialog";

export default function AdminProductEditPage() {
  const { productId } = useParams();
  const isNew = !productId;
  const navigate = useNavigate();
  const location = useLocation();

  const [product, setProduct] = useState(null);
  const [form, setForm] = useState(() => emptyProductForm());
  const [loading, setLoading] = useState(!isNew);
  const [loadError, setLoadError] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [fieldErrors, setFieldErrors] = useState({});
  const [busy, setBusy] = useState(false);
  const [submitError, setSubmitError] = useState(null);
  const [success, setSuccess] = useState(null);
  const requestSeq = useRef(0);
  const [confirmReload, setConfirmReload] = useState(false);

  async function loadProduct() {
    if (isNew) {
      setProduct(null);
      setForm(emptyProductForm());
      setLoading(false);
      setLoadError(null);
      setNotFound(false);
      return;
    }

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
      setForm(toProductForm(detail));
    } catch (failure) {
      if (request !== requestSeq.current) return;
      setProduct(null);
      if (failure.status === 404) {
        setNotFound(true);
      } else {
        setLoadError(`Не удалось загрузить изделие: ${failure.message}`);
      }
    } finally {
      if (request === requestSeq.current) setLoading(false);
    }
  }

  async function reloadConfirmed() {
    if (busy) return;
    setConfirmReload(false);
    const request = ++requestSeq.current;
    setBusy(true);
    try {
      const detail = toProductDetail(await getProduct(productId));
      if (request !== requestSeq.current) return;
      if (!detail) throw new Error("Сервер вернул пустую карточку изделия.");
      setProduct(detail);
      setForm(toProductForm(detail));
      setFieldErrors({});
      setSubmitError(null);
      setSuccess("Загружена актуальная версия. Проверьте данные перед сохранением.");
    } catch (failure) {
      if (request === requestSeq.current) {
        setSubmitError(`Не удалось обновить данные: ${failure.message}. Введённые данные сохранены.`);
      }
    } finally {
      if (request === requestSeq.current) setBusy(false);
    }
  }

  useEffect(() => {
    setConfirmReload(false);
    setBusy(false);
    setFieldErrors({});
    setSubmitError(null);
    setSuccess(null);
    loadProduct();
  }, [productId]);

  // Сообщение после создания передаётся через state и сразу убирается из URL.
  useEffect(() => {
    if (!location.state?.flash) return;
    setSuccess(location.state.flash);
    navigate(location.pathname, { replace: true, state: null });
  }, [location.state, location.pathname, navigate]);

  function handleFormChange(nextForm) {
    setForm(nextForm);
    setSuccess(null);
  }

  async function handleSubmit(input) {
    if (busy || (!isNew && !product)) return;

    setBusy(true);
    setSubmitError(null);
    setFieldErrors({});
    setSuccess(null);
    try {
      const saved = isNew
        ? await createProduct(input)
        : await updateProduct(productId, {
            ...input,
            expectedVersion: product.version,
          });
      const detail = toProductDetail(saved);
      if (!detail) throw new Error("Сервер вернул пустую карточку изделия.");

      if (isNew) {
        navigate(`/admin/products/${detail.id}`, {
          replace: true,
          state: { flash: "Изделие создано." },
        });
        return;
      }

      setProduct(detail);
      setForm(toProductForm(detail));
      setSuccess("Изменения сохранены.");
    } catch (failure) {
      const nextFieldErrors = normalizeFieldErrors(failure.fieldErrors);
      setFieldErrors(nextFieldErrors);
      if (failure.status === 409) {
        setSubmitError(
          `Конфликт версии: ${failure.message}. Форма сохранена; обновите карточку, чтобы получить актуальную версию.`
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
      <ConfirmActionDialog
        open={confirmReload}
        title="Загрузить актуальные данные?"
        description="Несохранённые изменения формы будут заменены данными с сервера. При ошибке загрузки введённые данные останутся в форме."
        busy={busy}
        onConfirm={reloadConfirmed}
        onCancel={() => setConfirmReload(false)}
      />
      <Link to="/admin/products" className="back-link">
        ← К изделиям
      </Link>

      <div className="page-header">
        <div>
          <h2>{isNew ? "Новое изделие" : "Редактирование изделия"}</h2>
          {product && (
            <p>
              {product.article || "Без артикула"} · версия {product.version}
              {!product.active && " · архив"}
            </p>
          )}
        </div>
        {product && (
          <div className="inline-actions">
            <button type="button" className="outline-btn" disabled={busy || loading}
              onClick={() => setConfirmReload(true)}>
              Обновить данные
            </button>
            <Link
              to={`/admin/products/${product.id}/route`}
              className="button-link outline-btn"
            >
              Маршрут изделия
            </Link>
          </div>
        )}
      </div>

      {loading && <p className="empty-state">Загрузка изделия…</p>}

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
          <ProductEditor
            key={`${productId ?? "new"}-${product?.version ?? 0}`}
            value={form}
            fieldErrors={fieldErrors}
            busy={busy}
            onChange={handleFormChange}
            onSubmit={handleSubmit}
            onCancel={() => navigate("/admin/products")}
          />
        </>
      )}
    </div>
  );
}
