import { requestJson } from "./httpClient.js";
import { buildQuery } from "./query.js";

// Административные методы станков и календаря (issue #68, Java API).
//
// Мутации не повторяются автоматически: commandId генерирует контейнер один
// раз на подготовленную команду и переиспользует его только для того же тела.
// stationId/id — числовые идентификаторы; при сборке URL они кодируются.

export function getWorkCenters({ signal } = {}) {
  return requestJson("/api/admin/work-centers?includeInactive=true", { signal });
}

export function getWorkCenter(id, { signal } = {}) {
  return requestJson(`/api/admin/work-centers/${encodeURIComponent(id)}`, {
    signal,
  });
}

export function createWorkCenter(dto) {
  return requestJson("/api/admin/work-centers", {
    method: "POST",
    body: JSON.stringify(dto),
  });
}

export function updateWorkCenter(id, dto) {
  return requestJson(`/api/admin/work-centers/${encodeURIComponent(id)}`, {
    method: "PUT",
    body: JSON.stringify(dto),
  });
}

export function archiveWorkCenter(id, dto) {
  return requestJson(
    `/api/admin/work-centers/${encodeURIComponent(id)}/archive`,
    {
      method: "POST",
      body: JSON.stringify(dto),
    }
  );
}

// on=YYYY-MM-DD — версия календаря, действующая на выбранную дату.
// Без on Java возвращает текущую действующую версию.
export function getWorkCenterCalendar(id, { on, signal } = {}) {
  return requestJson(
    `/api/admin/work-centers/${encodeURIComponent(id)}/schedule${buildQuery({ on })}`,
    { signal }
  );
}

// Preview обязателен перед применением. Ничего не записывает, возвращает
// { workCenterId, expectedVersion, affectedPlans: [...] }.
export function previewCalendarChange(id, dto, { signal } = {}) {
  return requestJson(
    `/api/admin/work-centers/${encodeURIComponent(id)}/schedule/preview`,
    {
      method: "POST",
      body: JSON.stringify(dto),
      signal,
    }
  );
}

// Применяет календарь. При 409 контейнер показывает код и не повторяет
// запрос автоматически.
export function applyCalendarChange(id, dto) {
  return requestJson(
    `/api/admin/work-centers/${encodeURIComponent(id)}/schedule`,
    {
      method: "PUT",
      body: JSON.stringify(dto),
    }
  );
}
