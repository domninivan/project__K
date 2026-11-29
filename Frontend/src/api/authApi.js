import { requestJson } from "./httpClient";

// Выполняет вход и возвращает { accessToken, tokenType, expiresIn }.
// Запрос идёт без старого токена (httpClient не добавляет Authorization).
export async function login(username, password) {
  return requestJson("/api/auth/login", {
    method: "POST",
    body: JSON.stringify({ username, password }),
  });
}

// Возвращает текущего пользователя: { id, fullName, role }.
export async function getMe() {
  return requestJson("/api/me");
}
