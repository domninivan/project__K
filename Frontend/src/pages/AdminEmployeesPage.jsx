import { useEffect, useRef, useState } from "react";
import { createAdminUser, listAdminUsers } from "../api/adminUsersApi";
import { normalizeFieldErrors } from "../utils/productData";
import EmployeeEditor from "./_stubs/EmployeeEditor";
import EmployeesTable from "./_stubs/EmployeesTable";

function emptyEmployee() {
  return {
    fullName: "",
    username: "",
    password: "",
    role: "MANAGER",
  };
}

export default function AdminEmployeesPage() {
  const [employees, setEmployees] = useState([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState(null);
  const [form, setForm] = useState(() => emptyEmployee());
  const [fieldErrors, setFieldErrors] = useState({});
  const [busy, setBusy] = useState(false);
  const [submitError, setSubmitError] = useState(null);
  const [success, setSuccess] = useState(null);
  const requestSeq = useRef(0);

  async function loadEmployees() {
    const request = ++requestSeq.current;
    setLoading(true);
    setLoadError(null);
    try {
      const data = await listAdminUsers();
      if (request !== requestSeq.current) return;
      setEmployees(Array.isArray(data) ? data : []);
    } catch (failure) {
      if (request !== requestSeq.current) return;
      setLoadError(`Не удалось загрузить сотрудников: ${failure.message}`);
    } finally {
      if (request === requestSeq.current) setLoading(false);
    }
  }

  useEffect(() => {
    loadEmployees();
  }, []);

  async function handleCreate(value) {
    if (busy) return;

    setBusy(true);
    setSubmitError(null);
    setFieldErrors({});
    setSuccess(null);
    try {
      const created = await createAdminUser(value);
      setEmployees((previous) => [
        created,
        ...previous.filter((employee) => employee.id !== created.id),
      ]);
      setForm(emptyEmployee());
      setSuccess(`Сотрудник «${created.fullName}» создан.`);
    } catch (failure) {
      const nextFieldErrors = normalizeFieldErrors(failure.fieldErrors);
      if (
        failure.code === "USERNAME_TAKEN" ||
        (failure.status === 409 && !nextFieldErrors.username)
      ) {
        nextFieldErrors.username = failure.message || "Логин уже занят";
      }
      setFieldErrors(nextFieldErrors);
      setSubmitError(failure.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="order-page">
      <div className="page-header">
        <div>
          <h2>Сотрудники</h2>
          <p>Учётные записи менеджеров, планировщиков и администраторов.</p>
        </div>
        <button
          type="button"
          className="outline-btn"
          disabled={loading}
          onClick={loadEmployees}
        >
          Обновить
        </button>
      </div>

      {success && (
        <p className="flash-success" role="status">
          {success}
        </p>
      )}
      {submitError && (
        <p className="error" role="alert">
          {submitError}
        </p>
      )}

      <EmployeeEditor
        value={form}
        fieldErrors={fieldErrors}
        busy={busy}
        onChange={(nextForm) => {
          setForm(nextForm);
          setSuccess(null);
        }}
        onSubmit={handleCreate}
      />

      <div className="section-heading">
        <h3>Список сотрудников</h3>
      </div>
      <EmployeesTable
        employees={employees}
        loading={loading}
        error={loadError}
        onRetry={loadEmployees}
      />
    </div>
  );
}
