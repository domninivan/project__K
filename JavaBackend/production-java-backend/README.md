# Java backend

Java 21, Spring Boot, Spring Security с JWT, Hibernate, MapStruct, PostgreSQL и Flyway. Java хранит пользователей, каталог, технологии, заказы и согласование сроков; Go вызывается по HTTP для расчёта и управления планом.

## Запуск

Рекомендуемый вариант — из корня проекта в Dev Container:

```bash
bash Scripts/app-start.sh
```

Отдельный запуск из этого каталога, после подготовки окружения и БД:

```bash
./mvnw spring-boot:run
```

На Windows используется `mvnw.cmd`. Сервис слушает порт 8080, API начинается с `/api`; дополнительный контекстный путь по умолчанию не нужен.

| Переменная | Назначение |
| --- | --- |
| `DB_URL` | JDBC URL Java-БД; в Compose `jdbc:postgresql://postgres:5432/postgres` |
| `DB_USERNAME`, `DB_PASSWORD` | Учётная запись PostgreSQL; локальный Compose использует `postgres` |
| `JWT_SECRET_BASE64` | Постоянный ключ подписи JWT; обязателен, автоматически создаётся до Dev Container |
| `GO_BASE_URL` | Адрес Go; по умолчанию `http://localhost:8081` |

`.env` расположен в этом каталоге и исключён из Git. Compose передаёт его в контейнер; наличие файла само по себе не передаёт переменные произвольному запуску с хоста. Не меняйте существующий ключ при обычном перезапуске.

## Конфигурация и модули

- `src/main/resources/applicationContext.xml` — инфраструктура и зависимости, Hibernate, клиент Go и Flyway.
- `src/main/resources/security-context.xml` — HTTP-защита и JWT.
- Аннотации используются для контроллеров, компонентов и транзакций; XML сохраняется.
- `product` — изделия, операции и материалы; `order` — заказы и позиции; `planning` — связь с планом и согласование; `security` — пользователи и аутентификация.

При первом расчёте каталог операций копируется в снимок маршрута заказа. В заказе сохраняются ID плана Go и состояние расчёта. Полный план не дублируется в отдельной таблице Java. HTTP-вызов Go выполняется между транзакциями подготовки и фиксации результата; повторные команды проверяют текущее состояние.

## Основные API

| Метод | Назначение |
| --- | --- |
| `GET/POST /api/admin/users` | Список и создание сотрудников; только ADMIN |
| `GET/POST /api/users` | Защищённый ADMIN-алиас; открытая регистрация закрыта |
| `POST /api/auth/login`, `GET /api/me` | Получить JWT и сведения о текущем пользователе |
| `GET /api/products` | Каталог изделий |
| `POST /api/orders`, `GET /api/orders`, `GET /api/orders/{id}` | Создание и чтение заказов; клиенту доступны свои заказы |
| `DELETE /api/orders/{id}` | Согласованная отмена заказа и Go-плана |
| `POST /api/planner/orders/{orderId}`, `GET /api/planner/orders/{orderId}` | Рассчитать или прочитать план заказа, роль PLANNER |
| `POST /api/planner/orders/{orderId}/date-proposal` | Предложить клиенту срок по рассчитанному плану |
| `POST /api/orders/{id}/date-response` | Ответ клиента на предложение |
| `POST /api/planner/plans/{planId}/accept` | Утверждение после согласия клиента |

`orderId` — ID заказа Java; `planId` — ID плана Go. В защищённых запросах передавайте `Authorization: Bearer <accessToken>`. DTO и переходы: [согласование](../../docs/order-date-agreement.md), [отмена](../../docs/order-plan-cancellation.md), [авторизация](src/main/java/ru/mirea/production/security/AUTH.md).

## Миграции и проверки

Flyway применяет новые версии из `src/main/resources/db/migration/` при старте до Hibernate validate. История находится в `flyway_schema_history`. Не редактируйте применённые миграции. Общий скрипт автоматически проверяет необходимость baseline для старой схемы; включать baseline постоянно не нужно.

```bash
./mvnw test
./mvnw package
```

Без переменных тестового окружения часть проверок PostgreSQL/Go пропускается. Для них нужны отдельные БД: [tests/README.md](../../tests/README.md). [Миграции](src/main/resources/db/migration/MIGRATIONS.md) · [Демоданные](../../docs/DEMO_DATA.md).

## Администрирование станков и календарей

Все методы `/api/admin/work-centers` доступны только `ADMIN`: HTTP-права
заданы в `security-context.xml`, сервис дополнительно проверяет роль.
Контроллеры, сервис и валидация используют аннотации. Данные и транзакции
станков/календарей принадлежат Go; копий таблиц и новых миграций Java нет.

| Метод | Назначение |
| --- | --- |
| `GET /api/admin/work-centers?includeInactive=true` | Список, включая архив; без параметра только активные |
| `POST /api/admin/work-centers` | Создать станок, ответ 201 |
| `GET /api/admin/work-centers/{id}` | Карточка с version и archivedAt |
| `PUT /api/admin/work-centers/{id}` | Изменить код, название и типы операций |
| `POST /api/admin/work-centers/{id}/archive` | Архивировать; физического удаления нет |
| `GET /api/admin/work-centers/{id}/schedule?on=2099-01-03` | Недельный календарь, действующий на дату; по умолчанию сегодня в МСК |
| `POST /api/admin/work-centers/{id}/schedule/preview` | Проверить последствия изменения без записи |
| `PUT /api/admin/work-centers/{id}/schedule` | Применить календарь через Go |

Создание: `{"code":"CUT-003","title":"Отрезной станок","operationTypes":["CUTTING"]}`.
Редактирование использует те же поля плюс `expectedVersion` из карточки и
`commandId` (UUID). Архивация принимает только `expectedVersion` и `commandId`.
Допустимые типы: CUTTING, TURNING, MILLING, GRINDING, DRILLING, INSPECTION.
Код — до 32 символов, название — до 100; типы не могут быть пустыми.
Состояние active меняется через архивацию, а не произвольный PUT.

Тело preview и применения одинаковое:

```json
{
  "commandId": "11111111-2222-4333-8444-555555555555",
  "expectedVersion": 3,
  "effectiveFrom": "2099-01-03",
  "days": [{"dayOfWeek": 1, "startTime": "09:00", "endTime": "18:00"}]
}
```

Дни 1–7 (Пн–Вс) без повторов. Время HH:mm, начало строго раньше окончания;
ночные смены не поддерживаются. `days: []` означает полностью нерабочую неделю.
Дата действия не раньше текущей даты МСК. Уже существующая версия на дату
не перезаписывается. Preview возвращает affectedPlans; применение возвращает
version, planningRevision, affectedPlans и changeIds. Preview не резервирует
состояние: Go повторно проверяет версию и последствия при применении.
Если план уже начался, Go возвращает 409 PLAN_ALREADY_STARTED.
При чтении календаря Java проверяет неизменность версии станка вокруг чтения,
чтобы не вернуть смешанные данные при параллельном редактировании.

Java сохраняет коды ошибок Go, включая VERSION_CONFLICT, WORK_CENTER_ARCHIVED
и PLAN_ALREADY_STARTED. Валидация — 400 с fieldErrors; неизвестный станок — 404;
конфликт — 409; недоступность Go — 503; внутренняя ошибка/нечитаемый ответ Go — 502.
Команды не повторяются автоматически. После потери ответа сначала перечитайте
станок/календарь: отсутствие ответа не означает, что Go ничего не изменил.

Go может инвалидировать затронутые планы при изменении мощностей. В этом блоке
возвращаются сведения о последствиях и поддерживается чтение статуса INVALIDATED;
синхронизация состояния заказа Java, пересчёт и уведомления реализуются следующим блоком.

Для сквозных тестов задайте `JAVA_MIGRATION_TEST_URL` (отдельная Java-БД)
и `JAVA_GO_TEST_URL` (Go с отдельной мигрированной БД), затем выполните `./mvnw test`.
В Go добавлен совместимый необязательный `on` для чтения календаря; запрос
без параметра сохраняет прежнее поведение. Исправлен путь preview без транзакции.
