// Централизованный выбор режима данных.
//
// VITE_DATA_MODE:
//   "mock" — явно включённая демонстрация на данных из памяти;
//   иначе  — данные загружаются из Java backend через HTTP-клиент.
//
// Без .env фронтенд работает с Java API.

const mode = (import.meta.env.VITE_DATA_MODE || "api").trim().toLowerCase();

export const isMock = mode === "mock";
export const isApi = !isMock;
export const dataMode = isMock ? "mock" : "api";
