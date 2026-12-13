// Временная заглушка компонента #66 EquipmentPeriodFilter.
// Контракт: Frontend/docs/components-contract-66.md, раздел EquipmentPeriodFilter.
//
// Даты в форме — календарные (YYYY-MM-DD), обе включительно. Преобразование
// в RFC3339 с +03:00 и границей «до следующего дня» делает контейнер.

const OPERATION_TYPES = [
  { value: "", label: "Все типы" },
  { value: "CUTTING", label: "Резка" },
  { value: "TURNING", label: "Точение" },
  { value: "MILLING", label: "Фрезеровка" },
  { value: "GRINDING", label: "Шлифовка" },
  { value: "DRILLING", label: "Сверление" },
  { value: "INSPECTION", label: "Контроль" },
];

export default function EquipmentPeriodFilter({
  value,
  workCenters,
  busy,
  onChange,
  onApply,
}) {
  const centers = Array.isArray(workCenters) ? workCenters : [];

  function update(field, nextValue) {
    onChange({ ...value, [field]: nextValue });
  }

  const invalidPeriod = Boolean(
    value.from && value.to && value.to < value.from
  );

  return (
    <form
      className="card form-card"
      onSubmit={(event) => {
        event.preventDefault();
        if (busy || invalidPeriod) return;
        onApply();
      }}
    >
      <fieldset disabled={busy}>
        <div className="form-grid">
          <label>
            С *
            <input
              type="date"
              value={value.from}
              onChange={(event) => update("from", event.target.value)}
            />
          </label>

          <label>
            По (включительно) *
            <input
              type="date"
              value={value.to}
              onChange={(event) => update("to", event.target.value)}
            />
          </label>

          <label>
            Станок
            <select
              value={value.workCenterId}
              onChange={(event) => update("workCenterId", event.target.value)}
            >
              <option value="">Все станки</option>
              {centers.map((workCenter) => (
                <option key={workCenter.id} value={String(workCenter.id)}>
                  {workCenter.code} — {workCenter.title}
                </option>
              ))}
            </select>
          </label>

          <label>
            Тип операции
            <select
              value={value.operationType}
              onChange={(event) => update("operationType", event.target.value)}
            >
              {OPERATION_TYPES.map((operation) => (
                <option key={operation.value} value={operation.value}>
                  {operation.label}
                </option>
              ))}
            </select>
          </label>
        </div>

        <p className="field-hint">Даты включительно, время МСК.</p>

        {invalidPeriod && (
          <p className="error" role="alert">
            Дата окончания не может быть раньше даты начала.
          </p>
        )}

        <div className="form-buttons">
          <button type="submit" disabled={busy || invalidPeriod}>
            {busy ? "Загрузка…" : "Применить"}
          </button>
        </div>
      </fieldset>
    </form>
  );
}
