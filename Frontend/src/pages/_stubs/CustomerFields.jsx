import { useId } from "react";

// Временная заглушка компонента #65 CustomerFields.
// Контракт: Frontend/docs/components-contract.md, раздел CustomerFields.

function FieldError({ id, message }) {
  if (!message) return null;
  return (
    <span id={id} className="error" role="alert">
      {message}
    </span>
  );
}

export default function CustomerFields({
  value,
  errors = {},
  disabled,
  onChange,
}) {
  const prefix = useId();

  function update(field, nextValue) {
    onChange({ ...value, [field]: nextValue });
  }

  function describedBy(field) {
    return errors[field] ? `${prefix}-${field}-error` : undefined;
  }

  return (
    <fieldset className="customer-fields" disabled={disabled}>
      <legend>Заказчик</legend>
      <p className="field-hint">
        Укажите организацию и хотя бы один способ связи: телефон или email.
      </p>
      <div className="form-grid">
        <label>
          Наименование заказчика *
          <input
            type="text"
            maxLength="200"
            value={value.customerName}
            aria-invalid={Boolean(errors.customerName)}
            aria-describedby={describedBy("customerName")}
            onChange={(event) => update("customerName", event.target.value)}
          />
          <FieldError
            id={`${prefix}-customerName-error`}
            message={errors.customerName}
          />
        </label>

        <label>
          Контактное лицо
          <input
            type="text"
            maxLength="200"
            value={value.contactPerson}
            aria-invalid={Boolean(errors.contactPerson)}
            aria-describedby={describedBy("contactPerson")}
            onChange={(event) => update("contactPerson", event.target.value)}
          />
          <FieldError
            id={`${prefix}-contactPerson-error`}
            message={errors.contactPerson}
          />
        </label>

        <label>
          Телефон
          <input
            type="tel"
            maxLength="50"
            value={value.phone}
            aria-invalid={Boolean(errors.phone)}
            aria-describedby={describedBy("phone")}
            onChange={(event) => update("phone", event.target.value)}
          />
          <FieldError id={`${prefix}-phone-error`} message={errors.phone} />
        </label>

        <label>
          Email
          <input
            type="email"
            maxLength="254"
            value={value.email}
            aria-invalid={Boolean(errors.email)}
            aria-describedby={describedBy("email")}
            onChange={(event) => update("email", event.target.value)}
          />
          <FieldError id={`${prefix}-email-error`} message={errors.email} />
        </label>
      </div>
      <FieldError id={`${prefix}-form-error`} message={errors.form} />
    </fieldset>
  );
}
