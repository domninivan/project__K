import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
} from "react";
import { orders as initialOrders, products } from "../mocks/mockData";
import { createMockPlan, getPlanningActions, updatePlanning } from "../mocks/orderPlanning";

import { isApi } from "../config/dataMode";
import { getOrders, createOrder as createApiOrder } from "../api/ordersApi";
import { useAuth } from "./AuthContext";

const OrdersContext = createContext(null);

export function OrdersProvider({ children }) {
  const { status, user } = useAuth();

  const [orders, setOrders] = useState(() => (isApi ? [] : initialOrders).map((order) => ({
    ...order,
    customer: order.customer ? { ...order.customer } : null,
    items: order.items.map((item) => ({ ...item })),
  })));
  const nextOrderId = useRef(Math.max(0, ...initialOrders.map((o) => o.id)) + 1);
  const nextItemId = useRef(Math.max(0, ...initialOrders.flatMap((o) => o.items.map((i) => i.id))) + 1);
  const loadSeq = useRef(0);

  const [loading, setLoading] = useState(isApi);
  const [error, setError] = useState(null);

  // Стабильная ссылка: страницы используют loadOrders в useEffect, чтобы
  // обновлять список при возвращении с карточки, а не только по visibilitychange.
  const loadOrders = useCallback(async () => {
    if (!isApi) return;
    // Каждый запрос получает номер; применяем ответ, только если он последний,
    // чтобы запоздалый ответ старого пользователя или запроса не перезаписал данные.
    const seq = ++loadSeq.current;
    setLoading(true);
    setError(null);
    try {
      const data = await getOrders();
      if (seq !== loadSeq.current) return;
      setOrders(data);
    } catch (failure) {
      if (seq !== loadSeq.current) return;
      setError(failure.message);
    } finally {
      if (seq === loadSeq.current) setLoading(false);
    }
  }, []);

  // Очищает заказы/планы и ошибки. Используется при выходе, смене аккаунта
  // и 401 — чтобы не показывать данные предыдущего пользователя.
  function reset() {
    loadSeq.current++; // аннулируем выполняющийся запрос
    setOrders([]);
    setError(null);
    setLoading(false);
  }

  // Заказы загружаются только после входа. При выходе или смене пользователя
  // состояние сбрасывается, а после входа — загружается заново.
  useEffect(() => {
    if (!isApi) return;
    if (status === "authenticated") {
      loadOrders();
    } else {
      reset();
    }
  }, [status, user?.id]);

  async function createOrder(payload) {
    if (isApi) {
      const order = await createApiOrder(payload);
      setOrders((previous) => [order, ...previous]);
      return order;
    }
    const items = payload.items.map((item) => {
      const product = products.find((p) => p.id === item.productId);
      if (!product) throw new Error("Изделие отсутствует в справочнике");
      return { id: nextItemId.current++, productId: product.id,
        productTitle: product.title, quantity: item.quantity };
    });
    const order = {
      id: nextOrderId.current++, agreedDate: null, dueDate: payload.dueDate, comment: payload.comment,
      customer: payload.customer ? { ...payload.customer } : null,
      managerName: user?.fullName || "Демо-менеджер",
      status: "NEW", priority: "MEDIUM", createdAt: new Date().toISOString(), items,
    };
    setOrders((previous) => [order, ...previous]);
    return order;
  }

  function changePlanning(orderId, action, data = {}) {
    if (isApi) return;
    setOrders((previous) => previous.map((order) => {
      if (order.id !== orderId) return order;
      return updatePlanning(order, action, data);
    }));
  }

  async function calculatePlan(orderId) {
    if (isApi) throw new Error("Сценарий согласования доступен только в демонстрационном режиме.");
    const order = orders.find((item) => item.id === orderId);
    if (!order || !getPlanningActions(order).calculate) {
      throw new Error("Расчёт сейчас недоступен. Откройте карточку заказа.");
    }
    if (!order.items.length) throw new Error("В заказе нет изделий для расчёта.");
    changePlanning(orderId, "calculate", { plan: createMockPlan(order) });
  }

  return (
    <OrdersContext.Provider value={{ orders, setOrders, loading, error, loadOrders, reset, createOrder, changePlanning, calculatePlan }}>
      {children}
    </OrdersContext.Provider>
  );
}

export function useOrders() {
  const context = useContext(OrdersContext);
  if (!context) throw new Error("useOrders используется внутри OrdersProvider");
  return context;
}
