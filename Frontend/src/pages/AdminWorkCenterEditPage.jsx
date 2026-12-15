import { useEffect, useRef, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import {
  createWorkCenter,
  getWorkCenter,
  updateWorkCenter,
} from "../api/adminEquipmentApi";
import { normalizeFieldErrors } from "../utils/productData";
import {
  equipmentErrorMessage,
  toAffectedPlans,
  toWorkCenterForm,
} from "../utils/equipmentData";
import WorkCenterEditor from "../components/admin/WorkCenterEditor";
import ActionError from "../components/admin/ActionError";

const EMPTY_FORM = { code: "", title: "", operationTypes: [] };

export default function AdminWorkCenterEditPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const isNew = !id;

  const [form, setForm] = useState(EMPTY_FORM);
  const [version, setVersion] = useState(null);
  const [workCenter, setWorkCenter] = useState(null);
  const [loading, setLoading] = useState(!isNew);
  const [loadError, setLoadError] = useState(null);
  const [fieldErrors, setFieldErrors] = useState({});
  const [busy, setBusy] = useState(false);
  const [submitError, setSubmitError] = useState(null);
  const [needsReload, setNeedsReload] = useState(false);
  const [success, setSuccess] = useState(null);
  const [affectedPlans, setAffectedPlans] = useState([]);

  const requestSeq = useRef(0);
  // commandId хранится вместе с сигнатурой тела: повтор того же тела после
  // потери ответа переиспользует ключ, изменённое тело получает новый.
  const pendingCommand = useRef(null);

  async function load() {
    if (isNew) {
      setForm(EMPTY_FORM);
      setVersion(null);
      setWorkCenter(null);
      setLoading(false);
      return;
    }

    const request = ++requestSeq.current;
    setLoading(true);
    setLoadError(null);
    try {
      const data = await getWorkCenter(id);
      if (request !== requestSeq.current) return;
      setWorkCenter(data);
      setVersion(data.version);
      setForm(toWorkCenterForm(data));
      setFieldErrors({});
      setSubmitError(null);
      setNeedsReload(false);
    } catch (failure) {
      if (request !== requestSeq.current) return;
      setLoadError(
        equipmentErrorMessage(failure, "Не удалось загрузить станок")
      );
    } finally {
      if (request === requestSeq.current) setLoading(false);
    }
  }

  useEffect(() => {
    pendingCommand.current = null;
    setSuccess(null);
    setAffectedPlans([]);
    setSubmitError(null);
    setNeedsReload(false);
    load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  function commandFor(signature) {
    if (pendingCommand.current?.signature === signature) {
      return pendingCommand.current.commandId;
    }
    const commandId = crypto.randomUUID();
    pendingCommand.current = { signature, commandId };
    return commandId;
  }

  async function handleSubmit(value) {
    if (busy) return;
    setBusy(true);
    setSubmitError(null);
    setFieldErrors({});
    setSuccess(null);
    setAffectedPlans([]);

    try {
      if (isNew) {
        const created = await createWorkCenter(value);
        navigate("/admin/work-centers", {
          state: { success: `Станок «${created.title ?? value.title}» создан.` },
        });
        return;
      }

      const signature = JSON.stringify({
        ...value,
        expectedVersion: version,
      });
      const commandId = commandFor(signature);
      const saved = await updateWorkCenter(id, {
        ...value,
        expectedVersion: version,
        commandId,
      });

      pendingCommand.current = null;
      setWorkCenter(saved);
      setVersion(saved.version);
      setForm(toWorkCenterForm(saved));
      setAffectedPlans(toAffectedPlans(saved));
      setSuccess("Изменения сохранены.");
    } catch (failure) {
      setFieldErrors(normalizeFieldErrors(failure.fieldErrors));
      setAffectedPlans(toAffectedPlans(failure));

      if (failure.status === 409) {
        // Версия устарела: не перезаписываем изменения и не повторяем PUT.
        setNeedsReload(true);
        setSubmitError(
          equipmentErrorMessage(
            failure,
            "Станок уже изменён. Локальные правки не сохранены; перечитайте карточку и повторите"
          )
        );
      } else {
        setSubmitError(
          equipmentErrorMessage(failure, "Не удалось сохранить станок")
        );
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="order-page">
      <Link to="/admin/work-centers" className="back-link">
        ← Назад к станкам
      </Link>

      <div className="page-header">
        <div>
          <h2>
            {isNew
              ? "Новый станок"
              : `Станок «${workCenter?.code || id}»`}
          </h2>
          {!isNew && version != null && (
            <p className="field-hint">
              Версия: {version}
              {workCenter?.active === false && " · архив"}
            </p>
          )}
        </div>
      </div>

      {loading && <p className="empty-state">Загрузка станка…</p>}

      {!loading && loadError && (
        <div className="card form-card" role="alert">
          <p className="error">{loadError}</p>
          <div className="inline-actions">
            <button type="button" className="outline-btn" onClick={load}>
              Повторить
            </button>
          </div>
        </div>
      )}

      {!loading && !loadError && (
        <>
          {success && (
            <p className="flash-success" role="status">
              {success}
            </p>
          )}

          {submitError && (
            <ActionError title="Изменения не сохранены" message={submitError}>
              {needsReload && (
                <div className="inline-actions">
                  <button
                    type="button"
                    className="outline-btn"
                    disabled={busy}
                    onClick={load}
                  >
                    Перечитать станок
                  </button>
                </div>
              )}
            </ActionError>
          )}

          {affectedPlans.length > 0 && (
            <div className="card form-card" role="alert">
              <h3>Затронутые планы</h3>
              <p>
                Сервер пометил планы как недействительные. Пересчёт выполняет
                планировщик.
              </p>
              <ul>
                {affectedPlans.map((plan) => (
                  <li key={`${plan.planId}-${plan.orderId}`}>
                    План {plan.planId}, заказ {plan.orderId}
                    {plan.reason ? `: ${plan.reason}` : ""}
                  </li>
                ))}
              </ul>
            </div>
          )}

          <WorkCenterEditor
            value={form}
            fieldErrors={fieldErrors}
            busy={busy}
            onChange={(nextForm) => {
              setForm(nextForm);
              setSuccess(null);
            }}
            onSubmit={handleSubmit}
            onCancel={() => navigate("/admin/work-centers")}
          />
        </>
      )}
    </div>
  );
}
