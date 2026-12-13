import { useId, useState } from "react";
import styles from "./Admin.module.css";

const DIMENSION_PATTERN = /^\d{1,9}(?:\.\d{1,3})?$/;
const ARTICLE_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._/-]*$/;

function parseDimension(rawValue) {
  const normalized = String(rawValue ?? "").trim().replace(",", ".");
  if (normalized === "") return { value: null, error: null };
  if (!Number.isFinite(Number(normalized)) || Number(normalized) <= 0) {
    return { value: null, error: "Значение должно быть положительным числом" };
  }
  if (!DIMENSION_PATTERN.test(normalized)) {
    return {
      value: null,
      error: "Введите число до 9 цифр перед запятой и до 3 после неё",
    };
  }
  return { value: Number(normalized), error: null };
}

function validateImageUrl(rawValue) {
  const value = String(rawValue ?? "").trim();
  if (value === "") return null;
  if (value.length > 1000) return "Адрес изображения слишком длинный";

  try {
    const url = new URL(value);
    if (url.protocol !== "https:" || !url.hostname || url.username || url.password) {
      return "Укажите HTTPS-адрес без логина и пароля";
    }
    return null;
  } catch {
    const relativePattern = /^\/?[A-Za-z0-9_-]+(?:\/[A-Za-z0-9_.-]+)*$/;
    const hasParentPart = value
      .split("/")
      .some((part) => part === "." || part === "..");
    if (!relativePattern.test(value) || hasParentPart) {
      return "Укажите HTTPS-адрес или относительный путь к изображению";
    }
    return null;
  }
}

function validateForm(value) {
  const errors = {};
  const article = value.article.trim();
  const title = value.title.trim();

  if (value.unit !== "PCS") errors.unit = "Укажите единицу измерения PCS";

  if (!article) {
    errors.article = "Укажите артикул";
  } else if (article.length > 64) {
    errors.article = "Артикул не должен быть длиннее 64 символов";
  } else if (!ARTICLE_PATTERN.test(article)) {
    errors.article = "Используйте латинские буквы и цифры, а также точку, дефис, слэш или подчёркивание";
  }

  if (!title) {
    errors.title = "Укажите название";
  } else if (title.length > 100) {
    errors.title = "Название не должно быть длиннее 100 символов";
  }

  if (value.description.length > 4000) {
    errors.description = "Описание не должно быть длиннее 4000 символов";
  }
  if (value.material.length > 200) {
    errors.material = "Материал не должен быть длиннее 200 символов";
  }

  const imageError = validateImageUrl(value.imageUrl);
  if (imageError) errors.imageUrl = imageError;

  return errors;
}

function toProductInput(value, parsedDimensions) {
  return {
    article: value.article.trim(),
    title: value.title.trim(),
    unit: "PCS",
    description: value.description.trim() || null,
    material: value.material.trim() || null,
    lengthMm: parsedDimensions.lengthMm,
    widthMm: parsedDimensions.widthMm,
    heightMm: parsedDimensions.heightMm,
    diameterMm: parsedDimensions.diameterMm,
    imageUrl: value.imageUrl.trim() || null,
  };
}

export default function ProductEditor({
  value,
  fieldErrors = {},
  busy,
  onChange,
  onSubmit,
  onCancel,
}) {
  const errorPrefix = useId();
  const [localErrors, setLocalErrors] = useState({});
  const visibleErrors = { ...fieldErrors, ...localErrors };

  function update(field, nextValue) {
    onChange({ ...value, [field]: nextValue });
    setLocalErrors((previous) => {
      if (!previous[field]) return previous;
      const next = { ...previous };
      delete next[field];
      return next;
    });
  }

  function handleSubmit(event) {
    event.preventDefault();
    if (busy) return;

    const errors = validateForm(value);
    const dimensions = {
      lengthMm: parseDimension(value.lengthMm),
      widthMm: parseDimension(value.widthMm),
      heightMm: parseDimension(value.heightMm),
      diameterMm: parseDimension(value.diameterMm),
    };

    for (const [field, parsed] of Object.entries(dimensions)) {
      if (parsed.error) errors[field] = parsed.error;
    }

    setLocalErrors(errors);
    if (Object.keys(errors).length > 0) return;

    onSubmit(
      toProductInput(value, {
        lengthMm: dimensions.lengthMm.value,
        widthMm: dimensions.widthMm.value,
        heightMm: dimensions.heightMm.value,
        diameterMm: dimensions.diameterMm.value,
      })
    );
  }

  function renderError(field) {
    if (!visibleErrors[field]) return null;
    return (
      <span id={`${errorPrefix}-${field}`} className={styles.error} role="alert">
        {visibleErrors[field]}
      </span>
    );
  }

  return (
    <form className={styles.editor} onSubmit={handleSubmit} noValidate>
      <fieldset disabled={busy}>
        <h3>Данные изделия</h3>
        <div className={styles.grid}>
          <label>
            <span id={`${errorPrefix}-article-label`}>Артикул *</span>
            <input aria-labelledby={`${errorPrefix}-article-label`}
              type="text"
              maxLength="64"
              value={value.article}
              aria-invalid={Boolean(visibleErrors.article)}
              aria-describedby={visibleErrors.article ? `${errorPrefix}-article` : undefined}
              onChange={(event) => update("article", event.target.value)}
            />
            {renderError("article")}
          </label>

          <label>
            <span id={`${errorPrefix}-title-label`}>Название *</span>
            <input aria-labelledby={`${errorPrefix}-title-label`}
              type="text"
              maxLength="100"
              value={value.title}
              aria-invalid={Boolean(visibleErrors.title)}
              aria-describedby={visibleErrors.title ? `${errorPrefix}-title` : undefined}
              onChange={(event) => update("title", event.target.value)}
            />
            {renderError("title")}
          </label>

          <label>
            <span id={`${errorPrefix}-unit-label`}>Единица измерения</span>
            <input aria-labelledby={`${errorPrefix}-unit-label`} type="text" value="шт. (PCS)" readOnly aria-invalid={Boolean(visibleErrors.unit)} aria-describedby={visibleErrors.unit ? `${errorPrefix}-unit` : undefined} />
            {renderError("unit")}
          </label>

          <label>
            <span id={`${errorPrefix}-material-label`}>Материал</span>
            <input aria-labelledby={`${errorPrefix}-material-label`}
              type="text"
              maxLength="200"
              value={value.material}
              aria-invalid={Boolean(visibleErrors.material)}
              aria-describedby={visibleErrors.material ? `${errorPrefix}-material` : undefined}
              onChange={(event) => update("material", event.target.value)}
            />
            {renderError("material")}
          </label>

          <label className={styles.full}>
            <span id={`${errorPrefix}-description-label`}>Описание</span>
            <textarea aria-labelledby={`${errorPrefix}-description-label`}
              rows="3"
              maxLength="4000"
              value={value.description}
              aria-invalid={Boolean(visibleErrors.description)}
              aria-describedby={visibleErrors.description ? `${errorPrefix}-description` : undefined}
              onChange={(event) => update("description", event.target.value)}
            />
            {renderError("description")}
          </label>

          <label>
            <span id={`${errorPrefix}-lengthMm-label`}>Длина, мм</span>
            <input aria-labelledby={`${errorPrefix}-lengthMm-label`}
              type="text"
              inputMode="decimal"
              value={value.lengthMm}
              aria-invalid={Boolean(visibleErrors.lengthMm)}
              aria-describedby={visibleErrors.lengthMm ? `${errorPrefix}-lengthMm` : undefined}
              onChange={(event) => update("lengthMm", event.target.value)}
            />
            {renderError("lengthMm")}
          </label>

          <label>
            <span id={`${errorPrefix}-widthMm-label`}>Ширина, мм</span>
            <input aria-labelledby={`${errorPrefix}-widthMm-label`}
              type="text"
              inputMode="decimal"
              value={value.widthMm}
              aria-invalid={Boolean(visibleErrors.widthMm)}
              aria-describedby={visibleErrors.widthMm ? `${errorPrefix}-widthMm` : undefined}
              onChange={(event) => update("widthMm", event.target.value)}
            />
            {renderError("widthMm")}
          </label>

          <label>
            <span id={`${errorPrefix}-heightMm-label`}>Высота, мм</span>
            <input aria-labelledby={`${errorPrefix}-heightMm-label`}
              type="text"
              inputMode="decimal"
              value={value.heightMm}
              aria-invalid={Boolean(visibleErrors.heightMm)}
              aria-describedby={visibleErrors.heightMm ? `${errorPrefix}-heightMm` : undefined}
              onChange={(event) => update("heightMm", event.target.value)}
            />
            {renderError("heightMm")}
          </label>

          <label>
            <span id={`${errorPrefix}-diameterMm-label`}>Диаметр, мм</span>
            <input aria-labelledby={`${errorPrefix}-diameterMm-label`}
              type="text"
              inputMode="decimal"
              value={value.diameterMm}
              aria-invalid={Boolean(visibleErrors.diameterMm)}
              aria-describedby={visibleErrors.diameterMm ? `${errorPrefix}-diameterMm` : undefined}
              onChange={(event) => update("diameterMm", event.target.value)}
            />
            {renderError("diameterMm")}
          </label>

          <label className={styles.full}>
            <span id={`${errorPrefix}-imageUrl-label`}>Адрес изображения</span>
            <input aria-labelledby={`${errorPrefix}-imageUrl-label`}
              type="text"
              maxLength="1000"
              value={value.imageUrl}
              aria-invalid={Boolean(visibleErrors.imageUrl)}
              aria-describedby={visibleErrors.imageUrl ? `${errorPrefix}-imageUrl` : undefined}
              placeholder="https://… или /images/product.png"
              onChange={(event) => update("imageUrl", event.target.value)}
            />
            {renderError("imageUrl")}
          </label>
        </div>

        {visibleErrors.form && (
          <p className={styles.error} role="alert">
            {visibleErrors.form}
          </p>
        )}

        <div className={styles.actions}>
          <button type="button" className="secondary" onClick={onCancel}>
            Отмена
          </button>
          <button type="submit" disabled={busy}>
            {busy ? "Сохранение…" : "Сохранить"}
          </button>
        </div>
      </fieldset>
    </form>
  );
}
