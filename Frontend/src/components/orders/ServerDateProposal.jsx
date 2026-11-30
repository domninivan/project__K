import { formatAgreedDate } from "../../utils/orderDisplay";

const labels = {
  PENDING: "Ожидает ответа клиента",
  ACCEPTED: "Клиент принял дату",
  REJECTED: "Клиент отклонил дату",
};

export default function ServerDateProposal({ order, children }) {
  if (!labels[order.proposalStatus]) return null;
  return (
    <section className="card order-details planning-panel">
      <h3>Предложение срока</h3>
      <p>Дата: {formatAgreedDate(order.proposedDate)} · План № {order.proposalPlanId}</p>
      <p>{labels[order.proposalStatus]}</p>
      {order.proposalComment && <p className="order-comment">Комментарий планировщика: {order.proposalComment}</p>}
      {order.clientResponse && <p className="order-comment">Ответ клиента: {order.clientResponse}</p>}
      {children}
    </section>
  );
}
