import { requestJson } from "./httpClient.js";
import { buildQuery } from "./query.js";

// Общая загрузка оборудования. Параметры:
//   from, to        — RFC3339, границы периода; to исключающая.
//   workCenterId    — id станка или пусто (все станки).
//   operationType   — тип операции или пусто (все типы).
//
// +03:00 в from/to собирается через URLSearchParams (см. query.js), поэтому
// не превращается в пробел. Локальную полночь браузера контейнер не
// использует: смещение задаётся явно.

function periodQuery(params) {
  return buildQuery({
    from: params.from,
    to: params.to,
    workCenterId: params.workCenterId,
    operationType: params.operationType,
  });
}

export function getPlannerWorkCenters({ signal } = {}) {
  return requestJson("/api/planner/work-centers", { signal });
}

export function getEquipmentSchedule(params = {}, { signal } = {}) {
  return requestJson(`/api/planner/schedule${periodQuery(params)}`, { signal });
}

export function getEquipmentUtilization(params = {}, { signal } = {}) {
  return requestJson(`/api/planner/utilization${periodQuery(params)}`, {
    signal,
  });
}

// Детализация выбранного станка по дням. Берёт тот же период, что и общая
// таблица, но без workCenterId в query: id уже в пути.
export function getEquipmentUtilizationDays(id, params = {}, { signal } = {}) {
  return requestJson(
    `/api/planner/work-centers/${encodeURIComponent(id)}/utilization/days${buildQuery({
      from: params.from,
      to: params.to,
      operationType: params.operationType,
    })}`,
    { signal }
  );
}
