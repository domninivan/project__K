const statusNames = {
  NEW: "Новый",
  READY_FOR_PLANNING: "Готов к планированию",
  PLAN_PROPOSED: "План предложен",
  PLANNED: "Запланирован",
  IN_PRODUCTION: "В производстве",
  COMPLETED: "Выполнен",
  CANCELLED: "Отменён",
};

export function getOrderStatus(order) {
  if (["NEW", "READY_FOR_PLANNING"].includes(order.status)) {
    const proposalStatus = order.proposalStatus ?? order.proposal?.status;
    if (proposalStatus === "PENDING") return "Ожидает согласования даты";
    if (proposalStatus === "ACCEPTED") return "Дата согласована, план не утверждён";
    if (proposalStatus === "REJECTED") return "Дата отклонена";
  }
  return statusNames[order.status] ?? "Неизвестное состояние";
}

export function formatAgreedDate(date) {
  if (!date) return "Не согласована";
  const [year, month, day] = date.split("-");
  return `${day}.${month}.${year}`;
}
