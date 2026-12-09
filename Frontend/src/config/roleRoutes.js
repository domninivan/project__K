// Стартовые страницы и допустимые пути для каждой роли.
// Роли приходят из Java в верхнем регистре и нормализуются в AuthContext.
export const rolePaths = {
  manager: "/orders",
  planner: "/planner/orders",
  admin: "/admin/products",
};

const numericId = "\\d+";

const allowedPaths = {
  manager: [
    /^\/orders\/?$/,
    /^\/orders\/new\/?$/,
    new RegExp(`^/orders/${numericId}/?$`),
    /^\/products\/?$/,
    new RegExp(`^/products/${numericId}/?$`),
    /^\/notifications\/?$/,
  ],
  planner: [
    /^\/planner\/orders\/?$/,
    new RegExp(`^/planner/orders/${numericId}/?$`),
    /^\/planner\/equipment-load\/?$/,
  ],
  admin: [
    /^\/admin\/products\/?$/,
    /^\/admin\/products\/new\/?$/,
    new RegExp(`^/admin/products/${numericId}/?$`),
    new RegExp(`^/admin/products/${numericId}/route/?$`),
    /^\/admin\/work-centers\/?$/,
    /^\/admin\/work-centers\/new\/?$/,
    new RegExp(`^/admin/work-centers/${numericId}/?$`),
    new RegExp(`^/admin/work-centers/${numericId}/calendar/?$`),
    /^\/admin\/employees\/?$/,
  ],
};

export function isKnownRole(role) {
  return Boolean(role && rolePaths[role]);
}

// Возвращаем сохранённый адрес только тогда, когда он доступен вошедшей роли.
export function loginDestination(role, from) {
  if (
    typeof from === "string" &&
    allowedPaths[role]?.some((pattern) => pattern.test(from))
  ) {
    return from;
  }
  return rolePaths[role] ?? "/";
}
