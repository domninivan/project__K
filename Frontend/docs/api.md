# Описание API (Java backend)

Базовый адрес Java backend: `http://localhost:8080`.
Из frontend все запросы идут через прокси Vite по относительным адресам
(`/api/...`), префикс `/api` сохраняется.

## Используемые методы

| Метод  | Адрес               | Назначение                          |
| ------ | ------------------- | ----------------------------------- |
| GET    | `/api/products`     | Получить активный каталог изделий   |
| GET    | `/api/products/{id}` | Получить карточку изделия с маршрутом |
| GET    | `/api/orders`       | Получить список заказов             |
| GET    | `/api/orders/{id}`  | Получить заказ по id                |
| POST   | `/api/orders`       | Создать заказ                       |
| DELETE | `/api/orders/{id}`  | Отменить заказ (переводит в `CANCELLED`) |
| GET    | `/api/admin/products?includeInactive=true` | Все изделия, включая архивные |
| POST   | `/api/admin/products` | Создать изделие                   |
| PUT    | `/api/admin/products/{id}` | Изменить изделие             |
| POST   | `/api/admin/products/{id}/archive` | Архивировать изделие  |
| PUT    | `/api/admin/products/{id}/operations` | Заменить маршрут  |
| GET    | `/api/admin/users`  | Список сотрудников                  |
| POST   | `/api/admin/users`  | Создать сотрудника                  |
| GET    | `/api/admin/work-centers?includeInactive=true` | Станки, включая архивные |
| GET    | `/api/admin/work-centers/{id}` | Карточка станка и версия |
| POST   | `/api/admin/work-centers` | Создать станок                |
| PUT    | `/api/admin/work-centers/{id}` | Изменить станок           |
| POST   | `/api/admin/work-centers/{id}/archive` | Архивировать станок |
| GET    | `/api/admin/work-centers/{id}/schedule?on=YYYY-MM-DD` | Версия календаря на дату |
| POST   | `/api/admin/work-centers/{id}/schedule/preview` | Preview последствий |
| PUT    | `/api/admin/work-centers/{id}/schedule` | Применить календарь |
| GET    | `/api/planner/work-centers` | Станки для планировщика |
| GET    | `/api/planner/schedule` | Общий Гант за период |
| GET    | `/api/planner/utilization` | Загрузка за период |
| GET    | `/api/planner/work-centers/{id}/utilization/days` | Загрузка станка по дням |
| POST   | `/api/planner/orders/{orderId}/recalculate` | Пересчёт INVALIDATED-плана |
| GET    | `/api/notifications` | Сохранённые уведомления |
| GET    | `/api/notifications/unread-count` | Число непрочитанных |
| POST   | `/api/notifications/{id}/read` | Отметить уведомление прочитанным |

## Создание заказа

Примеры ниже иллюстрируют контракт, а не содержимое seed. Дату `dueDate` при
проверке выбирайте не раньше текущей даты тестового сервера, ID изделий — из
его активного каталога. Текущие роли интерфейса: MANAGER, PLANNER и ADMIN.
Заказчик хранится в `customer` и отдельной ролью входа не является.

`POST /api/orders`

Тело запроса:

```json
{
  "dueDate": "2099-01-01",
  "comment": "Тестовый заказ",
  "customer": {
    "customerName": "ООО «Редуктор»",
    "contactPerson": "Петров Илья Николаевич",
    "phone": "+7 (495) 123-45-67",
    "email": "petrov@reduktor.example"
  },
  "items": [
    { "productId": 1, "quantity": 10 },
    { "productId": 2, "quantity": 5 }
  ]
}
```

| Поле          | Тип      | Правила                                |
| ------------- | -------- | -------------------------------------- |
| `dueDate`     | string   | `YYYY-MM-DD`, обязательное, не в прошлом (`@FutureOrPresent`) |
| `comment`     | string   | необязательное, до 200 символов        |
| `customer`    | object   | обязательное                           |
| `customer.customerName` | string | обязательное, до 200 символов |
| `customer.contactPerson` | string | необязательное, до 200 символов |
| `customer.phone` | string | необязательное, до 50 символов; нужен телефон или email |
| `customer.email` | string | необязательное, корректный email до 254 символов |
| `items`       | array    | обязательное, непустое                 |
| `items[].productId` | number | обязательное, положительное; изделие должно быть активным |
| `items[].quantity`  | number | обязательное, целое положительное   |

Не передаются (формирует сервер): `id` заказа, `id` позиции, название
изделия, `managerId`, `managerName`, `status`, `priority`, `createdAt`.
Менеджер определяется по JWT текущего пользователя.

### Объединение одинаковых изделий

Сервер объединяет позиции с одинаковым `productId` и суммирует количество.
Например, две позиции `{ productId: 1, quantity: 10 }` и
`{ productId: 1, quantity: 5 }` дают одну позицию `{ productId: 1, quantity: 15 }`.

## Структуры ответов

### Изделие (`GET /api/products` → массив)

```json
[
  {
    "id": 1,
    "article": "SHAFT-020",
    "title": "Вал приводной",
    "unit": "PCS",
    "description": "Деталь для передачи крутящего момента",
    "material": "Сталь 45",
    "lengthMm": 320.0,
    "widthMm": null,
    "heightMm": null,
    "diameterMm": 40.0,
    "imageUrl": null,
    "active": true,
    "version": 2
  }
]
```

`GET /api/products` возвращает только активные изделия. Поля `description`,
`material`, размеры и `imageUrl` могут быть `null`.

### Карточка изделия (`GET /api/products/{id}`)

Дополнительно содержит `operations` и `materials`:

```json
{
  "id": 1,
  "article": "SHAFT-020",
  "title": "Вал приводной",
  "unit": "PCS",
  "version": 2,
  "operations": [
    { "id": 10, "sequenceNumber": 1, "operationType": "TURNING", "timePerUnitSeconds": 180 }
  ],
  "materials": []
}
```

`materials` во frontend не используется. Типы операций: `CUTTING`, `TURNING`,
`MILLING`, `GRINDING`, `DRILLING`, `INSPECTION`.

### Заказ (`GET /api/orders`, `POST /api/orders`, `DELETE /api/orders/{id}`)

```json
{
  "id": 3,
  "managerId": 5,
  "managerName": "Демидов Алексей Сергеевич",
  "customer": {
    "customerName": "ООО «Редуктор»",
    "contactPerson": "Петров Илья Николаевич",
    "phone": "+7 (495) 123-45-67",
    "email": "petrov@reduktor.example"
  },
  "dueDate": "2099-01-01",
  "priority": "MEDIUM",
  "status": "NEW",
  "createdAt": "2026-11-13T12:00:00",
  "comment": "Тестовый заказ",
  "items": [
    { "id": 7, "productId": 1, "productTitle": "Вал приводной", "quantity": 10 }
  ]
}
```

`managerName` — имя менеджера, создавшего заказ; `customer` — заказчик.
Frontend показывает их отдельно и не отправляет `managerId` при создании.

Значения `priority`: `HIGH`, `MEDIUM`, `LOW`.
Значения `status`: `NEW`, `READY_FOR_PLANNING`, `PLAN_PROPOSED`, `PLANNED`,
`IN_PRODUCTION`, `COMPLETED`, `CANCELLED`.

## Фактические HTTP-статусы

| Метод  | Успех | Описание                                    |
| ------ | ----- | ------------------------------------------- |
| GET    | 200   | каталог / список заказов                    |
| POST `/api/orders` | **200** | заказ создан (не 201)        |
| POST `/api/admin/products`, `/api/admin/users` | 201 | сущность создана |
| DELETE | **200** | заказ со статусом `CANCELLED` (тело есть) |
| —      | 400   | ошибка валидации (например, дата в прошлом, пустые позиции) |
| —      | 404   | заказ/изделие не найдено                    |
| —      | 409   | конфликт версии, занятый логин или дубль артикула |

Успех проверяется через `response.ok`, а не по конкретному коду.

## Отмена заказа

`DELETE /api/orders/{id}` **не удаляет** запись, а переводит её в статус
`CANCELLED` и возвращает обновлённый заказ. Строку в списке нужно заменять
объектом из ответа, а не удалять. Повторная отмена уже отменённого заказа
возвращает его без изменений.

Отмена доступна MANAGER для своего заказа до согласия на предложенный срок.
После согласия или в другом недопустимом состоянии возвращается 409.
PLANNER использует отдельный `POST /api/planner/orders/{orderId}/cancel-plan`
для отмены плана до начала производства.

## Расчёт и согласование срока

| Метод | Роль | Тело / результат |
| --- | --- | --- |
| `POST /api/planner/orders/{orderId}` | PLANNER | Без тела; возвращает рассчитанный план |
| `GET /api/planner/orders/{orderId}` | PLANNER | Текущий план заказа; 404, если его нет |
| `POST /api/planner/orders/{orderId}/date-proposal` | PLANNER | `{planId, comment}`; предложение срока по текущему плану |
| `POST /api/orders/{orderId}/date-response` | MANAGER, свой заказ | `{planId, accepted, comment}`; принятие или отклонение предложения |
| `POST /api/planner/plans/{planId}/accept` | PLANNER | Без тела; утверждение требует согласия менеджера на тот же план |
| `POST /api/planner/plans/{planId}/reject` | PLANNER | Без тела; отказ от плана в разрешённом состоянии |
| `POST /api/planner/orders/{orderId}/cancel-plan` | PLANNER | Без тела; отмена плана до начала производства |

`planId` — положительный ID Go-плана, `orderId` — ID заказа Java; они не
взаимозаменяемы. Комментарий предложения/ответа необязателен, до 500 символов.
Ответ предложения/согласования — обновлённый заказ. Поле `clientResponse`
сохраняет историческое техническое имя ответа менеджера, не отдельную роль.
Поля заказа также включают `calculationState`, `planId`, `planStatus`,
`plannedFinishAt`, `proposalPlanId`, `proposedDate`, `proposalStatus`,
`proposalComment`, `proposedAt`, `respondedAt`, `agreedDate` и `cancellationState`.
Frontend использует серверные признаки доступности действий и перечитывает
заказ при конфликте, не повторяя POST автоматически. Для INVALIDATED применяется
отдельный пересчёт, описанный ниже.

## Администрирование изделий

Доступно роли `ADMIN`.

`POST /api/admin/products` создаёт изделие; `expectedVersion` при создании не
передаётся. `PUT /api/admin/products/{id}` изменяет карточку и требует
`expectedVersion` из последнего ответа сервера. Успешное изменение увеличивает
`version`.

```json
{
  "article": "SHAFT-020",
  "title": "Вал приводной",
  "unit": "PCS",
  "description": "Деталь для передачи крутящего момента",
  "material": "Сталь 45",
  "lengthMm": 320.0,
  "widthMm": null,
  "heightMm": null,
  "diameterMm": 40.0,
  "imageUrl": null,
  "expectedVersion": 2
}
```

`POST /api/admin/products/{id}/archive` принимает
`{ "expectedVersion": 2 }`. Архивирование не удаляет изделие: оно исчезает из
активного каталога и выбора нового заказа, но остаётся в старых заказах.

`PUT /api/admin/products/{id}/operations` полностью заменяет маршрут:

```json
{
  "expectedVersion": 2,
  "operations": [
    { "id": 10, "sequenceNumber": 1, "operationType": "TURNING", "timePerUnitSeconds": 180 },
    { "id": null, "sequenceNumber": 2, "operationType": "INSPECTION", "timePerUnitSeconds": 60 }
  ]
}
```

При `409` фронтенд не повторяет изменение автоматически и сохраняет введённые
данные; пользователь должен обновить карточку и повторить действие.

## Сотрудники

Доступно роли `ADMIN`.

`GET /api/admin/users` возвращает массив:

```json
[
  { "id": 5, "fullName": "Демидов Алексей Сергеевич", "username": "manager", "role": "MANAGER", "active": true }
]
```

`POST /api/admin/users` создаёт сотрудника:

```json
{
  "fullName": "Иванова Мария Петровна",
  "username": "planner2",
  "password": "пароль не короче 8 символов",
  "role": "PLANNER"
}
```

Роли формы: `MANAGER`, `PLANNER`, `ADMIN`. Пароль передаётся только в теле
запроса, не выводится повторно и не сохраняется приложением. При занятом
логине сервер отвечает `409` с кодом `USERNAME_TAKEN`.

## Станки и версионный календарь

Доступно роли `ADMIN`. Контракт реализован в Java `AdminEquipmentController`
и передаёт команды Go. Frontend обращается к Java и не вызывает Go напрямую.

```json
{
  "id": 3,
  "code": "CNC-01",
  "title": "Токарный станок",
  "active": true,
  "operationTypes": ["TURNING", "DRILLING"],
  "version": 4,
  "archivedAt": null
}
```

- Создание: `POST /api/admin/work-centers`
  `{ "code": "CNC-01", "title": "Токарный станок", "operationTypes": ["TURNING"] }`.
- Изменение: `PUT /api/admin/work-centers/{id}`
  `{ "code": "...", "title": "...", "operationTypes": ["..."], "expectedVersion": 4, "commandId": "UUID" }`.
- Архивация: `POST /api/admin/work-centers/{id}/archive`
  `{ "expectedVersion": 4, "commandId": "UUID" }`. Физического удаления нет.

Календарь — версии недельного расписания. `GET .../schedule?on=YYYY-MM-DD`
возвращает версию, действующую **на выбранную дату**, а не будущий шаблон:
`{ workCenterId, version, timezone, effectiveFrom?, days: [{ dayOfWeek, startTime, endTime }] }`.
`dayOfWeek`: Пн=1 … Вс=7; отсутствие дня — выходной; `days=[]` — полностью
нерабочая неделя; ночные смены не поддерживаются.

Preview и apply принимают одинаковое тело:

```json
{
  "commandId": "11111111-1111-4111-8111-111111111111",
  "expectedVersion": 3,
  "effectiveFrom": "2026-12-15",
  "days": [{ "dayOfWeek": 1, "startTime": "09:00", "endTime": "13:00" }]
}
```

- `POST .../schedule/preview` → `{ workCenterId, expectedVersion, affectedPlans: [{ planId, orderId, reason }] }`, ничего не записывает.
- `PUT .../schedule` → `{ workCenterId, version, planningRevision, affectedPlans, changeIds }`.
- Preview обязателен перед apply. Любое изменение полей сбрасывает preview.
- `commandId` создаётся один раз на подготовленное тело (`crypto.randomUUID()`) и
  сохраняется при ручном повторе после потери ответа; при изменении тела — новый.
- 409 не повторяется автоматически. Коды: `VERSION_CONFLICT`,
  `PLAN_ALREADY_STARTED`, `ACTIVE_PLANS_AFFECTED`, `IDEMPOTENCY_KEY_REUSED`,
  `SCHEDULE_INCONSISTENT`.

## Общая загрузка и Гант

Доступно роли `PLANNER`.

```
GET /api/planner/utilization?from=...&to=...&workCenterId=&operationType=
GET /api/planner/schedule?from=...&to=...
GET /api/planner/work-centers/{id}/utilization/days?from=...&to=...
```

`from`/`to` — RFC3339. `to` — **исключающая** граница. UI показывает обе даты
включительно: период 14–20 декабря отправляется как
`from=2026-12-14T00:00:00+03:00`, `to=2026-12-21T00:00:00+03:00`.
Строка собирается через `URLSearchParams`, поэтому `+03:00` не становится
пробелом. Локальная полночь браузера не используется, максимум 366 суток.

```json
{
  "from": "2026-12-14T00:00:00+03:00",
  "to": "2026-12-21T00:00:00+03:00",
  "timezone": "Europe/Moscow",
  "planningRevision": 18,
  "calculatedAt": "2026-12-13T12:00:00+03:00",
  "workCenters": [
    {
      "workCenterId": 3,
      "workCenterCode": "CNC-01",
      "workCenterTitle": "Токарный станок",
      "availableSeconds": 144000,
      "acceptedSeconds": 100800,
      "proposedSeconds": 28800,
      "freeSeconds": 14400,
      "utilizationPercent": 90.0
    }
  ],
  "totals": {
    "availableSeconds": 144000,
    "acceptedSeconds": 100800,
    "proposedSeconds": 28800,
    "freeSeconds": 14400,
    "utilizationPercent": 90.0
  }
}
```

`utilizationPercent=null` при нулевом фонде. Frontend только форматирует
секунды в часы и показывает процент с сервера: не считает смены и не усредняет
проценты. `GET .../utilization/days` возвращает `days: [{ date, ... }]` и
`totals`. Разные `planningRevision` у Ганта и таблицы не объединяются: UI
показывает «Данные изменились, обновите» и делает ограниченный повтор.
`SCHEDULE_INCONSISTENT` показывается как диагностика; проценты не рисуются.

## Пересчёт INVALIDATED-плана

`POST /api/planner/orders/{orderId}/recalculate`

```json
{
  "previousPlanId": 12,
  "commandId": "22222222-2222-4222-8222-222222222222"
}
```

Java сама подставляет `PlanningRequest` из своего снимка; frontend не отправляет
нормативы и не строит маршрут. Ответ — новый `ProductionPlanResponse` (с
`replacesPlanId`), после чего перечитываются и план, и заказ.

Карточка заказа Java содержит `planStatus: "INVALIDATED"`,
`invalidatedAt`, `invalidationReason`, `previousPlannedFinishAt` и
`canRecalculate`. `INVALIDATED` — терминальный статус: accept,
предложение старого срока и ответ по старому согласию запрещены; доступен
только пересчёт по `canRecalculate`.

## Уведомления

Доступно роли `MANAGER`.

`GET /api/notifications?unreadOnly=false&limit=50&offset=0`

```json
[
  {"id":7,"orderId":3,"type":"PLAN_INVALIDATED","oldDate":"2026-12-20",
   "newDate":null,"createdAt":"2026-12-13T12:00:00+03:00","readAt":null}
]
```

- `GET /api/notifications/unread-count` → `{ "count": 3 }`.
- `POST /api/notifications/{id}/read` → 204 No Content (без тела).
- Типы: `PLAN_INVALIDATED`, `ORDER_DATE_CHANGED`.
- Счётчик в шапке опрашивается раз в 30 секунд только в видимой вкладке, а также
  на focus/visibilitychange и после успешной отметки. При hidden таймер
  останавливается; при unmount/logout обработчики и таймер удаляются.
  Одновременные одинаковые запросы не запускаются. Пересчёт, архивация и PUT
  таймером не выполняются.

## Примеры ошибок

Ошибка 404 (несуществующий заказ):

```json
{
  "status": 404,
  "error": "Not Found",
  "message": "Заказ с ID = 999 не найден"
}
```

Ошибка 404 (несуществующее изделие):

```json
{
  "status": 404,
  "error": "Not Found",
  "message": "Деталь с ID = 999 не найдена!"
}
```

Если в теле ответа есть непустое поле `message`, оно показывается
пользователю. Для ответов другого формата (включая не-JSON) показывается
общее сообщение вида «Не удалось выполнить запрос. Код ответа: 500».

Два разных случая «сервер недоступен»:

- **Остановлен Java backend** (Vite при этом работает): прокси Vite возвращает
  `502 Bad Gateway`, интерфейс показывает «Не удалось выполнить запрос.
  Код ответа: 502».
- **Недоступен сам Vite / сеть**: `fetch` не может выполниться, интерфейс
  показывает «Не удалось связаться с сервером. Проверьте, запущен ли
  Java backend.»

## Уточнение по итоговым Java API (PR #79–#82)

`GET /api/notifications?unreadOnly=false&limit=50&offset=0` возвращает массив
Notification[], без items/hasMore/nextAfterId. Адаптер notificationsApi формирует
items/nextOffset/hasMore для страницы. Даты уведомления — oldDate/newDate
(YYYY-MM-DD), createdAt/readAt — RFC3339. POST /api/notifications/{id}/read
возвращает 204 без тела: после успеха список перечитывается.

При UNKNOWN пересчёт повторяет recalculationCommandId и
recalculationPreviousPlanId из заказа, в том числе после перезагрузки страницы.
Причина инвалидации — invalidationReason, прежний прогноз — previousPlannedFinishAt.
Ошибки SCHEDULE_INCONSISTENT содержат planId/scheduledOperationId в корне JSON.
