import { requestJson } from "./httpClient";

// Возвращает массив активных изделий каталога.
export async function getProducts() {
  return requestJson("/api/products");
}

// Возвращает подробную карточку изделия, включая операции и архивные записи.
export async function getProduct(id) {
  return requestJson(`/api/products/${encodeURIComponent(id)}`);
}
