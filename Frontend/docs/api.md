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

## Создание заказа

`POST /api/orders`

Тело запроса:

```json
{
  "dueDate": "2026-11-15",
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
  "dueDate": "2026-11-15",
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
  `502 Bad Gateway`, клиент показывает «Не удалось выполнить запрос.
  Код ответа: 502».
- **Недоступен сам Vite / сеть**: `fetch` не может выполниться, клиент
  показывает «Не удалось связаться с сервером. Проверьте, запущен ли
  Java backend.»
