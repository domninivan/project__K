// Приёмочный пример в формате ответа Java → Go.
export const testOrder = { items: [{ id: 501, productId: 1, productTitle: "Вал приводной" }] };

export const multidayPlan = {
  plannedFinishAt: "2026-12-02T13:00:00+03:00",
  items: [{
    orderItemId: 501,
    productId: 1,
    quantity: 7,
    operations: [
      {
        scheduledOperationId: 1001, operationId: 10, operationType: "TURNING", workCenterCode: "TURN-001",
        startAt: "2026-11-30T09:00:00+03:00", finishAt: "2026-11-30T17:00:00+03:00",
      },
      {
        scheduledOperationId: 1002, operationId: 10, operationType: "TURNING", workCenterCode: "TURN-001",
        startAt: "2026-12-01T09:00:00+03:00", finishAt: "2026-12-01T17:00:00+03:00",
      },
      {
        scheduledOperationId: 1003, operationId: 10, operationType: "TURNING", workCenterCode: "TURN-001",
        startAt: "2026-12-02T09:00:00+03:00", finishAt: "2026-12-02T13:00:00+03:00",
      },
    ],
  }],
};
