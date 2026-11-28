import { useEffect, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { useOrders } from "../context/OrdersContext";
import { getOrderById } from "../api/ordersApi";
import { isApi } from "../config/dataMode";
import { getOrderStatus, formatAgreedDate } from "../utils/orderDisplay";
import { getPlanningActions } from "../mocks/orderPlanning";

function DateProposal({ order, onRespond }) {
  const { proposal } = order;
  if (!proposal) return null;
  const canRespond = getPlanningActions(order).respond;

  function respond(event) {
    event.preventDefault();
    const accepted = event.nativeEvent.submitter?.value === "accept";
    const response = new FormData(event.currentTarget).get("response").trim();
    onRespond({ version: proposal.version, accepted, response });
  }

  return (
    <section className="card order-details planning-panel">
      <h3>Предложение срока</h3>
      <p>{formatAgreedDate(proposal.date)}</p>
      {proposal.reason && <p className="order-comment">{proposal.reason}</p>}
      {proposal.status === "ACCEPTED" && <p>Дата принята.</p>}
      {proposal.status === "REJECTED" && <p>Дата отклонена. Можно дождаться нового предложения.</p>}
      {canRespond && (
        <form className="planning-form" onSubmit={respond}>
          <label>Пояснение при отказе (необязательно)<textarea name="response" rows="2" maxLength="500" /></label>
          <div className="planning-actions">
            <button type="submit" value="reject" className="secondary">Отклонить дату</button>
            <button type="submit" value="accept">Принять дату</button>
          </div>
        </form>
      )}
    </section>
  );
}

function OrderDetailsPage() {
  const { orderId } = useParams();
  const { orders, changePlanning } = useOrders();

  // В api-режиме карточка загружается напрямую по orderId, независимо от списка.
  const [order, setOrder] = useState(null);
  const [loading, setLoading] = useState(isApi);
  const [error, setError] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const seq = useRef(0);

  async function loadOrder() {
    if (!isApi) return;
    const request = ++seq.current;
    setLoading(true);
    setError(null);
    setNotFound(false);
    setOrder(null);
    try {
      const data = await getOrderById(orderId);
      if (request !== seq.current) return;
      setOrder(data);
    } catch (failure) {
      if (request !== seq.current) return;
      if (failure.status === 404) {
        setNotFound(true);
      } else {
        setError(failure.message);
      }
    } finally {
      if (request === seq.current) setLoading(false);
    }
  }

  useEffect(() => {
    if (isApi) loadOrder();
  }, [orderId]);

  // Обновление карточки при возвращении на вкладку.
  useEffect(() => {
    if (!isApi) return;
    function onVisible() {
      if (document.visibilityState === "visible") loadOrder();
    }
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [orderId]);

  // В mock-режиме заказ берём из общего списка, как раньше.
  const current = isApi ? order : orders.find((item) => String(item.id) === orderId);
  const isLoading = isApi && loading;
  const hasError = isApi && error != null && !loading;
  const isNotFound = isApi ? (notFound && !loading) : !current;

  return (
    <div className="order-page">
      <Link to="/orders" className="back-link">← Назад к заказам</Link>

      {isLoading && <p>Загрузка заказа…</p>}

      {hasError && (
        <div role="alert">
          <p className="error">Не удалось загрузить заказ: {error}</p>
          <button type="button" className="outline-btn" onClick={loadOrder}>Повторить</button>
        </div>
      )}

      {isNotFound && !isLoading && !hasError && <h2>Заказ не найден</h2>}

      {current && (
        <>
          <div className="page-header"><h2>Заказ № {current.id}</h2></div>
          <div className="card order-details">
            <dl className="order-properties">
              <div>
                <dt>Статус</dt>
                <dd><span className={`badge status-${current.status.toLowerCase()}`}>
                  {getOrderStatus(current)}
                </span></dd>
              </div>
              <div>
                <dt>Согласованная дата</dt>
                <dd>{formatAgreedDate(current.agreedDate)}</dd>
              </div>
            </dl>
            <h3>Состав заказа</h3>
            <div className="table-wrap">
              <table>
                <thead><tr><th>Изделие</th><th>Количество</th></tr></thead>
                <tbody>
                  {current.items.map((item) => (
                    <tr key={item.id}><td>{item.productTitle}</td><td>{item.quantity} шт.</td></tr>
                  ))}
                </tbody>
              </table>
            </div>
            <h3>Комментарий</h3>
            <p className="order-comment">{current.comment || "Не указан"}</p>
          </div>
          <DateProposal key={current.proposal?.version} order={current}
            onRespond={(data) => changePlanning(current.id, "respond", data)} />
        </>
      )}
    </div>
  );
}

export default OrderDetailsPage;
