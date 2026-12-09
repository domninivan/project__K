import { requestJson } from "./httpClient";

// Список сотрудников. Ответ не содержит пароль или его хеш.
export async function listAdminUsers() {
  return requestJson("/api/admin/users");
}

// Создание сотрудника администратором.
// Пароль передаётся только в теле запроса и не сохраняется приложением.
export async function createAdminUser({ fullName, username, password, role }) {
  return requestJson("/api/admin/users", {
    method: "POST",
    body: JSON.stringify({ fullName, username, password, role }),
  });
}
