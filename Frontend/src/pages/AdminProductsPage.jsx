import { useEffect, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { archiveProduct, listAdminProducts } from "../api/adminProductsApi";
import { toProductSummary } from "../utils/productData";
import AdminProductsTable from "./_stubs/AdminProductsTable";
import ConfirmActionDialog from "./_stubs/ConfirmActionDialog";

export default function AdminProductsPage() {
  const navigate = useNavigate();
  const [products, setProducts] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [archiveTarget, setArchiveTarget] = useState(null);
  const [archiveError, setArchiveError] = useState(null);
  const [busyIds, setBusyIds] = useState([]);
  const [confirmBusy, setConfirmBusy] = useState(false);
  const requestSeq = useRef(0);

  async function loadProducts() {
    const request = ++requestSeq.current;
    setLoading(true);
    setError(null);
    try {
      const data = await listAdminProducts();
      if (request !== requestSeq.current) return;
      setProducts(
        (Array.isArray(data) ? data : [])
          .map(toProductSummary)
          .filter(Boolean)
      );
    } catch (failure) {
      if (request !== requestSeq.current) return;
      setError(`Не удалось загрузить изделия: ${failure.message}`);
    } finally {
      if (request === requestSeq.current) setLoading(false);
    }
  }

  useEffect(() => {
    loadProducts();
  }, []);

  function openArchive(product) {
    if (!product.active || confirmBusy) return;
    setArchiveError(null);
    setArchiveTarget(product);
  }

  async function confirmArchive() {
    if (!archiveTarget || confirmBusy) return;
    const target = archiveTarget;

    setConfirmBusy(true);
    setArchiveError(null);
    setBusyIds((previous) => [...previous, target.id]);
    try {
      const saved = await archiveProduct(target.id, target.version);
      const summary = toProductSummary(saved);
      setProducts((previous) =>
        previous.map((product) => (product.id === target.id ? summary : product))
      );
      setArchiveTarget(null);
    } catch (failure) {
      setArchiveTarget(null);
      if (failure.status === 409) {
        // Конфликт версии не скрываем и не повторяем POST автоматически.
        // Загружаем актуальные версии, чтобы следующее действие было осознанным.
        setArchiveError(
          `Изделие уже изменено. Список обновлён, повторите действие при необходимости. ${failure.message}`
        );
        await loadProducts();
      } else {
        setArchiveError(`Не удалось архивировать изделие: ${failure.message}`);
      }
    } finally {
      setBusyIds((previous) => previous.filter((id) => id !== target.id));
      setConfirmBusy(false);
    }
  }

  return (
    <div className="order-page">
      <div className="page-header">
        <div>
          <h2>Изделия</h2>
          <p>Административный каталог, версии и маршруты.</p>
        </div>
        <Link to="/admin/products/new" className="button-link">
          + Добавить изделие
        </Link>
      </div>

      {archiveError && (
        <p className="error" role="alert">
          {archiveError}
        </p>
      )}

      <AdminProductsTable
        products={products}
        loading={loading}
        error={error}
        busyIds={busyIds}
        onEdit={(id) => navigate(`/admin/products/${id}`)}
        onEditRoute={(id) => navigate(`/admin/products/${id}/route`)}
        onArchive={openArchive}
        onRetry={loadProducts}
      />

      <ConfirmActionDialog
        open={archiveTarget != null}
        title="Архивировать изделие?"
        description={
          archiveTarget
            ? `Изделие «${archiveTarget.title}» (${archiveTarget.article || "без артикула"}) будет скрыто из каталога и недоступно для новых заказов. Существующие заказы сохранят изделие. Физического удаления не происходит.`
            : ""
        }
        busy={confirmBusy}
        onConfirm={confirmArchive}
        onCancel={() => {
          if (!confirmBusy) setArchiveTarget(null);
        }}
      />
    </div>
  );
}
