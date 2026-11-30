import { useRef, useState } from "react";
import { Navigate, useLocation } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { loginDestination } from "../config/roleRoutes";

export default function LoginPage() {
  const { login, status, role } = useAuth();
  const location = useLocation();

  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const submitting = useRef(false);

  // Сохранённая страница могла принадлежать другой роли (например, до смены аккаунта).
  const destination = loginDestination(role, location.state?.from);

  // Уже вошли — форму входа показывать не нужно.
  if (status === "authenticated") {
    return <Navigate to={destination} replace />;
  }

  async function handleSubmit(event) {
    event.preventDefault();
    if (submitting.current) return;

    const name = username.trim();
    if (!name || !password) {
      setError("Введите логин и пароль.");
      return;
    }

    submitting.current = true;
    setIsSubmitting(true);
    setError(null);
    try {
      await login(name, password);
    } catch (failure) {
      setError(failure.message);
    } finally {
      submitting.current = false;
      setIsSubmitting(false);
    }
  }

  return (
    <div className="order-page login-page">
      <div className="page-header"><h2>Вход</h2></div>
      <form className="card form-card" onSubmit={handleSubmit} noValidate>
        <fieldset disabled={isSubmitting}>
          <div className="form-fields">
            <label>Логин
              <input type="text" autoComplete="username" value={username}
                onChange={(event) => setUsername(event.target.value)} />
            </label>
            <label>Пароль
              <input type="password" autoComplete="current-password" value={password}
                onChange={(event) => setPassword(event.target.value)} />
            </label>
          </div>
          {error && <p className="error" role="alert">{error}</p>}
          <div className="form-buttons">
            <button type="submit">{isSubmitting ? "Вход…" : "Войти"}</button>
          </div>
        </fieldset>
      </form>
    </div>
  );
}
