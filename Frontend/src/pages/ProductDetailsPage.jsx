import { useEffect, useRef, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { getProduct } from "../api/productsApi";
import { toProductDetail } from "../utils/productData";
import ProductDetails from "./_stubs/ProductDetails";

export default function ProductDetailsPage() {
  const { productId } = useParams();
  const navigate = useNavigate();
  const [product, setProduct] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const requestSeq = useRef(0);

  async function loadProduct() {
    const request = ++requestSeq.current;
    setLoading(true);
    setError(null);
    try {
      const data = await getProduct(productId);
      if (request !== requestSeq.current) return;
      const detail = toProductDetail(data);
      if (!detail) throw new Error("Сервер вернул пустую карточку изделия.");
      setProduct(detail);
    } catch (failure) {
      if (request !== requestSeq.current) return;
      setProduct(null);
      if (failure.status === 404) {
        setError("Изделие не найдено.");
      } else {
        setError(`Не удалось загрузить изделие: ${failure.message}`);
      }
    } finally {
      if (request === requestSeq.current) setLoading(false);
    }
  }

  useEffect(() => {
    setProduct(null);
    loadProduct();
  }, [productId]);

  function addToOrder(id) {
    navigate("/orders/new", { state: { productId: id } });
  }

  return (
    <div className="order-page">
      <Link to="/products" className="back-link">
        ← К каталогу
      </Link>
      <ProductDetails
        product={product}
        loading={loading}
        error={error}
        onRetry={loadProduct}
        onAddProduct={addToOrder}
      />
    </div>
  );
}
