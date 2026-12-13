# Контракт компонентов #66 (v1)

Контракт станков, календарей, загрузки и уведомлений для задач #66 и #68.
Контейнеры, API, хуки и преобразование DTO — Ручкина, визуальные компоненты — Проценко.
Документ сохраняется как справочник интерфейсов; актуальные props сверяйте
с реализацией в `src/components/` и вызовами из `src/pages/`.

Документ фиксирует **интерфейс**, а не внутреннее устройство компонентов.
Компоненты не выполняют `fetch`, не читают токены, не используют роутинг, не
запускают polling и не пишут в `localStorage`. Данные, загрузку, ошибки и
команды передаёт контейнер.

## 1. Общие правила

- Каждый компонент — **default export** из пути раздела 3.
- Компоненты #66 живут в `src/components/admin/`, `src/components/equipment/`,
  `src/components/notifications/` и принадлежат Проценко.
- `error` — строка для пользователя либо `null`.
- `fieldErrors` — `Record<string, string>`; ключи перечислены у компонента.
- `busyIds` — массив `id`; строки вне массива доступны для действий.
- Приоритет состояний: `loading=true` → загрузка; иначе `error` → ошибка;
  иначе пустые данные → пустое состояние; иначе данные.
- Компонент не меняет props. Любое изменение — только через callback.
- Компонент не придумывает статусы и не подтверждает команды локально:
  после успешной мутации контейнер перечитывает серверное состояние.

## 2. Данные

### Станки

```ts
type OperationType =
  | "CUTTING"
  | "TURNING"
  | "MILLING"
  | "GRINDING"
  | "DRILLING"
  | "INSPECTION";

type WorkCenter = {
  id: number;
  code: string;
  title: string;
  active: boolean;
  operationTypes: OperationType[];
  version: number;
  archivedAt: string | null; // RFC3339 или null
};

type WorkCenterForm = {
  code: string;
  title: string;
  operationTypes: OperationType[];
};

type WorkCenterUpdateInput = WorkCenterForm & {
  expectedVersion: number;
  commandId: string;
};

type WorkCenterArchiveInput = {
  expectedVersion: number;
  commandId: string;
};
```

`version` и `expectedVersion` **не входят** в `WorkCenterForm`. Версию хранит
контейнер и добавляет только к update/archive/calendar-запросам. `active`
обычным checkbox не меняется: отключение — только явная архивация.

### Календарь

```ts
type DayOfWeek = 1 | 2 | 3 | 4 | 5 | 6 | 7; // Пн=1, Вс=7

type CalendarDayForm = {
  dayOfWeek: DayOfWeek;
  startTime: string; // "HH:mm"
  endTime: string;   // "HH:mm"
};

type CalendarForm = {
  effectiveFrom: string; // YYYY-MM-DD
  days: CalendarDayForm[];
};

type CalendarChangeInput = {
  commandId: string;
  expectedVersion: number;
  effectiveFrom: string;
  days: CalendarDayForm[];
};

type AffectedPlan = {
  planId: number;
  orderId: number;
  reason: string;
};

type CalendarPreview = {
  workCenterId: number;
  expectedVersion: number;
  affectedPlans: AffectedPlan[];
};

type CalendarApplyResult = {
  workCenterId: number;
  version: number;
  planningRevision: number;
  affectedPlans: AffectedPlan[];
  changeIds: Array<string | number>;
};

type WorkCenterCalendar = {
  workCenterId: number;
  version: number;
  timezone: string;
  effectiveFrom?: string; // если Java вернула дату версии
  days: CalendarDayForm[];
};
```

- Отсутствие дня в `days` — выходной; `days=[]` — полностью нерабочая неделя
  (компонент показывает явное предупреждение).
- `effectiveFrom` обязателен и не раньше сегодняшней даты Europe/Moscow.
- Время строго `startTime < endTime`; ночные смены не поддерживаются.

### Загрузка и Гант

```ts
type UtilizationTotals = {
  availableSeconds: number;
  acceptedSeconds: number;
  proposedSeconds: number;
  freeSeconds: number;
  utilizationPercent: number | null; // null при нулевом фонде
};

type UtilizationWorkCenterRow = UtilizationTotals & {
  workCenterId: number;
  workCenterCode: string;
  workCenterTitle: string;
};

type UtilizationDay = UtilizationTotals & {
  date: string; // YYYY-MM-DD в timezone проекта
};

type Utilization = {
  from: string; // RFC3339
  to: string;   // RFC3339, исключающая граница
  timezone: string;
  planningRevision: number;
  calculatedAt: string;
  workCenters: UtilizationWorkCenterRow[];
  totals: UtilizationTotals;
};

type UtilizationDays = {
  workCenterId: number;
  workCenterCode: string;
  workCenterTitle: string;
  from: string;
  to: string;
  timezone: string;
  planningRevision: number;
  calculatedAt: string;
  days: UtilizationDay[];
  totals: UtilizationTotals;
};

type AvailabilityInterval = {
  startAt: string; // RFC3339 со смещением
  endAt: string;
};

type ScheduleOperation = {
  scheduledOperationId: number;
  orderId: number;
  orderItemId: number;
  productId: number;
  operationType: OperationType;
  sequenceNumber: number;
  startAt: string;
  finishAt: string;
  planStatus: "PROPOSED" | "ACCEPTED";
};

type ScheduleWorkCenter = {
  workCenterId: number;
  workCenterCode: string;
  workCenterTitle: string;
  workingIntervals: AvailabilityInterval[];
  operations: ScheduleOperation[];
};

type EquipmentSchedule = {
  from: string;
  to: string;
  timezone: string;
  planningRevision: number;
  calculatedAt: string;
  workCenters: ScheduleWorkCenter[];
};
```

`utilizationPercent` — только для отображения. Фронт **не** считает смены, не
пересчитывает проценты и не усредняет их по дням. Секунды форматируются в часы
с двумя знаками только в компоненте.

### Заказ и уведомления

```ts
type PlanStatus =
  | "PROPOSED"
  | "ACCEPTED"
  | "REJECTED"
  | "CANCELLED"
  | "INVALIDATED";

type OrderPlanningFlags = {
  planStatus: PlanStatus;
  planInvalidatedAt: string | null;
  planInvalidationReason: string | null;
  canRecalculate: boolean;
  requiresDateReagreement: boolean;
};

type Notification = {
  id: number;
  orderId: number;
  type: "PLAN_INVALIDATED" | "ORDER_DATE_CHANGED";
  reason: string;
  oldFinishAt: string | null;
  newFinishAt: string | null;
  createdAt: string;
  readAt: string | null;
};
```

`INVALIDATED` — терминальный статус. Прежний `plannedFinishAt` показывается с
пометкой «устарел», но не выдаётся за новый срок. Если новый план ещё не
рассчитан, `newFinishAt=null` и компонент пишет «Новый срок ещё не рассчитан».

## 3. Компоненты

### `components/admin/WorkCentersTable.jsx`

```ts
type WorkCentersTableProps = {
  workCenters: WorkCenter[];
  loading: boolean;
  error: string | null;
  busyIds: number[];
  onRetry: () => void;
  onEdit: (workCenterId: number) => void;
  onCalendar: (workCenterId: number) => void;
  onArchive: (workCenter: WorkCenter) => void;
};
```

- Колонки: код, название, поддерживаемые операции, active, version, действия.
- Архивный станок остаётся видимым с отметкой; повторная архивация недоступна.
- `onArchive` получает станок, чтобы контейнер взял актуальную `version`.

### `components/admin/WorkCenterEditor.jsx`

```ts
type WorkCenterEditorProps = {
  value: WorkCenterForm;
  fieldErrors: Record<string, string>;
  busy: boolean;
  onChange: (nextValue: WorkCenterForm) => void;
  onSubmit: (value: WorkCenterForm) => void;
  onCancel: () => void;
};
```

- Поля: `code`, `title`, `operationTypes` (множественный выбор шести enum).
- Обязательны непустые `code`, `title` и хотя бы один тип операции.
- `active` не меняется обычным checkbox.
- Ключи ошибок: `code`, `title`, `operationTypes`, `form`.
- `busy=true` блокирует поля и повторную отправку.

### `components/admin/CalendarEditor.jsx`

```ts
type CalendarEditorProps = {
  value: CalendarForm;
  version: number;
  busy: boolean;
  fieldErrors: Record<string, string>;
  onChange: (nextValue: CalendarForm) => void;
  onPreview: (value: CalendarForm) => void;
};
```

- Таблица Пн–Вс: работает/выходной, начало, конец.
- `days=[]` — полностью нерабочая неделя, показывается предупреждение.
- `effectiveFrom` не раньше сегодняшней даты МСК.
- `startTime < endTime`; ночные смены запрещены.
- Компонент только запрашивает preview. Применение — отдельно, через
  `ScheduleImpactDialog`; сам календарь не сохраняет.

### `components/admin/ScheduleImpactDialog.jsx`

```ts
type ScheduleImpactDialogProps = {
  open: boolean;
  affectedPlans: AffectedPlan[];
  busy: boolean;
  error: string | null;
  onApply: () => void;
  onCancel: () => void;
};
```

- Таблица `planId` / `orderId` / `reason`.
- `affectedPlans=[]` → «Действующие планы не нарушаются».
- Применение — только отдельной кнопкой после preview.
- `error` показывает серверный 409 (`VERSION_CONFLICT`,
  `PLAN_ALREADY_STARTED`, `ACTIVE_PLANS_AFFECTED`,
  `IDEMPOTENCY_KEY_REUSED`) без автоповтора.
- Доступен с клавиатуры; после закрытия фокус возвращается на кнопку preview.

### `components/equipment/EquipmentPeriodFilter.jsx`

```ts
type PeriodFilterValue = {
  from: string;  // YYYY-MM-DD, календарная дата
  to: string;    // YYYY-MM-DD, календарная дата, включительно
  workCenterId: string;  // "" = все станки
  operationType: string; // "" = все типы
};

type EquipmentPeriodFilterProps = {
  value: PeriodFilterValue;
  workCenters: WorkCenter[];
  busy: boolean;
  onChange: (nextValue: PeriodFilterValue) => void;
  onApply: () => void;
};
```

- Подпись «Даты включительно, время МСК».
- Запросы отправляются по «Применить», не на каждый символ.
- В API даты преобразует контейнер: `from` → `00:00:00+03:00` выбранного дня,
  `to` → `00:00:00+03:00` следующего дня.

### `components/equipment/EquipmentLoadTable.jsx`

```ts
type EquipmentLoadTableProps = {
  rows: UtilizationWorkCenterRow[];
  totals: UtilizationTotals | null;
  loading: boolean;
  error: string | null;
  onRetry: () => void;
  onOpenDays: (workCenterId: number) => void;
};
```

- Колонки: станок, фонд, утверждено, предварительный резерв, свободно, процент.
- Секунды → часы с двумя знаками только для отображения.
- `utilizationPercent=null` → «—», не `0%`.
- Пустой список и ошибка — разные состояния.

### `components/equipment/EquipmentGantt.jsx`

```ts
type EquipmentGanttProps = {
  schedule: EquipmentSchedule | null;
  timezone: string;
  onOpenOrder: (orderId: number) => void;
};
```

- **Все** станки и заказы за период, разделение по дням, общий масштаб дня.
- Нерабочие интервалы — фоном.
- Цвет стабилен по `orderId`; `ACCEPTED` — сплошной, `PROPOSED` — штриховка
  или контур; статус различим не только цветом, есть легенда.
- Дата и время — явно в `timezone` проекта (Europe/Moscow), не в зоне браузера.
- Интервал через полночь делится для отображения; `scheduledOperationId`
  сохраняется.
- Клавиатурный фокус и tooltip: заказ, станок, операция, начало/конец, статус.
- Переход — `onOpenOrder(orderId)`.
- Существующий `components/orders/PlanGantt.jsx` не подменяется; общая геометрия
  выносится в `utils/equipmentTimeline.js` (файл Проценко).

### `components/equipment/EquipmentDaysTable.jsx`

```ts
type EquipmentDaysTableProps = {
  days: UtilizationDay[];
  loading: boolean;
  error: string | null;
  onRetry: () => void;
};
```

- Детализация выбранного станка по дням.
- Все операции станка не сваливаются в общую таблицу.

### `components/notifications/PlanInvalidatedBanner.jsx`

```ts
type PlanInvalidatedBannerProps = {
  planStatus: PlanStatus;
  reason: string | null;
  oldFinishAt: string | null;
  newFinishAt: string | null;
  busy: boolean;
  onRecalculate?: () => void; // только у планировщика
};
```

- `planStatus !== "INVALIDATED"` → ничего не рендерит.
- Текст: «План недействителен, требуется пересчёт», причина, прежний прогноз с
  пометкой «устарел».
- Кнопка пересчёта только при переданном `onRecalculate`.
- Менеджер кнопку не видит.

### `components/notifications/NotificationList.jsx`

```ts
type NotificationListProps = {
  items: Notification[];
  loading: boolean;
  error: string | null;
  busyIds: number[];
  onRetry: () => void;
  onRead: (notificationId: number) => void;
  onOpenOrder: (orderId: number) => void;
};
```

- Показывает заказ, причину, старый/новый срок, время, прочитано/не прочитано.
- Если нового плана ещё нет — «Новый срок ещё не рассчитан», не `null` и не
  `Invalid Date`.
- Прочитанное уведомление не выглядит как непрочитанное; повторная отметка
  недоступна.

## 4. Преобразование и отображение

Контейнер (Ручкина) отвечает за:

- `from`/`to` для API: даты включительно → `00:00:00+03:00` начала `from` и
  `00:00:00+03:00` следующего дня после `to`; сборка через `URLSearchParams`
  (`+03:00` → `%2B03:00`); без локальной полуночи браузера; максимум 366 суток.
- `commandId` через `crypto.randomUUID()`: один ключ на подготовленное тело,
  сохраняется при ручном повторе после потери ответа; при изменении тела —
  новый ключ.
- Preview обязателен перед apply; любое изменение полей календаря сбрасывает
  preview.
- После успешного apply/архивации — перечитать станок, календарь и затронутые
  заказы; не имитировать статус локально.
- Разные `planningRevision` у Ганта и таблицы не объединяются: показать «Данные
  изменились, обновите» и перечитать ограниченно.
- `SCHEDULE_INCONSISTENT` — показать диагностику и не рисовать проценты.
- Списки заказов обновлять при возвращении с карточки и после мутаций.

Компонент отвечает только за отображение и локальную валидацию формы.

## 5. Временные заглушки

До появления компонентов #66 контейнеры используют заглушки из
`src/pages/_stubs/`. Имена, props и default export совпадают с будущими
компонентами. Заглушки не содержат API-вызовов и удаляются после подключения
#66.

| Будущий путь | Временная заглушка |
| --- | --- |
| `components/admin/WorkCentersTable.jsx` | `pages/_stubs/WorkCentersTable.jsx` |
| `components/admin/WorkCenterEditor.jsx` | `pages/_stubs/WorkCenterEditor.jsx` |
| `components/admin/CalendarEditor.jsx` | `pages/_stubs/CalendarEditor.jsx` |
| `components/admin/ScheduleImpactDialog.jsx` | `pages/_stubs/ScheduleImpactDialog.jsx` |
| `components/equipment/EquipmentPeriodFilter.jsx` | `pages/_stubs/EquipmentPeriodFilter.jsx` |
| `components/equipment/EquipmentLoadTable.jsx` | `pages/_stubs/EquipmentLoadTable.jsx` |
| `components/equipment/EquipmentGantt.jsx` | `pages/_stubs/EquipmentGantt.jsx` |
| `components/equipment/EquipmentDaysTable.jsx` | `pages/_stubs/EquipmentDaysTable.jsx` |
| `components/notifications/PlanInvalidatedBanner.jsx` | `pages/_stubs/PlanInvalidatedBanner.jsx` |
| `components/notifications/NotificationList.jsx` | `pages/_stubs/NotificationList.jsx` |

## 6. Изменение контракта

- Изменения только обратно совместимые: новые props — необязательные.
- Перед изменением обновляются этот документ и контейнеры.
- Если компонент #66 пришёл с другим интерфейсом, адаптируется контейнер, а не
  чужой компонент.
- Компоненты #65 описаны в `components-contract.md`.
