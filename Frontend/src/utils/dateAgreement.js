const editableStatuses = ["NEW", "READY_FOR_PLANNING"];

function isEditable(order) {
  return editableStatuses.includes(order.status) &&
    (order.cancellationState == null || order.cancellationState === "NONE");
}

export function plannerCommands(order, plan) {
  if (!order || !isEditable(order)) return { calculate: false, propose: false, accept: false };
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
  const draft = isEditable(order) && order.planId != null && order.planId === order.proposalPlanId &&
    order.planStatus === "PROPOSED" && order.calculationState === "LINKED";
  return {
    respond: draft && order.proposalStatus === "PENDING",
    retryRejection: draft && order.proposalStatus === "REJECTED",
  };
}

export function agreementError(error) {
  if (error.status === 409) return `Состояние заказа или плана изменилось. ${error.message}`;
  return error.message;
}
