import { useEffect, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import {
  applyCalendarChange,
  getWorkCenter,
  getWorkCenterCalendar,
  previewCalendarChange,
} from "../api/adminEquipmentApi";
import { maxIsoDate, todayInMoscow } from "../utils/moscowDate";
import { normalizeFieldErrors } from "../utils/productData";
import {
  equipmentErrorMessage,
  toAffectedPlans,
  toCalendarForm,
} from "../utils/equipmentData";
import CalendarEditor from "../components/admin/CalendarEditor";
import ScheduleImpactDialog from "../components/admin/ScheduleImpactDialog";
import ActionError from "../components/admin/ActionError";

export default function AdminCalendarPage() {
  const { id } = useParams();

  const [onDate, setOnDate] = useState(todayInMoscow);
  const [workCenter, setWorkCenter] = useState(null);
  const [calendar, setCalendar] = useState(null);
  const [form, setForm] = useState({
    effectiveFrom: todayInMoscow(),
    days: [],
  });
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState(null);
  const [fieldErrors, setFieldErrors] = useState({});

  const [preview, setPreview] = useState(null);
  const [previewBusy, setPreviewBusy] = useState(false);
  const [previewError, setPreviewError] = useState(null);
  const [applyBusy, setApplyBusy] = useState(false);
  const [applyError, setApplyError] = useState(null);
  const [success, setSuccess] = useState(null);
  const [appliedPlans, setAppliedPlans] = useState([]);

  const abortRef = useRef(null);
  const requestSeq = useRef(0);
  // commandId + точное тело preview. Apply отправляет сохранённое тело, чтобы
  // ключ идемпотентности всегда соответствовал preview.
  const pendingPreview = useRef(null);

  async function load(date) {
    const request = ++requestSeq.current;
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;

    setLoading(true);
    setLoadError(null);
    setFieldErrors({});
    setPreview(null);
    setPreviewError(null);
    setApplyError(null);
    pendingPreview.current = null;

    try {
      const [workCenterData, calendarData] = await Promise.all([
        getWorkCenter(id, { signal: controller.signal }),
        getWorkCenterCalendar(id, { on: date, signal: controller.signal }),
      ]);
      if (request !== requestSeq.current) return;

      setWorkCenter(workCenterData);
      setCalendar(calendarData);
      setForm(
        toCalendarForm(calendarData, maxIsoDate(date, todayInMoscow()))
      );
    } catch (failure) {
      if (failure.name === "AbortError") return;
      if (request !== requestSeq.current) return;
      setLoadError(
        equipmentErrorMessage(failure, "Не удалось загрузить календарь")
      );
    } finally {
      if (request === requestSeq.current) setLoading(false);
    }
  }

  useEffect(() => {
    load(onDate);
    return () => abortRef.current?.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  function handleDateChange(nextDate) {
    setOnDate(nextDate);
    setSuccess(null);
    setAppliedPlans([]);
    load(nextDate);
  }

  async function refreshWorkCenterOnly() {
    try {
      const data = await getWorkCenter(id);
      setWorkCenter(data);
    } catch {
      // Основная ошибка уже показана; отдельное сообщение о перечитывании
      // здесь не нужно.
    }
  }

  async function handlePreview(value) {
    if (previewBusy || !workCenter) return;

    const expectedVersion = workCenter.version;
    const payload = {
      effectiveFrom: value.effectiveFrom,
      days: value.days,
      expectedVersion,
    };
    const signature = JSON.stringify(payload);

    let commandId;
    if (pendingPreview.current?.signature === signature) {
      commandId = pendingPreview.current.commandId;
    } else {
      commandId = crypto.randomUUID();
      pendingPreview.current = { signature, commandId, payload };
    }

    setPreviewBusy(true);
    setPreviewError(null);
    setApplyError(null);
    setFieldErrors({});
    setSuccess(null);
    setAppliedPlans([]);

    try {
      const result = await previewCalendarChange(id, {
        commandId,
        expectedVersion,
        effectiveFrom: payload.effectiveFrom,
        days: payload.days,
      });
      setPreview(result);
    } catch (failure) {
      setFieldErrors(normalizeFieldErrors(failure.fieldErrors));
      if (failure.status === 409) {
        // Состояние станка изменилось: старый preview больше не действителен.
        pendingPreview.current = null;
        setPreviewError(
          equipmentErrorMessage(
            failure,
            "Предпросмотр не выполнен: состояние изменилось. Сформируйте preview заново"
          )
        );
        await refreshWorkCenterOnly();
      } else {
        setPreviewError(
          equipmentErrorMessage(failure, "Не удалось проверить последствия")
        );
      }
    } finally {
      setPreviewBusy(false);
    }
  }

  async function handleApply() {
    const pending = pendingPreview.current;
    if (!preview || !pending || applyBusy) return;

    setApplyBusy(true);
    setApplyError(null);

    try {
      const result = await applyCalendarChange(id, {
        commandId: pending.commandId,
        expectedVersion: pending.payload.expectedVersion,
        effectiveFrom: pending.payload.effectiveFrom,
        days: pending.payload.days,
      });

      const appliedFrom = pending.payload.effectiveFrom;
      setPreview(null);
      pendingPreview.current = null;
      setAppliedPlans(toAffectedPlans(result));
      setSuccess(
        `Календарь применён. Новая версия станка: ${result.version ?? "—"}.`
      );
      setOnDate(appliedFrom);
      await load(appliedFrom);
    } catch (failure) {
      if (failure.status === 409) {
        // 409 после preview: показываем причину, перечитываем версию и
        // требуем новый preview. Молчаливое применение не выполняется.
        setPreview(null);
        pendingPreview.current = null;
        setApplyError(null);
        setPreviewError(
          equipmentErrorMessage(
            failure,
            "Календарь не применён: состояние изменилось. Сформируйте preview заново"
          )
        );
        await refreshWorkCenterOnly();
      } else {
        // Сетевая ошибка: диалог остаётся открытым, повтор отправит тот же
        // commandId и то же тело.
        setApplyError(
          equipmentErrorMessage(failure, "Не удалось применить календарь")
        );
      }
    } finally {
      setApplyBusy(false);
    }
  }

  function handleFormChange(nextForm) {
    setForm(nextForm);
    // Любое изменение полей делает ранее рассчитанный preview недействительным.
    setPreview(null);
    setPreviewError(null);
    setApplyError(null);
    setFieldErrors({});
    setSuccess(null);
    setAppliedPlans([]);
    pendingPreview.current = null;
  }

  const version = workCenter?.version ?? calendar?.version ?? 0;

  return (
    <div className="order-page">
      <Link to="/admin/work-centers" className="back-link">
        ← Назад к станкам
      </Link>

      <div className="page-header">
        <div>
          <h2>
            Календарь станка «{workCenter?.code || id}»
          </h2>
          <p className="field-hint">
            Показывается версия, действующая на выбранную дату, а не будущий
            шаблон. Версия станка: {version}.
          </p>
        </div>
        {!loading && !loadError && (
          <Link to={`/admin/work-centers/${id}`} className="button-link secondary">
            Карточка станка
          </Link>
        )}
      </div>

      <label>
        Версия на дату
        <input
          type="date"
          value={onDate}
          disabled={loading || previewBusy || applyBusy}
          onChange={(event) => handleDateChange(event.target.value)}
        />
      </label>

      {loading && <p className="empty-state">Загрузка календаря…</p>}

      {!loading && loadError && (
        <div className="card form-card" role="alert">
          <p className="error">{loadError}</p>
          <div className="inline-actions">
            <button
              type="button"
              className="outline-btn"
              onClick={() => load(onDate)}
            >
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

          {previewError && (
            <ActionError title="Календарь не изменён" message={previewError} />
          )}

          {appliedPlans.length > 0 && (
            <div className="card form-card" role="alert">
              <h3>Затронутые планы</h3>
              <p>
                Планы помечены как недействительные. Пересчёт выполняет
                планировщик; автоматически сроки не меняются.
              </p>
              <ul>
                {appliedPlans.map((plan) => (
                  <li key={`${plan.planId}-${plan.orderId}`}>
                    План {plan.planId}, заказ {plan.orderId}
                    {plan.reason ? `: ${plan.reason}` : ""}
                  </li>
                ))}
              </ul>
            </div>
          )}

          <CalendarEditor
            key={`${id}-${version}-${onDate}`}
            value={form}
            version={version}
            busy={previewBusy || applyBusy}
            fieldErrors={fieldErrors}
            onChange={handleFormChange}
            onPreview={handlePreview}
          />

          <ScheduleImpactDialog
            open={preview != null}
            affectedPlans={preview?.affectedPlans ?? []}
            busy={applyBusy}
            error={applyError}
            onApply={handleApply}
            onCancel={() => {
              if (!applyBusy) {
                setPreview(null);
                setApplyError(null);
              }
            }}
          />
        </>
      )}
    </div>
  );
}
