import { useEffect, useRef, useState } from "react";
import { Link, useLocation, useNavigate } from "react-router-dom";
import { archiveWorkCenter, getWorkCenters } from "../api/adminEquipmentApi";
import {
  equipmentErrorMessage,
  toAffectedPlans,
  toWorkCenterList,
} from "../utils/equipmentData";
import WorkCentersTable from "../components/admin/WorkCentersTable";
import ConfirmActionDialog from "../components/admin/ConfirmActionDialog";
import ActionError from "../components/admin/ActionError";

function newCommandId() {
  return crypto.randomUUID();
}

export default function AdminWorkCentersPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const [workCenters, setWorkCenters] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  const [archiveTarget, setArchiveTarget] = useState(null);
  const [archiveBusy, setArchiveBusy] = useState(false);
  const [archiveError, setArchiveError] = useState(null);
  const [affectedPlans, setAffectedPlans] = useState([]);
  const [success, setSuccess] = useState(location.state?.success ?? null);
  const [busyIds, setBusyIds] = useState([]);
  const requestSeq = useRef(0);

  async function loadWorkCenters() {
    const request = ++requestSeq.current;
    setLoading(true);
    setError(null);
    try {
      const data = await getWorkCenters();
      if (request !== requestSeq.current) return;
      setWorkCenters(toWorkCenterList(data));
    } catch (failure) {
      if (request !== requestSeq.current) return;
      setError(equipmentErrorMessage(failure, "Не удалось загрузить станки"));
    } finally {
      if (request === requestSeq.current) setLoading(false);
    }
  }

  useEffect(() => {
    loadWorkCenters();
  }, []);

  function openArchive(workCenter) {
    if (!workCenter.active || archiveBusy) return;
    setArchiveError(null);
    setAffectedPlans([]);
    setSuccess(null);
    // Один commandId на подготовленную команду. При повторе того же тела
    // после сетевой ошибки ключ сохраняется.
    setArchiveTarget({ workCenter, commandId: newCommandId() });
  }

  async function confirmArchive() {
    if (!archiveTarget || archiveBusy) return;
    const { workCenter, commandId } = archiveTarget;

    setArchiveBusy(true);
    setArchiveError(null);
    setBusyIds((previous) => [...previous, workCenter.id]);
    try {
      const saved = await archiveWorkCenter(workCenter.id, {
        expectedVersion: workCenter.version,
        commandId,
      });
      const plans = toAffectedPlans(saved);
      setAffectedPlans(plans);
      setArchiveTarget(null);
      setSuccess(
        `Станок «${workCenter.title}» архивирован. Физического удаления не выполнено.`
      );
      await loadWorkCenters();
    } catch (failure) {
      if (failure.status === 409) {
        // Конфликт версии или действующие планы: не повторяем POST сами,
        // показываем причину и обновляем список/станки.
        setArchiveTarget(null);
        setAffectedPlans(toAffectedPlans(failure));
        setArchiveError(
          equipmentErrorMessage(
            failure,
            "Станок не архивирован, состояние изменилось. Проверьте последствия и повторите действие"
          )
        );
        await loadWorkCenters();
      } else {
        // Сетевая ошибка: диалог остаётся открытым, повтор использует тот же
        // commandId и то же тело.
        setArchiveError(
          equipmentErrorMessage(failure, "Не удалось архивировать станок")
        );
      }
    } finally {
      setBusyIds((previous) => previous.filter((id) => id !== workCenter.id));
      setArchiveBusy(false);
    }
  }

  return (
    <div className="order-page">
      <div className="page-header">
        <div>
          <h2>Станки</h2>
          <p>Коды, операции, версии и архивация оборудования.</p>
        </div>
        <Link to="/admin/work-centers/new" className="button-link">
          + Добавить станок
        </Link>
      </div>

      {success && (
        <p className="flash-success" role="status">
          {success}
        </p>
      )}
      {archiveError && (
        <ActionError title="Станок не архивирован" message={archiveError} />
      )}

      {affectedPlans.length > 0 && (
        <div className="card form-card" role="alert">
          <h3>Затронутые планы</h3>
          <p>Сервер пометил планы как недействительные; пересчёт не выполнялся.</p>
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

      <WorkCentersTable
        workCenters={workCenters}
        loading={loading}
        error={error}
        busyIds={busyIds}
        onRetry={loadWorkCenters}
        onEdit={(id) => navigate(`/admin/work-centers/${id}`)}
        onCalendar={(id) => navigate(`/admin/work-centers/${id}/calendar`)}
        onArchive={openArchive}
      />

      <ConfirmActionDialog
        open={archiveTarget != null}
        title="Архивировать станок?"
        description={
          archiveTarget
            ? `Станок «${archiveTarget.workCenter.title}» (${archiveTarget.workCenter.code}) будет архивирован и недоступен для новых планов. Записи не удаляются. Если от него зависят действующие планы, сервер вернёт их список и конфликт.`
            : ""
        }
        busy={archiveBusy}
        onConfirm={confirmArchive}
        onCancel={() => {
          if (!archiveBusy) setArchiveTarget(null);
        }}
      />
    </div>
  );
}
