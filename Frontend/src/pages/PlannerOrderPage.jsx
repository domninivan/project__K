import { isApi } from "../config/dataMode";
import { useEffect, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { useOrders } from "../context/OrdersContext";
import { getPlanningActions } from "../mocks/orderPlanning";
import { formatAgreedDate, getOrderStatus } from "../utils/orderDisplay";
import { flattenPlan, formatForecastDate } from "../utils/planDisplay";
import { formatPlanDateTime } from "../utils/planTimeline";
import { getOrderById } from "../api/ordersApi";
import { calculatePlan as apiCalculatePlan, getOrderPlan } from "../api/planningApi";
import PlanGantt from "../components/orders/PlanGantt";

const planStatusNames = {
  PROPOSED: "Черновик",
  ACCEPTED: "Утверждён",
  REJECTED: "Отклонён",
  CANCELLED: "Отменён",
};

function formatDueDate(date) {
  if (!date) return "—";
  const [year, month, day] = date.split("-");
  return `${day}.${month}.${year}`;
}

// ---- Mock-режим: прежняя логика демо (без HTTP) ----
function MockPlannerOrderPage({ orderId }) {
  const { orders, changePlanning, calculatePlan } = useOrders();
  const [historyVersion, setHistoryVersion] = useState("");
  const [calculating, setCalculating] = useState(false);
  const [error, setError] = useState("");
  const order = orders.find((item) => String(item.id) === orderId);

  if (!order) {
    return <div className="order-page"><Link to="/planner/orders">Назад к заказам</Link><h2>Заказ не найден</h2></div>;
  }

  const { plan, proposal } = order;
  const history = order.planHistory ?? [];
  const selectedPlan = history.find((item) => String(item.version) === historyVersion) ?? plan;
  const actions = getPlanningActions(order);

  async function calculate() {
    setError("");
    setCalculating(true);
    try {
      await calculatePlan(order.id);
      setHistoryVersion("");
    } catch (failure) {
      setError(failure.message);
    } finally {
      setCalculating(false);
    }
  }

  function proposeDate(event) {
    event.preventDefault();
    const reason = new FormData(event.currentTarget).get("reason").trim();
    changePlanning(order.id, "propose", { version: plan.version, reason });
  }

  return (
    <div className="order-page">
      <Link to="/planner/orders" className="back-link">← Назад к заказам</Link>
      <div className="page-header"><h2>Заказ № {order.id}</h2></div>
      <section className="card order-details">
        <p>Клиент: {order.customerName || "Тестовый клиент"}</p>
        <p>Статус: {getOrderStatus(order)}</p>
        <p>Первоначально согласованная дата: {formatAgreedDate(order.originalAgreedDate)}</p>
        <p>Согласованная дата: {formatAgreedDate(order.agreedDate)}</p>
        <h3>Состав заказа</h3>
        <ul>
          {order.items.map((item) => <li key={item.id}>{item.productTitle} — {item.quantity} шт.</li>)}
        </ul>
        <h3>Комментарий к заказу</h3>
        <p className="order-comment">{order.comment || "Не указан"}</p>
      </section>
      <section className="card order-details planning-panel">
        <h3>Производственный план</h3>
        {!plan && <p>План ещё не рассчитан.</p>}
        {selectedPlan && (
          <>
            {history.length > 0 && (
              <label>Версия плана <select value={historyVersion} onChange={(event) => setHistoryVersion(event.target.value)}>
                <option value="">{plan.status === "ACCEPTED" ? "Действующий" : "Черновик"} · версия {plan.version}</option>
                {history.map((item) => <option key={item.version} value={item.version}>История · версия {item.version}</option>)}
              </select></label>
            )}
            <p>{historyVersion ? "История" : plan.status === "ACCEPTED" ? "Действующий план" : plan.status === "REJECTED" ? "Отклонённый план" : "Черновик"} · версия {selectedPlan.version} · Прогноз завершения: {formatAgreedDate(selectedPlan.finishDate)}</p>
            <div className="table-wrap">
              <table>
                  <thead><tr><th>Изделие</th><th>Операция</th><th>Станок</th><th>Начало (МСК)</th><th>Окончание (МСК)</th><th>Количество</th></tr></thead>
                <tbody>
                  {selectedPlan.operations.map((operation) => (
                    <tr key={operation.id}>
                      <td>{operation.productTitle}</td><td>{operation.name}</td><td>{operation.machine}</td>
                        <td>{formatPlanDateTime(operation.startAt)}</td>
                        <td>{formatPlanDateTime(operation.finishAt)}</td><td>{operation.quantity} шт.</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <PlanGantt plan={selectedPlan} />
          </>
        )}
        {proposal?.status === "PENDING" && <p>Ожидаем ответа клиента.</p>}
        {proposal?.status === "REJECTED" && (
          <p>Клиент отклонил дату {formatAgreedDate(proposal.date)}.
            {proposal.response && <> Причина: {proposal.response}</>}
          </p>
        )}
        {actions.approve && <p>Клиент согласовал дату. План можно утвердить.</p>}
        {plan?.status === "ACCEPTED" && <p>План утверждён.</p>}
        {actions.calculate && (
          <button type="button" disabled={calculating} onClick={calculate}>
            {calculating ? "Расчёт…" : plan ? "Пересчитать план" : "Рассчитать план"}
          </button>
        )}
        {error && <p className="error" role="alert">{error}</p>}
        {!historyVersion && actions.propose && (
          <form className="planning-form" key={plan.version} onSubmit={proposeDate}>
            <p>Предлагаемая дата: {formatAgreedDate(plan.finishDate)}</p>
            <label>Комментарий к предложению<textarea name="reason" rows="2" maxLength="500" /></label>
            <button type="submit">Предложить срок клиенту</button>
          </form>
        )}
        {!historyVersion && actions.approve && (
          <button type="button" onClick={() => changePlanning(order.id, "approve", { version: plan.version })}>
            Утвердить план
          </button>
        )}
      </section>
    </div>
  );
}

// ---- Api-режим: реальный расчёт и отображение плана ----
function ApiPlannerOrderPage({ orderId }) {
  const [order, setOrder] = useState(null);
  const [plan, setPlan] = useState(null);
  const [loading, setLoading] = useState(true);
  const [orderError, setOrderError] = useState(null);
  const [planError, setPlanError] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [calculating, setCalculating] = useState(false);
  const [actionError, setActionError] = useState(null);
  const seq = useRef(0);
  const calculatingRef = useRef(false);

  async function load() {
    const request = ++seq.current;
    setLoading(true);
    setOrderError(null);
    setPlanError(null);
    setNotFound(false);
    try {
      const [orderResult, planResult] = await Promise.allSettled([
        getOrderById(orderId),
        getOrderPlan(orderId),
      ]);
      if (request !== seq.current) return;
      if (orderResult.status === "fulfilled") {
        setOrder(orderResult.value);
      } else if (orderResult.reason?.status === 404) {
        setNotFound(true);
      } else {
        setOrderError(orderResult.reason?.message);
      }
      if (planResult.status === "fulfilled") {
        setPlan(planResult.value);
      } else if (planResult.reason?.status === 404) {
        setPlan(null); // плана ещё нет
      } else {
        setPlanError(planResult.reason?.message);
      }
    } finally {
      if (request === seq.current) setLoading(false);
    }
  }

  useEffect(() => {
    load();
  }, [orderId]);

  useEffect(() => {
    function onVisible() {
      if (document.visibilityState === "visible") load();
    }
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [orderId]);

  async function calculate() {
    if (calculatingRef.current) return;
    calculatingRef.current = true;
    setCalculating(true);
    setActionError(null);
    try {
      await apiCalculatePlan(orderId);
      await load();
    } catch (failure) {
      setActionError(failure.message);
    } finally {
      calculatingRef.current = false;
      setCalculating(false);
    }
  }

  const display = plan ? flattenPlan(plan, order) : null;

  return (
    <div className="order-page">
      <Link to="/planner/orders" className="back-link">← Назад к заказам</Link>

      {loading && <p>Загрузка…</p>}

      {!loading && notFound && <h2>Заказ не найден</h2>}

      {!loading && !notFound && orderError && (
        <div role="alert">
          <p className="error">Не удалось загрузить заказ: {orderError}</p>
          <button type="button" className="outline-btn" onClick={load}>Повторить</button>
        </div>
      )}

      {!loading && !notFound && !orderError && order && (
        <>
          <div className="page-header"><h2>Заказ № {order.id}</h2></div>

          <section className="card order-details">
            <p>Клиент: {order.clientName || "Клиент не назначен"}</p>
            <p>Статус: {getOrderStatus(order)}</p>
            <p>Желаемая дата: {formatDueDate(order.dueDate)}</p>
            <p>Согласованная дата: {formatAgreedDate(order.agreedDate)}</p>
            <h3>Состав заказа</h3>
            <ul>
              {order.items.map((item) => <li key={item.id}>{item.productTitle} — {item.quantity} шт.</li>)}
            </ul>
            <h3>Комментарий к заказу</h3>
            <p className="order-comment">{order.comment || "Не указан"}</p>
          </section>

          <section className="card order-details planning-panel">
            <h3>Производственный план</h3>

            {planError && (
              <div role="alert">
                <p className="error">Не удалось загрузить план: {planError}</p>
                <button type="button" className="outline-btn" onClick={load}>Повторить</button>
              </div>
            )}

            {!planError && !plan && <p>План ещё не рассчитан.</p>}

            {display && (
              <>
                <p>
                  {planStatusNames[plan.status] ?? plan.status} · Прогноз завершения: {formatForecastDate(plan.plannedFinishAt)}
                  {plan.onTime === true && " · в срок"}
                  {plan.onTime === false && " · с опозданием"}
                </p>
                <div className="table-wrap">
                  <table>
                      <thead><tr><th>Изделие</th><th>Операция</th><th>Станок</th><th>Начало (МСК)</th><th>Окончание (МСК)</th></tr></thead>
                    <tbody>
                      {display.operations.map((operation) => (
                        <tr key={operation.id}>
                          <td>{operation.productTitle}</td>
                          <td>{operation.name}</td>
                          <td>{operation.machine}</td>
                            <td>{formatPlanDateTime(operation.startAt)}</td>
                            <td>{formatPlanDateTime(operation.finishAt)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
                <PlanGantt plan={display} />
              </>
            )}

            <button type="button" disabled={calculating} onClick={calculate}>
              {calculating ? "Расчёт…" : plan ? "Пересчитать план" : "Рассчитать план"}
            </button>
            {actionError && <p className="error" role="alert">{actionError}</p>}
          </section>
        </>
      )}
    </div>
  );
}

export default function PlannerOrderPage() {
  const { orderId } = useParams();
  if (isApi) {
    return <ApiPlannerOrderPage orderId={orderId} />;
  }
  return <MockPlannerOrderPage orderId={orderId} />;
}
