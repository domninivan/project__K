import { Link } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { rolePaths } from "../config/roleRoutes";

// Временная страница для разделов, которые подключаются отдельными задачами
// (#65/#66/#68). Не изображает готовую функциональность и не вызывает API.
export default function SectionPlaceholder({ title, description }) {
  const { role } = useAuth();
  const home = rolePaths[role] ?? "/";

  return (
    <div className="order-page">
      <div className="page-header">
        <div>
          <h2>{title}</h2>
          <p>{description}</p>
        </div>
      </div>
      <div className="card form-card">
        <p className="empty-state">Раздел ещё не подключён к интерфейсу.</p>
        <div className="form-buttons">
          <Link to={home} className="button-link secondary">
            На главную
          </Link>
        </div>
      </div>
    </div>
  );
}
