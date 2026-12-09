// Общий HTTP-клиент.
//
// Выполняет fetch по относительному адресу и приводит результат к единому
// формату: разобранные данные (или null) при успехе, либо ошибка с полями
// message, status, code, fieldErrors и details.
//
// Клиент не показывает alert и не выполняет переходы между страницами.
// Повторные POST-запросы не выполняются.
//
// Если в sessionStorage есть токен доступа, он добавляется к запросу как
// Authorization: Bearer … (кроме POST /api/auth/login — вход выполняется без
// старого токена). При ответе 401 защищённого запроса клиент вызывает
// зарегистрированный обработчик (сброс сессии), но продолжает выбрасывать
// ошибку со status, чтобы вызывающий код мог её показать. Ответ 403 не трогает
// сессию и пробрасывается как обычная ошибка.

const CONNECTION_ERROR_MESSAGE =
  "Не удалось связаться с сервером. Проверьте, запущен ли Java backend.";

const TOKEN_STORAGE_KEY = "auth.accessToken";

let onUnauthorized = null;

export function setUnauthorizedHandler(handler) {
  onUnauthorized = handler;
}

export function getToken() {
  return sessionStorage.getItem(TOKEN_STORAGE_KEY);
}

export function setToken(token) {
  if (token) {
    sessionStorage.setItem(TOKEN_STORAGE_KEY, token);
  } else {
    sessionStorage.removeItem(TOKEN_STORAGE_KEY);
  }
}

export function clearToken() {
  sessionStorage.removeItem(TOKEN_STORAGE_KEY);
}

function hasContentType(headers) {
  return Object.keys(headers || {}).some(
    (name) => name.toLowerCase() === "content-type"
  );
}

async function buildHttpError(response) {
  // Общее сообщение, если тело не является JSON или не содержит message.
  let message = `Не удалось выполнить запрос. Код ответа: ${response.status}.`;
  let code = null;
  let fieldErrors = null;
  let details = null;

  const contentType = response.headers.get("content-type") || "";
  if (contentType.includes("application/json")) {
    try {
      const data = await response.json();
      if (data && typeof data.message === "string" && data.message.trim() !== "") {
        message = data.message;
      }
      if (data && typeof data.code === "string" && data.code.trim() !== "") {
        code = data.code;
      }
      if (data && data.fieldErrors && typeof data.fieldErrors === "object") {
        fieldErrors = data.fieldErrors;
      }
      if (data && data.details !== undefined) {
        details = data.details;
      }
    } catch {
      // Оставляем общее сообщение.
    }
  }

  const error = new Error(message);
  error.status = response.status;
  error.code = code;
  error.fieldErrors = fieldErrors;
  error.details = details;
  return error;
}

export async function requestJson(path, options = {}) {
  const headers = { ...(options.headers || {}) };

  // Вход выполняется без старого токена: на POST /api/auth/login заголовок
  // Authorization не добавляем.
  if (path !== "/api/auth/login") {
    const token = getToken();
    if (token) {
      headers["Authorization"] = `Bearer ${token}`;
    }
  }

  // При отправке тела считаем данные JSON и добавляем заголовок,
  // если он не задан явно.
  if (options.body != null && !hasContentType(headers)) {
    headers["Content-Type"] = "application/json";
  }

  let response;
  try {
    response = await fetch(path, { ...options, headers });
  } catch {
    const error = new Error(CONNECTION_ERROR_MESSAGE);
    error.status = null;
    error.code = "NETWORK_ERROR";
    error.fieldErrors = null;
    error.details = null;
    throw error;
  }

  // 401 защищённого запроса — токен больше не действует: сообщаем обработчику
  // о сбросе сессии. 403 остаётся обычной ошибкой: это «нет доступа»,
  // а не «сессия истекла».
  if (response.status === 401 && path !== "/api/auth/login") {
    onUnauthorized?.();
  }

  if (!response.ok) {
    throw await buildHttpError(response);
  }

  const text = await response.text();
  if (text === "") {
    return null;
  }

  return JSON.parse(text);
}
