// Временная заглушка компонента #65 EmployeesTable.
// Контракт: Frontend/docs/components-contract.md, раздел EmployeesTable.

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

  if (loading) return <p className="empty-state">Загрузка сотрудников…</p>;

  if (error) {
    return (
      <div className="card form-card" role="alert">
        <p className="error">{error}</p>
        <div className="inline-actions">
          <button type="button" className="outline-btn" onClick={onRetry}>
            Повторить
          </button>
        </div>
      </div>
    );
  }

  if (rows.length === 0) {
    return <p className="empty-state">Сотрудников пока нет.</p>;
  }

  return (
    <div className="card table-wrap">
      <table>
        <thead>
          <tr>
            <th>ID</th>
            <th>ФИО</th>
            <th>Логин</th>
            <th>Роль</th>
            <th>Состояние</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((employee) => (
            <tr key={employee.id}>
              <td>{employee.id}</td>
              <td>{employee.fullName}</td>
              <td>{employee.username}</td>
              <td>{ROLE_LABELS[employee.role] ?? employee.role}</td>
              <td>
                {employee.active ? (
                  <span className="badge status-planned">Активен</span>
                ) : (
                  <span className="badge">Неактивен</span>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
