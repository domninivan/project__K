// Java persists the exact request and key before sending it to Go.
export function recalculationCommand(order, previousPlanId, pending) {
  const signature = JSON.stringify({ previousPlanId });
  if (["UNKNOWN", "CALCULATING"].includes(order?.calculationState) &&
      order.recalculationPreviousPlanId === previousPlanId && order.recalculationCommandId) {
    return { signature, commandId: order.recalculationCommandId };
  }
  if (pending?.signature === signature) return pending;
  return { signature, commandId: crypto.randomUUID() };
}
