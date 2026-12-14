# Контракт компонентов #65 (v1)

Контракт каталога и сотрудников, подготовленный для задач #65 и #67.
Контейнеры и API — Ручкина, визуальные компоненты — Проценко.
Документ сохраняется как справочник интерфейсов; актуальные props сверяйте
с реализацией в `src/components/` и вызовами из `src/pages/`.

Документ фиксирует **интерфейс**, а не внутреннее устройство компонентов.
Компоненты не выполняют `fetch`, не читают токены, не используют роутинг и не
пишут в `localStorage`. Данные, загрузку и ошибки передаёт контейнер.

## 1. Общие правила

- Каждый компонент — **default export** из пути, указанного в разделе 3.
- Все callback-функции вызываются только компонентом; контейнер не передаёт
  внутрь компонента сервисы, `fetch` или функции API.
- `error` — строка для показа пользователю либо `null`.
- `fieldErrors` — объект `Record<string, string>`; ключи описаны ниже.
- `busyIds` — массив числовых `id`; если `id` нет в массиве, строка доступна
  для действий.
- Приоритет состояний: `loading=true` → показать загрузку; иначе `error` →
  показать ошибку; иначе пустые данные → пустое состояние; иначе данные.
- Компонент не должен сам менять переданные props. Изменения — только через
  callback.
- Числовые значения из Java могут приходить как JSON-числа. В формах размеры
  хранятся строками, чтобы не терять ввод с запятой; преобразование в число
  делает контейнер перед отправкой.
- Пароль и JWT не выводятся в DOM, не логируются и не сохраняются постоянно.

## 2. Данные

### Изделие

```ts
type Unit = "PCS";

type ProductSummary = {
  id: number;
  article: string;
  title: string;
  unit: Unit;
  description: string | null;
  material: string | null;
  active: boolean;
  version: number;
};

type ProductOperation = {
  id: number | null;
  sequenceNumber: number;
  operationType:
    | "CUTTING"
    | "TURNING"
    | "MILLING"
    | "GRINDING"
    | "DRILLING"
    | "INSPECTION";
  timePerUnitSeconds: number;
};

type ProductDetail = ProductSummary & {
  lengthMm: number | null;
  widthMm: number | null;
  heightMm: number | null;
  diameterMm: number | null;
  imageUrl: string | null;
  operations: ProductOperation[];
};
```

`ProductSummary` используется в каталоге и таблице администратора.
`ProductDetail` — в карточке и формах. Поле `materials` из Java в контракт не
входит; контейнер его отбрасывает.

### Формы изделия

```ts
type ProductForm = {
  article: string;
  title: string;
  unit: "PCS";
  description: string;
  material: string;
  lengthMm: string;   // "" или "12,5"
  widthMm: string;
  heightMm: string;
  diameterMm: string;
  imageUrl: string;
};

type ProductInput = {
  article: string;
  title: string;
  unit: "PCS";
  description: string | null;
  material: string | null;
  lengthMm: number | null;
  widthMm: number | null;
  heightMm: number | null;
  diameterMm: number | null;
  imageUrl: string | null;
};
```

`version` и `expectedVersion` **не входят** в `ProductForm`. Версию хранит
контейнер и добавляет только к запросу изменения/архивации/маршрута.

### Операции маршрута

```ts
type OperationForm = {
  clientKey: string;             // только для React key, в API не отправляется
  id: number | null;             // null — новая операция
  sequenceNumber: number;        // 1..N
  operationType: ProductOperation["operationType"];
  timePerUnitSeconds: string;    // ввод пользователя
};

type OperationInput = {
  id: number | null;
  sequenceNumber: number;        // 1..N
  operationType: ProductOperation["operationType"];
  timePerUnitSeconds: number;    // целое > 0
};
```

`clientKey` создаёт контейнер. Для существующей операции `id` сохраняется, для
новой — `null`. Порядок в массиве соответствует `sequenceNumber=1..N`.

### Сотрудник

```ts
type EmployeeRole = "MANAGER" | "PLANNER" | "ADMIN";

type Employee = {
  id: number;
  fullName: string;
  username: string;
  role: EmployeeRole;
  active: boolean;
};

type EmployeeForm = {
  fullName: string;
  username: string;
  password: string;
  role: EmployeeRole;
};
```

Роль в форме — в верхнем регистре, как в Java API. Пароль существует только в
состоянии формы и очищается после успешного создания.

### Заказчик

```ts
type CustomerForm = {
  customerName: string;
  contactPerson: string;
  phone: string;
  email: string;
};
```

## 3. Компоненты

### `components/catalog/ProductCatalog.jsx`

```ts
type ProductCatalogProps = {
  products: ProductSummary[];
  loading: boolean;
  error: string | null;
  onRetry: () => void;
  onOpenProduct: (productId: number) => void;
  onAddProduct: (productId: number) => void;
  search: string;
  onSearchChange: (value: string) => void;
};
```

- Поиск контролируемый: строка приходит из контейнера.
- Компонент фильтрует по `title` и `article` без учёта регистра.
- Пустой каталог и отсутствие совпадений — разные состояния.
- `onAddProduct` не вызывается для `active=false`; архивная карточка доступна
  для открытия.
- `error` показывается с кнопкой «Повторить», которая вызывает `onRetry`.

### `components/catalog/ProductDetails.jsx`

```ts
type ProductDetailsProps = {
  product: ProductDetail | null;
  loading: boolean;
  error: string | null;
  onRetry: () => void;
  onAddProduct: (productId: number) => void;
};
```

- `unit` отображается как «шт.».
- Размеры — с явной единицей «мм»; пустое значение — «Не указан», не `0`.
- `imageUrl` выводится только как `src` изображения. `dangerouslySetInnerHTML`
  запрещён.
- Ошибка/отсутствие изображения — нейтральная заглушка.
- Для `active=false` показывается отметка «Архив», кнопка добавления в заказ
  отсутствует или недоступна.
- Если `product=null`, `loading=false`, `error=null` — нейтральное состояние
  «Изделие не найдено» (контейнер также может передать текст ошибки для 404).

### `components/catalog/CustomerFields.jsx`

```ts
type CustomerFieldsProps = {
  value: CustomerForm;
  errors: Record<string, string>;
  disabled: boolean;
  onChange: (nextValue: CustomerForm) => void;
};
```

- Поля: `customerName`, `contactPerson`, `phone`, `email`.
- Обязательное `customerName`; хотя бы один из `phone`/`email` обязателен.
- Телефон не приводится к жёсткому российскому формату.
- Ошибки привязываются к полям; ключи: `customerName`, `contactPerson`,
  `phone`, `email`, `form`.
- `onChange` получает весь объект, а не пару `(field, value)`.

### `components/admin/ProductEditor.jsx`

```ts
type ProductEditorProps = {
  value: ProductForm;
  fieldErrors: Record<string, string>;
  busy: boolean;
  onChange: (nextValue: ProductForm) => void;
  onSubmit: (value: ProductInput) => void;
  onCancel: () => void;
};
```

- Поля: `article`, `title`, `unit`, `description`, `material`, размеры,
  `imageUrl`.
- `unit` фиксирован `PCS` / «шт.»; дробные количества не вводятся.
- Обязательные `article`, `title`, `unit`.
- Размеры — положительное число или пусто; запятая нормализуется; пустое
  значение не превращается в `0`.
- Компонент выполняет локальную проверку и вызывает `onSubmit` только с
  валидным `ProductInput`.
- `fieldErrors` может содержать ключи полей и `form`.
- `busy=true` блокирует поля и кнопки; повторный submit невозможен.

### `components/admin/ProductRouteEditor.jsx`

```ts
type ProductRouteEditorProps = {
  operations: OperationForm[];
  fieldErrors: Record<string, string>;
  busy: boolean;
  onChange: (nextOperations: OperationForm[]) => void;
  onSave: (operations: OperationInput[]) => void;
};
```

- Тип операции — один из шести значений `ProductOperation["operationType"]`.
- Можно добавить, удалить и переместить строку.
- При отправке `sequenceNumber` пересчитывается как `1..N`, `id` сохраняется
  для существующей строки и равен `null` для новой.
- `timePerUnitSeconds` — целое > 0, подпись «секунд на одну штуку».
- Компонент не умножает норматив на количество и не пересчитывает заказы.
- Ключи ошибок: `operations`, `operations.{index}.sequenceNumber`,
  `operations.{index}.operationType`, `operations.{index}.timePerUnitSeconds`,
  `form`.
- `busy=true` блокирует изменение и повторное сохранение.

### `components/admin/AdminProductsTable.jsx`

```ts
type AdminProductsTableProps = {
  products: ProductSummary[];
  loading: boolean;
  error: string | null;
  busyIds: number[];
  onEdit: (productId: number) => void;
  onEditRoute: (productId: number) => void;
  onArchive: (product: ProductSummary) => void;
  onRetry: () => void;
};
```

- Показывает артикул, единицу, активность и действия.
- Архивный товар остаётся видимым с отметкой; повторная архивация недоступна.
- `onArchive` получает изделие, чтобы контейнер взял актуальную `version`.
- Архивация не выглядит как физическое удаление.

### `components/admin/EmployeeEditor.jsx`

```ts
type EmployeeEditorProps = {
  value: EmployeeForm;
  fieldErrors: Record<string, string>;
  busy: boolean;
  onChange: (nextValue: EmployeeForm) => void;
  onSubmit: (value: EmployeeForm) => void;
};
```

- Поля: ФИО, username, пароль, роль `MANAGER | PLANNER | ADMIN`.
- Пароль не выводится обратно в открытом виде после отправки.
- Ошибки — по ключам `fullName`, `username`, `password`, `role`, `form`.
- `busy=true` блокирует повторную отправку.

### `components/admin/EmployeesTable.jsx`

```ts
type EmployeesTableProps = {
  employees: Employee[];
  loading: boolean;
  error: string | null;
  onRetry: () => void;
};
```

- Показывает ФИО, login, роль, активность.
- Пароли, хеши и JWT не отображаются.

### `components/admin/ConfirmActionDialog.jsx`

```ts
type ConfirmActionDialogProps = {
  open: boolean;
  title: string;
  description: string;
  busy: boolean;
  onConfirm: () => void;
  onCancel: () => void;
};
```

- Доступен с клавиатуры.
- После закрытия фокус возвращается в кнопку, которая открыла диалог.
- `busy=true` блокирует подтверждение и отмену.
- Для архивации текст явно говорит об архивировании, а не удалении.

## 4. Преобразование DTO

Контейнер сам приводит ответ Java к типу компонента:

- `materials` отбрасывается;
- `unit` всегда `PCS`;
- `description`, `material`, `imageUrl` могут быть `null`;
- размеры из JSON-чисел превращаются в строки для `ProductForm` через
  `String(value)`; `null` → `""`;
- при отправке пустые строки размеров → `null`, запятая → точка, затем
  `Number`;
- `operations` из ответа копируются с `clientKey` (например,
  `existing-${id}` / `new-${counter}`), `timePerUnitSeconds` → строка;
- при отправке `clientKey` удаляется, `timePerUnitSeconds` приводится к
  целому числу, `sequenceNumber` пересчитывается;
- `expectedVersion` добавляется только в запросы update/archive/operations и
  берётся из последнего ответа сервера.

Ошибки полей от Java могут приходить в формате
`operations[0].timePerUnitSeconds`; контейнер нормализует их к
`operations.0.timePerUnitSeconds`.

## 5. Временные заглушки

До появления компонентов #65 контейнеры используют заглушки из
`src/pages/_stubs/`. Заглушки обязаны иметь те же имена, props и default export,
что и будущие компоненты. Они не содержат API-вызовов и удаляются после
подключения #65.

## 6. Изменение контракта

- Изменения только обратно совместимые: новые props — необязательные, старые
  имена и сигнатуры сохраняются.
- Перед изменением обновляется этот документ и проверяются контейнеры.
- Если компонент #65 пришёл с другим интерфейсом, адаптируется контейнер, а не
  чужой компонент.
- Компоненты #66/#68 (станки, календарь, загрузка, уведомления) в этот контракт
  не входят: их интерфейс описан в `components-contract-66.md`.

## 7. Пример использования

```jsx
import ProductCatalog from "../components/catalog/ProductCatalog";

<ProductCatalog
  products={[
    {
      id: 3,
      article: "SHAFT-020",
      title: "Вал приводной",
      unit: "PCS",
      description: "Вал для передачи крутящего момента",
      material: "Сталь 45",
      active: true,
      version: 2,
    },
  ]}
  loading={false}
  error={null}
  onRetry={() => {}}
  onOpenProduct={(id) => navigate(`/products/${id}`)}
  onAddProduct={(id) => navigate("/orders/new", { state: { productId: id } })}
  search=""
  onSearchChange={() => {}}
/>
```
