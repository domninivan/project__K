import { useId, useState } from "react";
import styles from "./Catalog.module.css";

const fields = [
  { key: "customerName", label: "Наименование заказчика", type: "text", max: 200 },
  { key: "contactPerson", label: "Контактное лицо", type: "text", max: 200 },
  { key: "phone", label: "Телефон", type: "tel", max: 50 },
  { key: "email", label: "Электронная почта", type: "email", max: 254 },
];

export default function CustomerFields({ value, errors = {}, disabled, onChange }) {
  const id = useId();
  const [touched, setTouched] = useState({});
  const missingContact = !value.phone?.trim() && !value.email?.trim();
  const localErrors = {
    customerName: touched.customerName && !value.customerName?.trim() && "Укажите наименование заказчика",
    phone: touched.phone && touched.email && missingContact && "Укажите телефон или электронную почту",
    email: touched.email && value.email?.trim() && !/^[^\s@]+@[^\s@]+$/.test(value.email.trim())
      && "Укажите корректную электронную почту",
  };

  return (
    <fieldset className={styles.customer} disabled={disabled}>
      <legend>Заказчик</legend>
      <p id={`${id}-hint`}>Укажите организацию или имя заказчика и хотя бы один способ связи.</p>
      <div className={styles.fields}>
        {fields.map(({ key, label, type, max }) => {
          const message = errors[key] || localErrors[key];
          const labelId = `${id}-${key}-label`;
          const errorId = `${id}-${key}-error`;
          return (
            <label key={key}>
              <span id={labelId}>{label}{key === "customerName" && " *"}</span>
              <input type={type} maxLength={max} required={key === "customerName"}
                value={value[key] ?? ""} aria-labelledby={labelId} aria-invalid={Boolean(message)}
                aria-describedby={message ? errorId : (key === "phone" || key === "email" ? `${id}-hint` : undefined)}
                onChange={(event) => onChange({ ...value, [key]: event.target.value })}
                onBlur={() => setTouched((previous) => ({ ...previous, [key]: true }))} />
              {message && <span id={errorId} className={styles.error} role="alert">{message}</span>}
            </label>
          );
        })}
      </div>
      {errors.form && <p className={styles.error} role="alert">{errors.form}</p>}
    </fieldset>
  );
}
