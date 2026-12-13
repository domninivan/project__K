import styles from "./Admin.module.css";
const ROLE_LABELS = {
  MANAGER: "Менеджер",
  PLANNER: "Планировщик",
  ADMIN: "Администратор",
  SHOP_MANAGER: "Начальник цеха",
  WORKER: "Работник",
  REPORTING: "Отчётность",
};

export default function EmployeesTable({
  employees,
  loading,
  error,
  onRetry,
}) {
  const rows = Array.isArray(employees) ? employees : [];

  if (loading) return <p className={styles.empty} role="status">Загрузка сотрудников…</p>;

  if (error) {
    return (
      <div className={styles.editor} role="alert">
        <p className={styles.error}>{error}</p>
        <div className={styles.inline}>
          <button type="button" className="outline-btn" onClick={onRetry}>
            Повторить
          </button>
        </div>
      </div>
    );
  }

  if (rows.length === 0) {
    return <p className={styles.empty}>Сотрудников пока нет.</p>;
  }

  return (
    <div className={styles.table} role="region" aria-label="Сотрудники" tabIndex={0}>
      <table>
        <thead>
          <tr>
            <th scope="col">ФИО</th>
            <th scope="col">Логин</th>
            <th scope="col">Роль</th>
            <th scope="col">Состояние</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((employee) => (
            <tr key={employee.id}>

              <td>{employee.fullName}</td>
              <td>{employee.username}</td>
              <td>{ROLE_LABELS[employee.role] ?? employee.role}</td>
              <td>
                {employee.active ? (
                  <span className={styles.active}>Активен</span>
                ) : (
                  <span className={styles.archive}>Неактивен</span>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
