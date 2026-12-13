import { useId, useState } from "react";
import styles from "./Admin.module.css";

const ROLES = ["MANAGER", "PLANNER", "ADMIN"];
const ROLE_LABELS = {
  MANAGER: "Менеджер",
  PLANNER: "Планировщик",
  ADMIN: "Администратор",
};

function validateEmployee(value) {
  const errors = {};
  const fullName = value.fullName.trim();
  const username = value.username.trim();

  if (!fullName) {
    errors.fullName = "Укажите ФИО";
  } else if (fullName.length > 200) {
    errors.fullName = "ФИО не должно быть длиннее 200 символов";
  }

  if (!username) {
    errors.username = "Укажите логин";
  } else if (username.length > 100) {
    errors.username = "Логин не должен быть длиннее 100 символов";
  } else if (/\s/.test(username)) {
    errors.username = "Логин не должен содержать пробелы";
  }

  if (!value.password || !value.password.trim()) {
    errors.password = "Укажите пароль";
  } else if (value.password.length < 8) {
    errors.password = "Пароль должен содержать не менее 8 символов";
  } else if (value.password.length > 72) {
    errors.password = "Пароль не должен быть длиннее 72 символов";
  }

  if (!ROLES.includes(value.role)) {
    errors.role = "Выберите роль";
  }

  return errors;
}

export default function EmployeeEditor({
  value,
  fieldErrors = {},
  busy,
  onChange,
  onSubmit,
}) {
  const errorPrefix = useId();
  const [localErrors, setLocalErrors] = useState({});
  const visibleErrors = { ...fieldErrors, ...localErrors };

  function update(field, nextValue) {
    onChange({ ...value, [field]: nextValue });
    setLocalErrors((previous) => {
      if (!previous[field]) return previous;
      const next = { ...previous };
      delete next[field];
      return next;
    });
  }

  function handleSubmit(event) {
    event.preventDefault();
    if (busy) return;

    const errors = validateEmployee(value);
    setLocalErrors(errors);
    if (Object.keys(errors).length > 0) return;

    onSubmit({
      fullName: value.fullName.trim(),
      username: value.username.trim(),
      password: value.password,
      role: value.role,
    });
  }

  function renderError(field) {
    if (!visibleErrors[field]) return null;
    return (
      <span id={`${errorPrefix}-${field}`} className={styles.error} role="alert">
        {visibleErrors[field]}
      </span>
    );
  }

  return (
    <form className={styles.editor} onSubmit={handleSubmit} noValidate>
      <fieldset disabled={busy}>
        <h3>Новый сотрудник</h3>
        <p className={styles.hint}>
          Пароль передаётся только при создании и не сохраняется интерфейсом.
        </p>
        <div className={styles.grid}>
          <label>
            <span id={`${errorPrefix}-fullName-label`}>ФИО *</span>
            <input aria-labelledby={`${errorPrefix}-fullName-label`}
              type="text"
              maxLength="200"
              autoComplete="name"
              value={value.fullName}
              aria-invalid={Boolean(visibleErrors.fullName)}
              aria-describedby={visibleErrors.fullName ? `${errorPrefix}-fullName` : undefined}
              onChange={(event) => update("fullName", event.target.value)}
            />
            {renderError("fullName")}
          </label>

          <label>
            <span id={`${errorPrefix}-username-label`}>Логин *</span>
            <input aria-labelledby={`${errorPrefix}-username-label`}
              type="text"
              maxLength="100"
              autoComplete="username"
              value={value.username}
              aria-invalid={Boolean(visibleErrors.username)}
              aria-describedby={visibleErrors.username ? `${errorPrefix}-username` : undefined}
              onChange={(event) => update("username", event.target.value)}
            />
            {renderError("username")}
          </label>

          <label>
            <span id={`${errorPrefix}-password-label`}>Пароль *</span>
            <input aria-labelledby={`${errorPrefix}-password-label`}
              type="password"
              minLength="8"
              maxLength="72"
              autoComplete="new-password"
              value={value.password}
              aria-invalid={Boolean(visibleErrors.password)}
              aria-describedby={visibleErrors.password ? `${errorPrefix}-password` : undefined}
              onChange={(event) => update("password", event.target.value)}
            />
            {renderError("password")}
          </label>

          <label>
            <span id={`${errorPrefix}-role-label`}>Роль *</span>
            <select aria-labelledby={`${errorPrefix}-role-label`}
              value={value.role}
              aria-invalid={Boolean(visibleErrors.role)}
              aria-describedby={visibleErrors.role ? `${errorPrefix}-role` : undefined}
              onChange={(event) => update("role", event.target.value)}
            >
              {ROLES.map((role) => (
                <option key={role} value={role}>
                  {ROLE_LABELS[role]}
                </option>
              ))}
            </select>
            {renderError("role")}
          </label>
        </div>

        {visibleErrors.form && (
          <p className={styles.error} role="alert">
            {visibleErrors.form}
          </p>
        )}

        <div className={styles.actions}>
          <button type="submit" disabled={busy}>
            {busy ? "Создание…" : "Создать сотрудника"}
          </button>
        </div>
      </fieldset>
    </form>
  );
}
