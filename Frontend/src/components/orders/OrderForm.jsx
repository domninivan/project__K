import { useEffect, useState } from "react";
import CustomerFields from "../../pages/_stubs/CustomerFields";

const EMPTY_CUSTOMER = {
  customerName: "",
  contactPerson: "",
  phone: "",
  email: "",
};

function validateCustomer(customer) {
  const errors = {};
  const customerName = customer.customerName.trim();
  const contactPerson = customer.contactPerson.trim();
  const phone = customer.phone.trim();
  const email = customer.email.trim();

  if (!customerName) {
    errors.customerName = "Укажите наименование заказчика";
  } else if (customerName.length > 200) {
    errors.customerName = "Наименование не должно быть длиннее 200 символов";
  }

  if (contactPerson.length > 200) {
    errors.contactPerson = "Контактное лицо не должно быть длиннее 200 символов";
  }
  if (phone.length > 50) {
    errors.phone = "Телефон не должен быть длиннее 50 символов";
  }
  if (email.length > 254) {
    errors.email = "Email не должен быть длиннее 254 символов";
  } else if (email && !/^[^\s@]+@[^\s@]+$/.test(email)) {
    errors.email = "Введите корректный email";
  }
  if (!phone && !email) {
    errors.form = "Укажите телефон или email заказчика";
  }

  return errors;
}

function OrderForm({
  products,
  initialProductId = null,
  onSubmit,
  onCancel,
  isSubmitting = false,
  submitError = null,
}) {
  const initialProduct =
    initialProductId == null
      ? null
      : products.find((product) => product.id === Number(initialProductId));

  const [selectedId, setSelectedId] = useState(
    initialProduct ? String(initialProduct.id) : ""
  );
  const [items, setItems] = useState(() =>
    initialProduct ? [{ productId: initialProduct.id, quantity: 1 }] : []
  );
  const [customer, setCustomer] = useState(EMPTY_CUSTOMER);
  const [comment, setComment] = useState("");
  const [dueDate, setDueDate] = useState("");
  const [errors, setErrors] = useState({});

  // Если страница создания заказа уже открыта и пользователь выбрал другое
  // изделие в каталоге, добавляем его в состав, не дублируя существующую строку.
  useEffect(() => {
    if (initialProductId == null) return;
    const product = products.find(
      (item) => item.id === Number(initialProductId)
    );
    if (!product) return;
    setSelectedId(String(product.id));
    setItems((previous) =>
      previous.some((item) => item.productId === product.id)
        ? previous
        : [...previous, { productId: product.id, quantity: 1 }]
    );
  }, [initialProductId]);

  function addItem() {
    if (isSubmitting) return;
    const product = products.find((p) => p.id === Number(selectedId));
    if (!product) return;
    setItems((previous) => {
      if (previous.some((item) => item.productId === product.id)) {
        return previous.map((item) => item.productId === product.id
          ? { ...item, quantity: Number(item.quantity) + 1 } : item);
      }
      return [...previous, { productId: product.id, quantity: 1 }];
    });
    setErrors({});
  }

  function validate() {
    const result = {};
    if (!dueDate) {
      result.dueDate = "Укажите желаемую дату";
    } else {
      const today = new Date();
      today.setHours(0, 0, 0, 0);
      if (new Date(dueDate + "T00:00:00") < today) {
        result.dueDate = "Желаемая дата не может быть в прошлом";
      }
    }
    if (items.length === 0) result.items = "Добавьте хотя бы одно изделие";
    for (const item of items) {
      if (!products.some((p) => p.id === item.productId)) {
        result["product-" + item.productId] = "Изделие отсутствует в справочнике";
      }
      const quantity = Number(item.quantity);
      if (!Number.isSafeInteger(quantity) || quantity <= 0) {
        result["quantity-" + item.productId] = "Введите целое число больше 0";
      }
    }
    if (comment.length > 200) result.comment = "Комментарий не должен быть длиннее 200 символов";
    Object.assign(result, validateCustomer(customer));
    return result;
  }

  function handleSubmit(event) {
    event.preventDefault();
    if (isSubmitting) return;
    const nextErrors = validate();
    setErrors(nextErrors);
    if (Object.keys(nextErrors).length > 0) return;
    onSubmit({
      dueDate,
      comment,
      customer: {
        customerName: customer.customerName.trim(),
        contactPerson: customer.contactPerson.trim() || null,
        phone: customer.phone.trim() || null,
        email: customer.email.trim() || null,
      },
      items: items.map((item) => ({
        productId: products.find((p) => p.id === item.productId).id,
        quantity: Number(item.quantity),
      })),
    });
  }

  function handleCustomerChange(nextCustomer) {
    setCustomer(nextCustomer);
    setErrors((previous) => {
      const next = { ...previous };
      for (const key of [
        "customerName",
        "contactPerson",
        "phone",
        "email",
        "form",
      ]) {
        delete next[key];
      }
      return next;
    });
  }

  return (
    <form className="card form-card" onSubmit={handleSubmit} noValidate>
      <fieldset disabled={isSubmitting}>
        <h3>Состав заказа</h3>
        <div className="add-row">
          <label htmlFor="product">Изделие</label>
          <select id="product" value={selectedId} onChange={(e) => setSelectedId(e.target.value)}>
            <option value="">Выберите изделие</option>
            {products.map((p) => <option key={p.id} value={p.id}>{p.title}</option>)}
          </select>
          <button type="button" className="outline-btn" disabled={!selectedId} onClick={addItem}>Добавить позицию</button>
        </div>
        <div className="table-wrap">
          <table>
            <thead><tr><th>Изделие</th><th>Количество</th><th className="center">Действия</th></tr></thead>
            <tbody>
              {items.length === 0 && <tr><td colSpan="3" className="empty-state">Добавьте изделия в заказ</td></tr>}
              {items.map((item) => {
                const title = products.find((p) => p.id === item.productId)?.title || "Неизвестное изделие";
                return (
                  <tr key={item.productId}>
                    <td>{title}{errors["product-" + item.productId] && <p className="error" role="alert">{errors["product-" + item.productId]}</p>}</td>
                    <td>
                      <input type="number" min="1" step="1" aria-label={`Количество: ${title}`}
                        aria-invalid={Boolean(errors["quantity-" + item.productId])}
                        aria-describedby={errors["quantity-" + item.productId] ? `quantity-error-${item.productId}` : undefined}
                        value={item.quantity} onChange={(e) => setItems(items.map((row) => row.productId === item.productId ? { ...row, quantity: e.target.value } : row))} />
                      {errors["quantity-" + item.productId] && <p id={`quantity-error-${item.productId}`} className="error" role="alert">{errors["quantity-" + item.productId]}</p>}
                    </td>
                    <td className="center"><button type="button" className="delete-btn" onClick={() => { setItems(items.filter((row) => row.productId !== item.productId)); setErrors({}); }}>Удалить</button></td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        {errors.items && <p className="error" role="alert">{errors.items}</p>}

        <CustomerFields
          value={customer}
          errors={errors}
          disabled={isSubmitting}
          onChange={handleCustomerChange}
        />

        <div className="form-fields">
          <label>Желаемая дата
            <input type="date" value={dueDate} onChange={(e) => setDueDate(e.target.value)}
              aria-invalid={Boolean(errors.dueDate)} aria-describedby={errors.dueDate ? "dueDate-error" : undefined} />
            {errors.dueDate && <span id="dueDate-error" className="error" role="alert">{errors.dueDate}</span>}
          </label>
          <label className="comment-field">Комментарий
            <textarea rows="2" value={comment} onChange={(e) => setComment(e.target.value)} aria-invalid={Boolean(errors.comment)} aria-describedby={errors.comment ? "comment-error" : undefined} />
            <span className="field-hint">{comment.length} / 200</span>
            {errors.comment && <span id="comment-error" className="error" role="alert">{errors.comment}</span>}
          </label>
        </div>
        {submitError && <p className="error" role="alert">{submitError}</p>}
        <div className="form-buttons">
          <button type="button" className="secondary" onClick={onCancel}>Отмена</button>
          <button type="submit">{isSubmitting ? "Создать…" : "Создать заказ"}</button>
        </div>
      </fieldset>
    </form>
  );
}

export default OrderForm;
