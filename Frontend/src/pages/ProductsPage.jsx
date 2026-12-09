import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { getProducts } from "../api/productsApi";
import { toProductSummary } from "../utils/productData";
import ProductCatalog from "./_stubs/ProductCatalog";

function ProductsPage() {
  const navigate = useNavigate();
  const [products, setProducts] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [search, setSearch] = useState("");
  const requestSeq = useRef(0);

  async function loadProducts() {
    const request = ++requestSeq.current;
    setLoading(true);
    setError(null);
    try {
      const data = await getProducts();
      if (request !== requestSeq.current) return;
      setProducts(
        (Array.isArray(data) ? data : [])
          .map(toProductSummary)
          .filter(Boolean)
      );
    } catch (failure) {
      if (request !== requestSeq.current) return;
      setError(`Не удалось загрузить каталог: ${failure.message}`);
    } finally {
      if (request === requestSeq.current) setLoading(false);
    }
  }

  useEffect(() => {
    loadProducts();
  }, []);

  function openProduct(productId) {
    navigate(`/products/${productId}`);
  }

  function addProduct(productId) {
    navigate("/orders/new", { state: { productId } });
  }

  return (
    <div>
      <div className="page-header">
        <div>
          <h2>Изделия</h2>
          <p>Номенклатура выпускаемой продукции.</p>
        </div>
      </div>

      <ProductCatalog
        products={products}
        loading={loading}
        error={error}
        onRetry={loadProducts}
        onOpenProduct={openProduct}
        onAddProduct={addProduct}
        search={search}
        onSearchChange={setSearch}
      />
    </div>
  );
}

export default ProductsPage;
