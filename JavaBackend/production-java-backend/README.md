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
