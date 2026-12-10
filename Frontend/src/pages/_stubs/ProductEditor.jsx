import { useState } from "react";

// Временная заглушка компонента #65 ProductEditor.
// Контракт: Frontend/docs/components-contract.md, раздел ProductEditor.

const DIMENSION_PATTERN = /^\d{1,9}(?:\.\d{1,3})?$/;
const ARTICLE_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._/-]*$/;

function parseDimension(rawValue) {
  const normalized = String(rawValue ?? "").trim().replace(",", ".");
  if (normalized === "") return { value: null, error: null };
  if (!DIMENSION_PATTERN.test(normalized)) {
    return {
      value: null,
      error: "Введите положительное число до 3 знаков после запятой",
    };
  }
  const value = Number(normalized);
  if (!Number.isFinite(value) || value <= 0) {
    return { value: null, error: "Значение должно быть больше нуля" };
  }
  return { value, error: null };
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

  if (!article) {
    errors.article = "Укажите артикул";
  } else if (article.length > 64) {
    errors.article = "Артикул не должен быть длиннее 64 символов";
  } else if (!ARTICLE_PATTERN.test(article)) {
    errors.article =
      "Артикул может содержать латинские буквы, цифры, точку, дефис, слэш и подчёркивание";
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
      <span className="error" role="alert">
        {visibleErrors[field]}
      </span>
    );
  }

  return (
    <form className="card form-card" onSubmit={handleSubmit} noValidate>
      <fieldset disabled={busy}>
        <h3>Данные изделия</h3>
        <div className="form-grid">
          <label>
            Артикул *
            <input
              type="text"
              maxLength="64"
              value={value.article}
              aria-invalid={Boolean(visibleErrors.article)}
              onChange={(event) => update("article", event.target.value)}
            />
            {renderError("article")}
          </label>

          <label>
            Название *
            <input
              type="text"
              maxLength="100"
              value={value.title}
              aria-invalid={Boolean(visibleErrors.title)}
              onChange={(event) => update("title", event.target.value)}
            />
            {renderError("title")}
          </label>

          <label>
            Единица измерения
            <input type="text" value="шт. (PCS)" readOnly />
          </label>

          <label>
            Материал
            <input
              type="text"
              maxLength="200"
              value={value.material}
              aria-invalid={Boolean(visibleErrors.material)}
              onChange={(event) => update("material", event.target.value)}
            />
            {renderError("material")}
          </label>

          <label className="full-width">
            Описание
            <textarea
              rows="3"
              maxLength="4000"
              value={value.description}
              aria-invalid={Boolean(visibleErrors.description)}
              onChange={(event) => update("description", event.target.value)}
            />
            {renderError("description")}
          </label>

          <label>
            Длина, мм
            <input
              type="text"
              inputMode="decimal"
              value={value.lengthMm}
              aria-invalid={Boolean(visibleErrors.lengthMm)}
              onChange={(event) => update("lengthMm", event.target.value)}
            />
            {renderError("lengthMm")}
          </label>

          <label>
            Ширина, мм
            <input
              type="text"
              inputMode="decimal"
              value={value.widthMm}
              aria-invalid={Boolean(visibleErrors.widthMm)}
              onChange={(event) => update("widthMm", event.target.value)}
            />
            {renderError("widthMm")}
          </label>

          <label>
            Высота, мм
            <input
              type="text"
              inputMode="decimal"
              value={value.heightMm}
              aria-invalid={Boolean(visibleErrors.heightMm)}
              onChange={(event) => update("heightMm", event.target.value)}
            />
            {renderError("heightMm")}
          </label>

          <label>
            Диаметр, мм
            <input
              type="text"
              inputMode="decimal"
              value={value.diameterMm}
              aria-invalid={Boolean(visibleErrors.diameterMm)}
              onChange={(event) => update("diameterMm", event.target.value)}
            />
            {renderError("diameterMm")}
          </label>

          <label className="full-width">
            Адрес изображения
            <input
              type="text"
              maxLength="1000"
              value={value.imageUrl}
              aria-invalid={Boolean(visibleErrors.imageUrl)}
              placeholder="https://… или /images/product.png"
              onChange={(event) => update("imageUrl", event.target.value)}
            />
            {renderError("imageUrl")}
          </label>
        </div>

        {visibleErrors.form && (
          <p className="error" role="alert">
            {visibleErrors.form}
          </p>
        )}

        <div className="form-buttons">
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
