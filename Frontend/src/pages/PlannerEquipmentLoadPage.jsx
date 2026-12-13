import { useNavigate } from "react-router-dom";
import { isMock } from "../config/dataMode";
import { useEquipmentLoad } from "../hooks/useEquipmentLoad";
import {
  formatMoscowDate,
  formatMoscowDateTime,
} from "../utils/equipmentFormat";
import EquipmentPeriodFilter from "../components/equipment/EquipmentPeriodFilter";
import EquipmentLoadTable from "../components/equipment/EquipmentLoadTable";
import EquipmentGantt from "../components/equipment/EquipmentGantt";
import EquipmentDaysTable from "../components/equipment/EquipmentDaysTable";

function MockNotice() {
  return (
    <div className="order-page">
      <div className="page-header">
        <div>
          <h2>Загрузка оборудования</h2>
          <p>Общий Гант и загрузка станков за период.</p>
        </div>
      </div>
      <p className="empty-state">
        Экран доступен в режиме Java API. В демонстрационном режиме данные
        намеренно не подставляются.
      </p>
    </div>
  );
}

function detailsText(details) {
  if (!details) return null;
  if (typeof details === "string") return details;
  try {
    return JSON.stringify(details, null, 2);
  } catch {
    return String(details);
  }
}

function ApiEquipmentLoadPage() {
  const navigate = useNavigate();
  const equipment = useEquipmentLoad();

  const selected = equipment.daysState;
  const canShowData =
    !equipment.loading &&
    !equipment.error &&
    equipment.utilization != null &&
    equipment.schedule != null;

  return (
    <div className="order-page">
      <div className="page-header">
        <div>
          <h2>Загрузка оборудования</h2>
          <p>
            Фонд, утверждённые и предварительные операции, свободное время и
            общий Гант. Время МСК.
          </p>
        </div>
        <button
          type="button"
          className="outline-btn"
          disabled={equipment.loading}
          onClick={equipment.retry}
        >
          Обновить
        </button>
      </div>

      <EquipmentPeriodFilter
        value={equipment.filters}
        workCenters={equipment.workCenters}
        busy={equipment.loading}
        onChange={equipment.setFilters}
        onApply={() => equipment.applyFilters(equipment.filters)}
      />

      {equipment.workCentersLoading && (
        <p className="field-hint">Загрузка списка станков…</p>
      )}
      {equipment.workCentersError && (
        <p className="error" role="alert">
          {equipment.workCentersError}
        </p>
      )}

      {equipment.revisionMismatch && (
        <div className="card form-card" role="alert">
          <h3>Данные изменились, обновите</h3>
          <p>
            Таблица и Гант рассчитаны на разные ревизии планирования. Показывать
            их как один снимок нельзя.
          </p>
          <div className="inline-actions">
            <button
              type="button"
              className="outline-btn"
              disabled={equipment.loading}
              onClick={equipment.retry}
            >
              Обновить данные
            </button>
          </div>
        </div>
      )}

      {equipment.errorCode === "SCHEDULE_INCONSISTENT" ? (
        <div className="card form-card" role="alert">
          <h3>Расписание противоречиво</h3>
          <p>{equipment.error}</p>
          {equipment.errorDetails && (
            <pre>{detailsText(equipment.errorDetails)}</pre>
          )}
          <p className="error">
            Проценты не рассчитаны: исправьте пересечения операций или выход за
            рабочие окна.
          </p>
          <div className="inline-actions">
            <button
              type="button"
              className="outline-btn"
              disabled={equipment.loading}
              onClick={equipment.retry}
            >
              Повторить
            </button>
          </div>
        </div>
      ) : (
        <EquipmentLoadTable
          rows={equipment.utilization?.workCenters ?? []}
          totals={equipment.utilization?.totals ?? null}
          loading={equipment.loading}
          error={equipment.error}
          onRetry={equipment.retry}
          onOpenDays={equipment.loadDays}
        />
      )}

      {canShowData && (
        <p className="field-hint">
          Период {formatMoscowDate(equipment.appliedFilters.from)} —{" "}
          {formatMoscowDate(equipment.appliedFilters.to)} включительно ·
          ревизия планирования {equipment.utilization.planningRevision} ·
          рассчитано {formatMoscowDateTime(equipment.utilization.calculatedAt)}
        </p>
      )}

      {canShowData && (
        <EquipmentGantt
          schedule={equipment.schedule}
          timezone={
            equipment.utilization?.timezone ??
            equipment.schedule?.timezone ??
            ""
          }
          onOpenOrder={(orderId) => navigate(`/planner/orders/${orderId}`)}
        />
      )}

      {selected.workCenterId != null && (
        <section>
          <div className="section-heading">
            <h3>
              Детализация по дням
              {equipment.daysState.data?.workCenterCode
                ? ` · ${equipment.daysState.data.workCenterCode}`
                : ""}
            </h3>
          </div>
          <EquipmentDaysTable
            days={equipment.daysState.data?.days ?? []}
            loading={equipment.daysState.loading}
            error={equipment.daysState.error}
            onRetry={() => equipment.loadDays(equipment.daysState.workCenterId)}
          />
        </section>
      )}
    </div>
  );
}

export default function PlannerEquipmentLoadPage() {
  if (isMock) return <MockNotice />;
  return <ApiEquipmentLoadPage />;
}
