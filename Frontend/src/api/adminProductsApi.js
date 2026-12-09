import { requestJson } from "./httpClient";

// Список полных карточек изделий, включая архивные.
export async function listAdminProducts() {
  return requestJson("/api/admin/products?includeInactive=true");
}

// Создание изделия. expectedVersion при создании не передаётся.
export async function createProduct(dto) {
  return requestJson("/api/admin/products", {
    method: "POST",
    body: JSON.stringify(dto),
  });
}

// Изменение карточки. dto должен содержать expectedVersion.
export async function updateProduct(id, dto) {
  return requestJson(`/api/admin/products/${encodeURIComponent(id)}`, {
    method: "PUT",
    body: JSON.stringify(dto),
  });
}

// Архивирование изделия с проверкой актуальной версии.
export async function archiveProduct(id, expectedVersion) {
  return requestJson(
    `/api/admin/products/${encodeURIComponent(id)}/archive`,
    {
      method: "POST",
      body: JSON.stringify({ expectedVersion }),
    }
  );
}

// Полная замена маршрута и нормативов изделия.
export async function saveProductRoute(id, { expectedVersion, operations }) {
  return requestJson(
    `/api/admin/products/${encodeURIComponent(id)}/operations`,
    {
      method: "PUT",
      body: JSON.stringify({ expectedVersion, operations }),
    }
  );
}
