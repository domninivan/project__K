import { useEffect, useState } from "react";
import { Link, useLocation, useNavigate } from "react-router-dom";
import { useOrders } from "../context/OrdersContext";
import { isApi } from "../config/dataMode";
import { formatAgreedDate, getOrderStatus } from "../utils/orderDisplay";

export default function PlannerOrdersPage() {
  const { orders, loading, error, loadOrders, calculatePlan } = useOrders();
  const navigate = useNavigate();
  const location = useLocation();
  const [filter, setFilter] = useState("all");
  const [pendingId, setPendingId] = useState(null);
  const [errors, setErrors] = useState({});

  const filteredOrders = orders.filter((order) => {
    if (isApi && filter === "unplanned") return order.canCalculate === true;
    if (isApi && filter === "decision") return ["NEW", "READY_FOR_PLANNING"].includes(order.status) &&
      ["ACCEPTED", "REJECTED"].includes(order.proposalStatus);
    if (filter === "unplanned") return order.status === "NEW" && !order.plan;
    if (filter === "decision") return order.status === "NEW" &&
      ["ACCEPTED", "REJECTED"].includes(order.proposal?.status);
    return true;
  });

  // Обновление списка при возвращении на вкладку.
  useEffect(() => {
    if (!isApi) return;
    function onVisible() {
      if (document.visibilityState === "visible") loadOrders();
    }
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [loadOrders]);

  // Возврат с карточки заказа: перечитываем список при SPA-переходе.
  useEffect(() => {
    if (!isApi) return;
    loadOrders();
  }, [isApi, loadOrders, location.key]);

  async function calculate(id) {
    setPendingId(id);
    setErrors((previous) => ({ ...previous, [id]: null }));
    try {
      await calculatePlan(id);
      navigate(`/planner/orders/${id}`);
    } catch (error) {
      setErrors((previous) => ({ ...previous, [id]: error.message }));
    } finally {
      setPendingId(null);
    }
  }

  return (
    <>
      <div className="page-header">
        <h2>Заказы планировщика</h2>
        <div style={{ display: "flex", gap: "10px", alignItems: "center" }}>
          <label>Фильтр заказов <select value={filter} onChange={(event) => setFilter(event.target.value)}>
            <option value="all">Все</option>
            <option value="unplanned">Без плана</option>
            <option value="decision">Требуют решения</option>
          </select></label>
          {isApi && (
            <button type="button" className="outline-btn" disabled={loading} onClick={loadOrders}>
              Обновить
            </button>
          )}
        </div>
      </div>

      {isApi && loading && <p>Загрузка заказов…</p>}

      {isApi && error && !loading && (
        <div role="alert">
          <p className="error">Не удалось загрузить заказы: {error}</p>
          <button type="button" className="outline-btn" onClick={loadOrders}>
            Повторить
          </button>
        </div>
      )}

      {!loading && !error && filteredOrders.length === 0 ? (
        <p>Нет заказов по выбранному фильтру.</p>
      ) : !loading && !error ? (
        <div className="card table-wrap">
          <table>
            <thead><tr><th>Номер</th><th>Заказчик</th><th>Менеджер</th><th>Состав</th><th>Согласованный срок</th>
              <th>Состояние</th><th>Действия</th></tr></thead>
            <tbody>
              {filteredOrders.map((order) => (
                <tr key={order.id}>
                  <td>{order.id}</td>
                  <td>{order.customer?.customerName || "Не указан"}</td>
                  <td>{order.managerName || "Не указан"}</td>
                  <td>{order.items.map((item) => <div key={item.id}>{item.productTitle} — {item.quantity} шт.</div>)}</td>
                  <td>{formatAgreedDate(order.agreedDate)}</td>
                  <td>{getOrderStatus(order)}</td>
                  <td className="order-actions-cell">
                    {!isApi && order.status === "NEW" && !order.plan ? (
                      <button type="button" disabled={pendingId !== null} onClick={() => calculate(order.id)}>
                        {pendingId === order.id ? "Расчёт…" : errors[order.id] ? "Повторить расчёт" : "Рассчитать"}
                      </button>
                    ) : <Link className="button-link outline-btn" to={`/planner/orders/${order.id}`}>Открыть</Link>}
                    {errors[order.id] && <p className="error" role="alert">{errors[order.id]}</p>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : null}
    </>
  );
}
