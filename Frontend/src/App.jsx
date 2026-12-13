import {
  BrowserRouter,
  Routes,
  Route,
  Navigate,
  NavLink,
  Link,
  useLocation,
  useNavigate,
} from "react-router-dom";
import ProductsPage from "./pages/ProductsPage";
import ProductDetailsPage from "./pages/ProductDetailsPage";
import CreateOrderPage from "./pages/CreateOrderPage";
import OrdersPage from "./pages/OrdersPage";
import OrderDetailsPage from "./pages/OrderDetailsPage";
import PlannerOrderPage from "./pages/PlannerOrderPage";
import PlannerOrdersPage from "./pages/PlannerOrdersPage";
import LoginPage from "./pages/LoginPage";
import AdminProductsPage from "./pages/AdminProductsPage";
import AdminProductEditPage from "./pages/AdminProductEditPage";
import AdminProductRoutePage from "./pages/AdminProductRoutePage";
import AdminEmployeesPage from "./pages/AdminEmployeesPage";
import AdminWorkCentersPage from "./pages/AdminWorkCentersPage";
import AdminWorkCenterEditPage from "./pages/AdminWorkCenterEditPage";
import AdminCalendarPage from "./pages/AdminCalendarPage";
import NotificationsPage from "./pages/NotificationsPage";
import PlannerEquipmentLoadPage from "./pages/PlannerEquipmentLoadPage";
import "./App.css";
import { OrdersProvider } from "./context/OrdersContext";
import { AuthProvider, useAuth } from "./context/AuthContext";
import { isApi, isMock } from "./config/dataMode";
import { isKnownRole, rolePaths } from "./config/roleRoutes";
import { useUnreadNotificationCount } from "./hooks/useUnreadNotificationCount";

const roleMenus = {
  manager: [
    { to: "/orders", label: "Заказы" },
    { to: "/products", label: "Изделия" },
    { to: "/notifications", label: "Уведомления" },
  ],
  planner: [
    { to: "/planner/orders", label: "Заказы" },
    { to: "/planner/equipment-load", label: "Загрузка оборудования" },
  ],
  admin: [
    { to: "/admin/products", label: "Изделия" },
    { to: "/admin/work-centers", label: "Станки" },
    { to: "/admin/employees", label: "Сотрудники" },
  ],
};

const mockRoleNames = {
  manager: "Менеджер",
  planner: "Планировщик",
  admin: "Администратор",
};

function Header() {
  const { status, role, user, logout, setMockRole } = useAuth();
  const navigate = useNavigate();
  const { count: unreadCount } = useUnreadNotificationCount({
    enabled: isApi && status === "authenticated" && role === "manager",
  });

  function handleLogout() {
    logout();
    navigate("/login");
  }

  const menu = roleMenus[role] ?? [];

  return (
    <header className="header workflow-header">
      <h1>Мастер-план</h1>
      <nav>
        {menu.map((item) => (
          <NavLink key={item.to} to={item.to}>
            {item.label}
            {item.to === "/notifications" && unreadCount > 0 && (
              <span
                className="badge status-new"
                aria-label={`Непрочитанных уведомлений: ${unreadCount}`}
              >
                {" "}
                {unreadCount}
              </span>
            )}
          </NavLink>
        ))}
      </nav>

      {isMock ? (
        // Тестовый переключатель ролей доступен только в mock-режиме.
        <label className="role-picker">
          Тестовая роль
          <select
            value={role}
            onChange={(event) => {
              const next = event.target.value;
              setMockRole(next);
              navigate(rolePaths[next] ?? "/");
            }}
          >
            {Object.entries(mockRoleNames).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </label>
      ) : (
        status === "authenticated" &&
        user && (
          <div className="role-picker">
            <span>{user.fullName}</span>
            <button type="button" className="outline-btn" onClick={handleLogout}>
              Выйти
            </button>
          </div>
        )
      )}
    </header>
  );
}

function SessionUnavailable({ message, onRetry }) {
  return (
    <div className="order-page">
      <div className="page-header">
        <div>
          <h2>Сервер недоступен</h2>
          <p>{message || "Не удалось проверить сессию."}</p>
        </div>
      </div>
      <div className="card form-card">
        <p>
          Сессия не сброшена. Проверьте, запущен ли Java backend, и повторите
          проверку.
        </p>
        <div className="form-buttons">
          <button type="button" onClick={onRetry}>
            Повторить
          </button>
        </div>
      </div>
    </div>
  );
}

function UnknownRoleScreen() {
  const { role, logout } = useAuth();
  const navigate = useNavigate();

  function handleLogout() {
    logout();
    navigate("/login", { replace: true });
  }

  return (
    <div className="order-page">
      <div className="page-header">
        <div>
          <h2>Роль не поддерживается</h2>
          <p>
            Сервер вернул роль «{role || "неизвестная"}», для которой в интерфейсе
            нет маршрутов.
          </p>
        </div>
      </div>
      <div className="card form-card">
        <p>
          Обратитесь к администратору. Автоматическое переназначение роли не
          выполняется.
        </p>
        <div className="form-buttons">
          <button type="button" className="outline-btn" onClick={handleLogout}>
            Выйти
          </button>
        </div>
      </div>
    </div>
  );
}

function Forbidden({ role }) {
  const home = rolePaths[role] ?? "/";

  return (
    <div className="order-page">
      <div className="page-header">
        <div>
          <h2>Нет доступа</h2>
          <p>У вашей роли нет прав на этот раздел.</p>
        </div>
      </div>
      <div className="card form-card">
        <Link to={home} className="button-link">
          Перейти на главную
        </Link>
      </div>
    </div>
  );
}

// Защищает маршрут по роли. В api-режиме до конца проверки сессии показывается
// загрузка, без входа — редирект на /login, при чужой роли — экран запрета.
// В mock-режиме проверка ролей не выполняется (серверных проверок нет).
function RequireRole({ roles, children }) {
  const { status, role, sessionError, retrySession } = useAuth();
  const location = useLocation();

  if (isMock) return children;

  if (status === "loading") {
    return <p className="empty-state">Проверка сессии…</p>;
  }

  if (status === "unavailable") {
    return <SessionUnavailable message={sessionError} onRetry={retrySession} />;
  }

  if (status === "anonymous") {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }

  if (!isKnownRole(role)) {
    return <UnknownRoleScreen />;
  }

  if (!roles.includes(role)) {
    return <Forbidden role={role} />;
  }

  return children;
}

// Стартовая страница зависит от реальной роли.
function RootRedirect() {
  const { status, role, sessionError, retrySession } = useAuth();

  if (isMock) {
    return rolePaths[role] ? (
      <Navigate to={rolePaths[role]} replace />
    ) : (
      <UnknownRoleScreen />
    );
  }

  if (status === "loading") {
    return <p className="empty-state">Проверка сессии…</p>;
  }

  if (status === "unavailable") {
    return <SessionUnavailable message={sessionError} onRetry={retrySession} />;
  }

  if (status === "anonymous") {
    return <Navigate to="/login" replace />;
  }

  if (!isKnownRole(role)) {
    return <UnknownRoleScreen />;
  }

  return <Navigate to={rolePaths[role]} replace />;
}

function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <OrdersProvider>
          <Header />
          <main className="content">
            <Routes>
              <Route path="/" element={<RootRedirect />} />
              <Route path="/login" element={<LoginPage />} />

              <Route path="/orders" element={<RequireRole roles={["manager"]}><OrdersPage /></RequireRole>} />
              <Route path="/orders/new" element={<RequireRole roles={["manager"]}><CreateOrderPage /></RequireRole>} />
              <Route path="/orders/:orderId" element={<RequireRole roles={["manager"]}><OrderDetailsPage /></RequireRole>} />
              <Route path="/products" element={<RequireRole roles={["manager"]}><ProductsPage /></RequireRole>} />
              <Route
                path="/products/:productId"
                element={<RequireRole roles={["manager"]}><ProductDetailsPage /></RequireRole>}
              />
              <Route
                path="/notifications"
                element={<RequireRole roles={["manager"]}><NotificationsPage /></RequireRole>}
              />

              <Route path="/planner/orders" element={<RequireRole roles={["planner"]}><PlannerOrdersPage /></RequireRole>} />
              <Route path="/planner/orders/:orderId" element={<RequireRole roles={["planner"]}><PlannerOrderPage /></RequireRole>} />
              <Route
                path="/planner/equipment-load"
                element={<RequireRole roles={["planner"]}><PlannerEquipmentLoadPage /></RequireRole>}
              />

              <Route
                path="/admin/products"
                element={<RequireRole roles={["admin"]}><AdminProductsPage /></RequireRole>}
              />
              <Route
                path="/admin/products/new"
                element={<RequireRole roles={["admin"]}><AdminProductEditPage /></RequireRole>}
              />
              <Route
                path="/admin/products/:productId"
                element={<RequireRole roles={["admin"]}><AdminProductEditPage /></RequireRole>}
              />
              <Route
                path="/admin/products/:productId/route"
                element={<RequireRole roles={["admin"]}><AdminProductRoutePage /></RequireRole>}
              />
              <Route
                path="/admin/work-centers"
                element={<RequireRole roles={["admin"]}><AdminWorkCentersPage /></RequireRole>}
              />
              <Route
                path="/admin/work-centers/new"
                element={<RequireRole roles={["admin"]}><AdminWorkCenterEditPage /></RequireRole>}
              />
              <Route
                path="/admin/work-centers/:id"
                element={<RequireRole roles={["admin"]}><AdminWorkCenterEditPage /></RequireRole>}
              />
              <Route
                path="/admin/work-centers/:id/calendar"
                element={<RequireRole roles={["admin"]}><AdminCalendarPage /></RequireRole>}
              />
              <Route
                path="/admin/employees"
                element={<RequireRole roles={["admin"]}><AdminEmployeesPage /></RequireRole>}
              />
            </Routes>
          </main>
        </OrdersProvider>
      </AuthProvider>
    </BrowserRouter>
  );
}

export default App;
