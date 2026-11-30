export const rolePaths = {
  client: "/orders",
  planner: "/planner/orders",
};

const allowedPaths = {
  client: [/^\/orders(?:\/(?:new|\d+))?\/?$/, /^\/products\/?$/],
  planner: [/^\/planner\/orders(?:\/\d+)?\/?$/],
};

// Возвращаем сохранённый адрес только тогда, когда он доступен вошедшей роли.
export function loginDestination(role, from) {
  if (typeof from === "string" && allowedPaths[role]?.some((pattern) => pattern.test(from))) {
    return from;
  }
  return rolePaths[role] ?? "/";
}
