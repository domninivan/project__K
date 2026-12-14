# Локальная разработка

Инструкция сверена с текущей конфигурацией 14.12.2026. Быстрый старт и демосценарий находятся в [главном README](../README.md).

Первый запуск через Dev Container, установка программ, автоматическая подготовка БД и пересборка описаны в [первоначальной настройке](initial_setup.md). Здесь приведены команды повседневной работы и настройки запуска с хоста.

Нужны Java 21, Go версии из `GoBackend/go.mod`, Node/npm совместимые с `Frontend/package.json`, Bash, psql. Для общего скрипта запуска нужен `air`, для Go-миграций — `migrate`. Настройки и установка среды описаны в `.devcontainer/post-create.sh`; при ошибке установки проверяйте доступность этих инструментов.

После успешного post-create зависимости и Go-миграции уже установлены. Для обычного запуска в контейнере из корня:

```bash
bash Scripts/app-start.sh
```

После изменения зависимостей выполните `bash Scripts/install-dependencies.sh`, после добавления Go-миграций — `bash Scripts/migrate-go-helper.sh up`.

Перед созданием Dev Container `initializeCommand` автоматически подготавливает
`JavaBackend/production-java-backend/.env` из шаблона и генерирует JWT_SECRET_BASE64 из 32 случайных байт.
Непустой существующий ключ и остальные настройки сохраняются. Подготовка выполняется
одноразовым Docker-контейнером с тем же базовым образом, до чтения env_file в Compose;
Node.js, Python и Bash на хосте не нужны. Файл исключён из Git, ключ в лог не выводится.
После ручного изменения переменных пересоздайте Dev Container.

При прямом запуске Compose без Dev Containers сначала выполните подготовку из корня
проекта (PowerShell; из Bash замените `${PWD}` на `$(pwd)`):

```powershell
docker run --rm --user 0:0 --mount "type=bind,source=${PWD},target=/workspace" --workdir /workspace --entrypoint bash mcr.microsoft.com/devcontainers/base:trixie .devcontainer/init-java-env.sh
```

Проверка подготовки на временных файлах: в таком же контейнере вместо
`.devcontainer/init-java-env.sh` запустите `tests/init-java-env.sh`.

Go-миграции выполняются в отдельной `go_db`. Java-схему и демонстрационные данные создаёт только Flyway при запуске JavaBackend, до Hibernate validate. Скрипты находятся в `JavaBackend/production-java-backend/src/main/resources/db/migration`; Docker создаёт только саму БД. Применённые миграции не редактировать — добавлять новые версии. Для запуска Java нужен `JWT_SECRET_BASE64`; пользователи регистрируются без токена через POST /api/users с выбором роли.

Общий `app-start.sh` автоматически выбирает baseline только для проверенной исходной V1 без истории Flyway. Пустая БД и БД с историей запускаются без baseline. При несовпадении структуры скрипт останавливается до запуска сервисов. Удалять Docker-том для перехода не требуется.

### Методы Java–Go

Java обращается к Go через GoPlanningClient; клиент и JSON-сериализатор подключены
в applicationContext.xml. Даты передаются как YYYY-MM-DD, моменты — RFC3339.
Адрес задаётся GO_BASE_URL (по умолчанию http://localhost:8081, когда оба процесса
работают в app). Все методы Java ниже требуют JWT с ролью PLANNER.

| Java | Go |
| --- | --- |
| POST /api/planner/orders/{orderId} | POST /api/plans |
| GET /api/planner/orders/{orderId} | GET /api/plans/orders/{orderId} |
| GET /api/planner/work-centers | GET /api/work-centers |
| GET /api/planner/work-centers/{id}/availability?from=YYYY-MM-DD&to=YYYY-MM-DD | GET /api/work-centers/{id}/availability |
| GET /api/planner/schedule?from=RFC3339&to=RFC3339 | GET /api/schedule |
| POST /api/planner/plans/{planId}/accept | POST /api/plans/{planId}/accept |
| POST /api/planner/plans/{planId}/reject | POST /api/plans/{planId}/reject |
| POST /api/planner/orders/{orderId}/cancel-plan | POST /api/plans/orders/{orderId}/cancel |

from/to доступности — даты, текущий Go включает обе границы. В запросах расписания
символ + в смещении времени должен кодироваться как %2B; Java-клиент делает это
через URI-переменные. Ответ плана содержит dueDate и прогнозируемые даты.
Ошибки Go 400/404/409 преобразуются в соответствующие HTTP-ошибки Java.
Согласование клиентом, утверждение, отказ с повторным расчётом и согласованная отмена реализованы в Java. Контракты: [согласование](order-date-agreement.md), [отмена](order-plan-cancellation.md). Статус плана Go не является статусом заказа Java. Общего журнала всех команд и автоматического восстановления любых неизвестных результатов нет.

Сквозная проверка: JavaGoIntegrationTest запускается только с JAVA_GO_TEST_URL,
например http://localhost:18081, и JAVA_MIGRATION_TEST_URL/USER/PASSWORD для
изолированной Java-БД. Нужен настоящий GoBackend с отдельной БД, применёнными
миграциями и календарём станков. Использовать рабочие сервисы нельзя: тест
создаёт пользователей, заказы, планы и меняет статусы планов. Обычный mvnw test
без JAVA_GO_TEST_URL пропускает только этот сквозной сценарий.

### Фиксация маршрута

Создание заказа сохраняет текущий контракт: dueDate — обязательная желаемая дата,
новый заказ получает MEDIUM. В этом блоке дата не является подтверждением согласования.
Миграция V5 создаёт order_item_operation без изменения существующих заказов и справочника.
Первый `POST /api/planner/orders/{orderId}` копирует операции каждой позиции в снимок.
Повторные расчёты используют только сохранённые ID исходных операций, порядок, типы
и нормы, даже если справочник изменён или исходные операции удалены. Отдельного
редактирования снимка нет. Название операции в снимке определяется по типу,
так как ProductOperation пока не содержит отдельного поля названия.

Заказ блокируется на время создания снимка; HTTP к Go выполняется после commit.
Ошибка Go не удаляет уже зафиксированный снимок. Неизвестный тип, пустой маршрут,
некорректные нормы или недоступное состояние заказа приводят к 409 до обращения к Go.
Старым уже рассчитанным заказам без снимка нельзя автоматически приписывать текущую
технологию: первичное создание снимка разрешено только для NEW/READY_FOR_PLANNING.
Подготовленный запрос использует Europe/Moscow и задержку старта
`planning.start-delay-minutes` (по умолчанию 60). Идемпотентные команды и согласование сроков реализованы; актуальные переходы описаны в архитектуре.

### Первый администратор и сотрудники

Открытая регистрация закрыта: `POST /api/users` и `/api/admin/users` требуют JWT ADMIN. Менеджеры имеют роль MANAGER (миграция V12 заменяет CLIENT).

Первый администратор создаётся через `AdminBootstrap` при запуске Java. Задайте в окружении Java:

```text
JAVA_ADMIN_BOOTSTRAP_ENABLED=true
JAVA_ADMIN_USERNAME=admin
JAVA_ADMIN_PASSWORD=<пароль не короче 8 символов>
JAVA_ADMIN_FULL_NAME=Администратор
```

Для Dev Container переменные можно добавить в исключённый из Git `.env` модуля Java и пересоздать контейнер, чтобы Compose перечитал окружение. На хосте передайте их процессу Java. После создания выключите bootstrap. Вход — `POST /api/auth/login`; затем ADMIN создаёт сотрудников через страницу «Сотрудники» или защищённый API.

Bootstrap не меняет существующие пароли/роли, не повышает существующий одноимённый логин и ничего не создаёт при наличии активного ADMIN. На демонстрационном стенде администратор уже создан пользователем; это не гарантирует его наличия после клонирования.

### Автоматический baseline Java

Перед запуском сервисов `Scripts/java-baseline-check.sh` выполняет только чтение БД через psql.
Он сравнивает структуру public с эталоном `Scripts/java-v1.signature`, полученным из
неизменённой V1 на PostgreSQL 17: таблицы, колонки, ограничения, индексы,
последовательности и дополнительные объекты. Данные и текущие значения счётчиков
не влияют на сравнение. Только точное совпадение без истории разрешает baseline версии 1.
Результат передаётся в JAVA_DB_BASELINE_ON_MIGRATE только процессу Java, без записи в .env.

Используются DB_URL, DB_USERNAME, DB_PASSWORD с теми же значениями по умолчанию,
что в database.properties. Поддерживается JDBC URL вида jdbc:postgresql://host:port/database
без query-параметров и встроенных учётных данных. При иных переопределениях настроек Spring
нужно согласовать подключение с этими переменными. Ошибка подключения или неизвестная
структура прекращает общий запуск. Наличие истории не скрывает ошибки Flyway: их проверяет
сам Flyway при старте Java. Формат каталога другой версии PostgreSQL может привести
к консервативному отказу; не включайте baseline без проверки схемы.

При прямом запуске Maven автоматической проверки нет. Для заведомо исходной V1 без
истории после проверки БД можно однократно выполнить
`JAVA_DB_BASELINE_ON_MIGRATE=true ./mvnw spring-boot:run`. Для пустой БД и БД с историей
это не требуется. SQL V1 и эталон не менять при добавлении новых миграций.

Проверка helper на отдельном тестовом PostgreSQL с правом CREATEDB:
задайте BASELINE_TEST_ADMIN_URL, DB_USERNAME, DB_PASSWORD и выполните
`bash tests/java-baseline-check.sh`. Тест создаёт и удаляет только свою тестовую БД.

| Параметры | Внутри Compose | Запуск с Windows-хоста |
| --- | --- | --- |
| PostgreSQL | `postgres:5432` | `localhost:5433` |
| Java | DB_URL, DB_USERNAME, DB_PASSWORD из Compose | Задать DB_URL на `jdbc:postgresql://localhost:5433/postgres` и свои учётные параметры |
| Go | GO_DB_* из Compose, БД `go_db` | По `GoBackend/.env.example`, заменить GO_DB_HOST на localhost и GO_DB_PORT на 5433 |
| Java → Go | `go.base-url=http://localhost:8081`, когда оба процесса в app | Адрес процесса Go; по умолчанию localhost:8081 |

Java читает параметры из ресурсов и окружения; Go — из окружения и локального `.env` (через godotenv). Для Bash-помощника миграций можно создать локальный `GoBackend/.env` по примеру. Не публикуйте локальные секреты. При запуске с хоста создайте также отдельную БД `go_db`, затем примените Go-миграции; в Dev Container это делает post-create. С хоста сначала можно запустить только БД командой `docker compose up -d postgres` из корня.

Команды запуска по отдельности из соответствующего каталога:

| Каталог | Команда |
| --- | --- |
| `GoBackend` | `go run ./cmd/api` (переменные окружения уже заданы) |
| `JavaBackend/production-java-backend` | Windows: `.\mvnw.cmd spring-boot:run`; Linux: `bash ./mvnw spring-boot:run` |
| `Frontend` | `npm install`, затем `npm run dev` |

Java: `http://localhost:8080`; Go: `http://localhost:8081`; Vite (фиксированный порт): `http://localhost:5173` (точный адрес в выводе Vite). Проверки Go: `/api/live` и `/api/ready`. Готовность порта не подтверждает сквозной сценарий. React по умолчанию использует Java API; ограничения обновления списка и будущие функции: [известные ограничения](03-architecture.md).

Для доступа с хоста к приложениям контейнера используйте вкладку Ports в VS Code: [проброс портов](initial_setup.md#запуск-приложений). В Compose явно опубликован только PostgreSQL.
