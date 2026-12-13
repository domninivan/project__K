const editableStatuses = ["NEW", "READY_FOR_PLANNING"];

function isEditable(order) {
  return editableStatuses.includes(order.status) &&
    (order.cancellationState == null || order.cancellationState === "NONE");
}

// INVALIDATED — терминальный статус: accept/propose по старому сроку
// запрещены, доступен только пересчёт (его признак canRecalculate).
function isPlanInvalidated(order, plan) {
  return order?.planStatus === "INVALIDATED" || plan?.status === "INVALIDATED";
}

export function plannerCommands(order, plan) {
  if (!order || !isEditable(order)) return { calculate: false, propose: false, accept: false };
  if (isPlanInvalidated(order, plan)) {
    return { calculate: false, propose: false, accept: false };
  }
  const draft = plan?.planId != null && plan.planId === order.planId &&
    plan.status === "PROPOSED" && order.planStatus === "PROPOSED" &&
    order.calculationState === "LINKED";
  const matchingProposal = order.proposalPlanId === order.planId;
  return {
    calculate: order.canCalculate === true,
    propose: draft && Boolean(plan.plannedFinishAt) && order.proposalStatus !== "PENDING" &&
      (order.proposalStatus === "NONE" || (order.proposalStatus === "REJECTED" && !matchingProposal)),
    accept: draft && matchingProposal && order.proposalStatus === "ACCEPTED" &&
      Boolean(order.agreedDate) && order.agreedDate === order.proposedDate,
  };
}

export function clientCommands(order) {
  if (!order || isPlanInvalidated(order)) {
    return { respond: false, retryRejection: false };
  }
  const draft = isEditable(order) && order.planId != null && order.planId === order.proposalPlanId &&
    order.planStatus === "PROPOSED" && order.calculationState === "LINKED";
  return {
    respond: draft && order.proposalStatus === "PENDING",
    retryRejection: draft && order.proposalStatus === "REJECTED",
  };
}

export function agreementError(error) {
  const code = error?.code;
  if (code === "VERSION_CONFLICT") {
    return "Версия плана устарела. Карточка перечитана, повторите действие.";
  }
  if (code === "PLAN_ALREADY_STARTED") {
    return "План уже начал выполняться; действие недоступно.";
  }
  if (code === "ACTIVE_PLANS_AFFECTED") {
    return "Есть действующие планы, затронутые изменением. Сначала устраните последствия.";
  }
  if (code === "IDEMPOTENCY_KEY_REUSED") {
    return "Ключ команды уже использован с другим телом. Сформируйте новую команду.";
  }
  if (error?.status === 409) {
    return `Состояние заказа или плана изменилось. ${error.message}`;
  }
  return error?.message || "Не удалось выполнить действие";
}
