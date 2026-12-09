import { useState } from "react";

// Временная заглушка компонента #65 EmployeeEditor.
// Контракт: Frontend/docs/components-contract.md, раздел EmployeeEditor.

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
      <span className="error" role="alert">
        {visibleErrors[field]}
      </span>
    );
  }

  return (
    <form className="card form-card" onSubmit={handleSubmit} noValidate>
      <fieldset disabled={busy}>
        <h3>Новый сотрудник</h3>
        <p className="field-hint">
          Пароль передаётся только при создании и не сохраняется интерфейсом.
        </p>
        <div className="form-grid">
          <label>
            ФИО *
            <input
              type="text"
              maxLength="200"
              autoComplete="name"
              value={value.fullName}
              aria-invalid={Boolean(visibleErrors.fullName)}
              onChange={(event) => update("fullName", event.target.value)}
            />
            {renderError("fullName")}
          </label>

          <label>
            Логин *
            <input
              type="text"
              maxLength="100"
              autoComplete="username"
              value={value.username}
              aria-invalid={Boolean(visibleErrors.username)}
              onChange={(event) => update("username", event.target.value)}
            />
            {renderError("username")}
          </label>

          <label>
            Пароль *
            <input
              type="password"
              minLength="8"
              maxLength="72"
              autoComplete="new-password"
              value={value.password}
              aria-invalid={Boolean(visibleErrors.password)}
              onChange={(event) => update("password", event.target.value)}
            />
            {renderError("password")}
          </label>

          <label>
            Роль *
            <select
              value={value.role}
              aria-invalid={Boolean(visibleErrors.role)}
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
          <p className="error" role="alert">
            {visibleErrors.form}
          </p>
        )}

        <div className="form-buttons">
          <button type="submit" disabled={busy}>
            {busy ? "Создание…" : "Создать сотрудника"}
          </button>
        </div>
      </fieldset>
    </form>
  );
}
