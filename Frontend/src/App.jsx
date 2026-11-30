import {
  BrowserRouter,
  Routes,
  Route,
  Navigate,
  NavLink,
  useLocation,
  useNavigate,
} from "react-router-dom";
import ProductsPage from "./pages/ProductsPage";
import CreateOrderPage from "./pages/CreateOrderPage";
import OrdersPage from "./pages/OrdersPage";
import OrderDetailsPage from "./pages/OrderDetailsPage";
import PlannerOrderPage from "./pages/PlannerOrderPage";
import PlannerOrdersPage from "./pages/PlannerOrdersPage";
import LoginPage from "./pages/LoginPage";
import "./App.css";
import { OrdersProvider } from "./context/OrdersContext";
import { AuthProvider, useAuth } from "./context/AuthContext";
import { isMock } from "./config/dataMode";
import { rolePaths } from "./config/roleRoutes";

const roleMenus = {
  client: "Мои заказы",
  planner: "Заказы",
};

function Header() {
  const { status, role, user, logout, setMockRole } = useAuth();
  const navigate = useNavigate();

  function handleLogout() {
    logout();
    navigate("/login");
  }

  const showMenu = role === "client" || role === "planner";

  return (
    <header className="header workflow-header">
      <h1>Мастер-план</h1>
      <nav>
        {showMenu && (
          <>
            <NavLink to={rolePaths[role]}>{roleMenus[role]}</NavLink>
            {role === "client" && <NavLink to="/products">Изделия</NavLink>}
          </>
        )}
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
              navigate(rolePaths[next]);
            }}
          >
            <option value="client">Клиент</option>
            <option value="planner">Планировщик</option>
          </select>
        </label>
      ) : (
        status === "authenticated" && user && (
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

// Защищает маршрут по роли. В api-режиме до конца проверки сессии показывается
// загрузка, без входа — редирект на /login, при чужой роли — на её стартовую страницу.
// В mock-режиме проверка ролей не выполняется (серверных проверок нет).
function RequireRole({ roles, children }) {
  const { status, role } = useAuth();
  const location = useLocation();

  if (isMock) return children;

  if (status === "loading") {
    return <p className="empty-state">Проверка сессии…</p>;
  }

  if (status === "anonymous") {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }

  if (!roles.includes(role)) {
    if (rolePaths[role]) return <Navigate to={rolePaths[role]} replace />;
    // TODO: поведение для ролей вне CLIENT/PLANNER согласовать отдельно.
    return <p className="error">Нет доступа.</p>;
  }

  return children;
}

// Стартовая страница зависит от реальной роли.
function RootRedirect() {
  const { status, role } = useAuth();

  if (isMock) {
    return <Navigate to={rolePaths[role]} replace />;
  }
  if (status === "loading") {
    return <p className="empty-state">Проверка сессии…</p>;
  }
  if (status === "anonymous") {
    return <Navigate to="/login" replace />;
  }
  if (role === "client") return <Navigate to="/orders" replace />;
  if (role === "planner") return <Navigate to="/planner/orders" replace />;

  // TODO: поведение для ролей вне CLIENT/PLANNER согласовать отдельно.
  return <p className="error">Нет доступа.</p>;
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
              <Route path="/orders" element={<RequireRole roles={["client"]}><OrdersPage /></RequireRole>} />
              <Route path="/orders/new" element={<RequireRole roles={["client"]}><CreateOrderPage /></RequireRole>} />
              <Route path="/orders/:orderId" element={<RequireRole roles={["client"]}><OrderDetailsPage /></RequireRole>} />
              <Route path="/planner/orders" element={<RequireRole roles={["planner"]}><PlannerOrdersPage /></RequireRole>} />
              <Route path="/planner/orders/:orderId" element={<RequireRole roles={["planner"]}><PlannerOrderPage /></RequireRole>} />
              <Route path="/products" element={<RequireRole roles={["client"]}><ProductsPage /></RequireRole>} />
            </Routes>
          </main>
        </OrdersProvider>
      </AuthProvider>
    </BrowserRouter>
  );
}

export default App;
