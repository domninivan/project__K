import { useEffect, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { useOrders } from "../context/OrdersContext";
import { getOrderById, respondToOrderDate } from "../api/ordersApi";
import { isApi } from "../config/dataMode";
import { getOrderStatus, formatAgreedDate } from "../utils/orderDisplay";
import { getPlanningActions } from "../mocks/orderPlanning";
import { agreementError, clientCommands } from "../utils/dateAgreement";
import { formatMoscowDateTime } from "../utils/equipmentFormat";
import ServerDateProposal from "../components/orders/ServerDateProposal";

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

function OrderDetails({ orderId }) {
  const { orders, changePlanning } = useOrders();

  // В api-режиме карточка загружается напрямую по orderId, независимо от списка.
  const [order, setOrder] = useState(null);
  const [loading, setLoading] = useState(isApi);
  const [error, setError] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const seq = useRef(0);
  const submitting = useRef(false);
  const [pending, setPending] = useState(false);
  const [actionError, setActionError] = useState("");

  async function loadOrder() {
    if (!isApi) return;
    const request = ++seq.current;
    setLoading(true);
    setError(null);
    setNotFound(false);
    try {
      const data = await getOrderById(orderId);
      if (request !== seq.current) return;
      setOrder(data);
    } catch (failure) {
      if (request !== seq.current) return;
      if (failure.status === 404) {
        setOrder(null);
        setNotFound(true);
      } else {
        setError(failure.message);
      }
    } finally {
      if (request === seq.current) setLoading(false);
    }
  }

  async function respond(accepted, comment) {
    if (!order || submitting.current || loading || error) return;
    const commands = clientCommands(order);
    if (!commands.respond && !(commands.retryRejection && accepted === false)) return;
    submitting.current = true;
    setPending(true);
    setActionError("");
    try {
      const saved = await respondToOrderDate(orderId, order.proposalPlanId, accepted, comment);
      seq.current += 1;
      setOrder(saved);
      await loadOrder();
    } catch (failure) {
      setActionError(agreementError(failure));
      if (failure.status !== 401) await loadOrder();
    } finally {
      submitting.current = false;
      setPending(false);
    }
  }

  useEffect(() => {
    if (isApi) loadOrder();
  }, [orderId]);

  // Обновление карточки при возвращении на вкладку.
  useEffect(() => {
    if (!isApi) return;
    function onVisible() {
      if (document.visibilityState === "visible" && !submitting.current) loadOrder();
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
      {isApi && actionError && <p className="error" role="alert">{actionError}</p>}

      {current && !isNotFound && (
        <>
          <div className="page-header"><h2>Заказ № {current.id}</h2></div>
          {isApi && (
            <button type="button" className="outline-btn" disabled={loading || pending} onClick={loadOrder}>
              Обновить карточку
            </button>
          )}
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
              <div>
                <dt>Менеджер</dt>
                <dd>{current.managerName || "Не указан"}</dd>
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

            <h3>Заказчик</h3>
            <dl className="order-properties">
              <div>
                <dt>Организация</dt>
                <dd>{current.customer?.customerName || "Не указан"}</dd>
              </div>
              <div>
                <dt>Контактное лицо</dt>
                <dd>{current.customer?.contactPerson || "Не указано"}</dd>
              </div>
              <div>
                <dt>Телефон</dt>
                <dd>{current.customer?.phone || "Не указан"}</dd>
              </div>
              <div>
                <dt>Email</dt>
                <dd>{current.customer?.email || "Не указан"}</dd>
              </div>
            </dl>
          </div>

          {isApi && current.planStatus === "INVALIDATED" && (
            <section className="card order-details" role="alert">
              <h3>План недействителен</h3>
              <p>
                {current.planInvalidationReason ||
                  "Причина не указана сервером."}
              </p>
              <p>
                Прежний срок:{" "}
                {formatMoscowDateTime(
                  current.plannedFinishAt ?? current.plan?.plannedFinishAt
                )}{" "}
                <span className="badge status-archive">устарел</span>
              </p>
              <p>
                Новый срок:{" "}
                {current.newPlannedFinishAt
                  ? formatMoscowDateTime(current.newPlannedFinishAt)
                  : "Новый срок ещё не рассчитан."}
              </p>
              {current.planInvalidatedAt && (
                <p className="field-hint">
                  Недействителен с{" "}
                  {formatMoscowDateTime(current.planInvalidatedAt)}
                </p>
              )}
            </section>
          )}

          {isApi && current.requiresDateReagreement && (
            <p className="error" role="alert">
              Требуется повторное согласование срока: прежнее согласие не
              относится к новому плану.
            </p>
          )}

          {isApi ? (
            <>
              <ServerDateProposal order={current}>
                {clientCommands(current).respond && (
                  <form className="planning-form" key={current.proposalPlanId} onSubmit={(event) => {
                    event.preventDefault();
                    const decision = event.nativeEvent.submitter?.value;
                    if (decision !== "accept" && decision !== "reject") return;
                    const comment = new FormData(event.currentTarget).get("comment").trim();
                    respond(decision === "accept", comment);
                  }}>
                    <label>Комментарий к ответу (необязательно)<textarea name="comment" rows="2" maxLength={500}
                      disabled={pending} /></label>
                    <div className="planning-actions">
                      <button type="submit" value="accept" disabled={pending || loading || !!error}>Принять дату</button>
                      <button type="submit" value="reject" className="secondary" disabled={pending || loading || !!error}>Отклонить дату</button>
                    </div>
                  </form>
                )}
                {clientCommands(current).retryRejection && (
                  <button type="button" disabled={pending || loading || !!error}
                    onClick={() => respond(false, current.clientResponse ?? "")}>Повторить отклонение плана</button>
                )}
              </ServerDateProposal>
              {pending && <p role="status">Отправляем ответ…</p>}
            </>
          ) : (
            <DateProposal key={current.proposal?.version} order={current}
              onRespond={(data) => changePlanning(current.id, "respond", data)} />
          )}
        </>
      )}
    </div>
  );
}

export default function OrderDetailsPage() {
  const { orderId } = useParams();
  return <OrderDetails key={orderId} orderId={orderId} />;
}
