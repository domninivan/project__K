# Локальная разработка

Инструкция сверена с текущей конфигурацией 15.12.2026. Быстрый старт и демосценарий находятся в [главном README](../README.md).

Здесь собраны первый запуск, повседневные команды, bootstrap администратора и восстановление окружения. Краткий запуск — в корневом README.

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

Go-миграции выполняются в отдельной `go_db`. Java-схему и демонстрационные данные создаёт только Flyway при запуске JavaBackend, до Hibernate validate. Скрипты находятся в `JavaBackend/production-java-backend/src/main/resources/db/migration`; Docker создаёт только саму БД. Применённые миграции не редактировать — добавлять новые версии. Для запуска Java нужен `JWT_SECRET_BASE64`; создание пользователей через POST /api/users требует JWT ADMIN; открытая регистрация закрыта.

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
Согласование менеджером, утверждение, отказ с повторным расчётом и согласованная отмена реализованы в Java. Контракты: [согласование](../Frontend/docs/api.md), [отмена](../Frontend/docs/api.md). Статус плана Go не является статусом заказа Java. Общего журнала всех команд и автоматического восстановления любых неизвестных результатов нет.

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

Для доступа с хоста к приложениям контейнера используйте вкладку Ports в VS Code: [проброс портов](local-development.md). В Compose явно опубликован только PostgreSQL.

## Первый запуск и неполадки Dev Container

## Назначение и требования

Dev Container создаёт общую среду разработки на Debian Trixie. На компьютере нужны Git, Docker Desktop (на Linux — Docker Engine с Compose Plugin), Visual Studio Code и расширение Microsoft Dev Containers. Отдельная установка Java, Go, Node.js и Python на хосте для этого способа работы не требуется.

Официальные страницы установки: [Docker Desktop](https://www.docker.com/products/docker-desktop/), [VS Code](https://code.visualstudio.com/), [Dev Containers](https://marketplace.visualstudio.com/items?itemName=ms-vscode-remote.remote-containers). Для установки расширения откройте Extensions в VS Code (`Ctrl+Shift+X`).

Запустите Docker и проверьте в терминале хоста:

```bash
git --version
docker --version
docker compose version
docker info
```

Первые три команды показывают версии, последняя должна успешно связаться с Docker Engine. При первой настройке нужен доступ к реестрам контейнеров и зависимостей.

## Получение проекта

Если локальной копии ещё нет:

```bash
git clone https://github.com/domninivan/project__K.git
cd project__K
code .
```

Если проект уже скачан, откройте его существующий корень в VS Code: каталог с `docker-compose.yml` и `.devcontainer/`. Не выполняйте повторное клонирование поверх рабочей копии. Для запуска берите актуальную `main`; для изменений используйте ветку `feature/` и PR.

## Создание контейнера

1. Откройте палитру команд (`Ctrl+Shift+P`).
2. Выполните `Dev Containers: Reopen in Container`.
3. Дождитесь завершения сборки и команды `postCreateCommand`; ход настройки доступен в журнале Dev Containers.
4. Откройте новый терминал VS Code внутри контейнера. Рабочий каталог — `/workspaces/project__K`, пользователь — `vscode`.

Конфигурация: [.devcontainer/devcontainer.json](../.devcontainer/devcontainer.json) и [docker-compose.yml](../docker-compose.yml). Сервис `app` содержит среду разработки, `postgres` — PostgreSQL 17. Команда `sleep infinity` удерживает `app` запущенным; приложения запускаются отдельно.

Features устанавливают Java 21 и Maven, Go и golangci-lint, Node.js/npm, Python 3.12 и Docker CLI. Для Go указан `latest`, для Node — `lts`: фактические версии следует проверить на совместимость с [go.mod](../GoBackend/go.mod) и [package.json](../Frontend/package.json).

## Автоматическая подготовка

После создания контейнера выполняется [.devcontainer/post-create.sh](../.devcontainer/post-create.sh):

1. Настраивает Git safe.directory и права на каталоги кэшей и зависимостей, делает shell-скрипты в `Scripts/` исполняемыми.
2. Устанавливает PostgreSQL Client, `migrate`, Air и Bruno CLI, если они отсутствуют.
3. Копирует `GoBackend/.env.example` в `GoBackend/.env`.
4. Вызывает `Scripts/install-dependencies.sh`: загружает зависимости Go, npm и Maven.
5. Проверяет PostgreSQL, создаёт отдельную БД `go_db`, если её ещё нет, и применяет Go-миграции через `Scripts/migrate-go-helper.sh up`.
6. Выводит версии инструментов и сообщение `Development environment is ready!` при успешном завершении.

Скрипт при повторном выполнении **перезаписывает `GoBackend/.env`** значениями из примера. Перед пересборкой сохраните свои локальные настройки вне репозитория. Переменные из Compose имеют приоритет над значениями `.env` при загрузке Go-конфигурации.

Для повторной установки только зависимостей, без повторного запуска всей настройки:

```bash
bash Scripts/install-dependencies.sh
```

## Базы данных

| Параметр | Внутри Dev Container | С хоста |
| --- | --- | --- |
| Адрес PostgreSQL | `postgres:5432` | `localhost:5433` |
| БД Java | `postgres` | `postgres` |
| БД Go | `go_db` | `go_db` |
| Пользователь и пароль учебного Compose | `postgres` / `postgres` | `postgres` / `postgres` |

До создания Dev Container `initializeCommand` запускает `.devcontainer/init-java-env.sh` в одноразовом Docker-контейнере. Он автоматически создаёт `JavaBackend/production-java-backend/.env` из шаблона и заполняет пустой или отсутствующий JWT_SECRET_BASE64 случайным ключом. Непустой существующий ключ и другие настройки сохраняются. Файл исключён из Git, ключ не выводится в лог. Compose затем передаёт его переменные контейнеру app через env_file. После ручного изменения файла пересоздайте Dev Container. Для прямого запуска Compose без Dev Containers сначала выполните подготовку по [инструкции](local-development.md).

Java получает `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`; Go — `GO_DB_HOST`, `GO_DB_PORT`, `GO_DB_USER`, `GO_DB_PASSWORD`, `GO_DB_NAME` из Compose. Это демонстрационные настройки локальной среды.

Docker создаёт БД PostgreSQL; Java-таблицы и демонстрационные данные создаёт только Flyway при первом запуске JavaBackend. Миграции находятся в `JavaBackend/production-java-backend/src/main/resources/db/migration` и применяются перед Hibernate validate. Go-миграции применяет post-create отдельно. Общий `Scripts/app-start.sh` сам выбирает однократный baseline для проверенной исходной V1 без истории; неизвестная структура прерывает запуск. Ручной запуск Maven и bootstrap описаны в этом руководстве. Существующий Docker-том сохраняется. Для JWT нужен заполненный JavaBackend/production-java-backend/.env; первого администратора создаёт bootstrap; затем ADMIN создаёт планировщика через защищённый POST /api/users.

Проверка из терминала контейнера (psql запросит пароль):

```bash
pg_isready -h postgres -p 5432 -U postgres
psql -h postgres -U postgres -d postgres -c '\dt'
psql -h postgres -U postgres -d go_db -c '\dt'
bash Scripts/migrate-go-helper.sh version
```

## Запуск приложений

В терминале Dev Container из корня проекта:

```bash
bash Scripts/app-start.sh
```

Скрипт запускает Go через Air, Java через Maven Wrapper и Frontend через Vite. Требуется исполняемый Java Wrapper; если запуск сообщает об отсутствии права, выполните внутри контейнера:

```bash
chmod +x JavaBackend/production-java-backend/mvnw
```

Не закрывайте терминал во время работы. `Ctrl+C` останавливает запущенные скриптом приложения; PostgreSQL продолжает работать отдельно. При завершении одного приложения скрипт останавливает остальные.

| Компонент | Порт | Минимальная проверка |
| --- | --- | --- |
| Frontend | 5173 | Открыть интерфейс изделий и заказов |
| Java | 8080 | Войти через `/api/auth/login`, затем `GET /api/me` с JWT |
| Go | 8081 | `GET /api/live`, `GET /api/ready` |

В Compose опубликован только порт PostgreSQL. Если приложения недоступны с хоста, откройте вкладку **Ports** в VS Code и добавьте проброс 5173, 8080 и 8081. Используйте выданные VS Code локальные адреса: при занятом порте хоста они могут отличаться. Vite внутри контейнера использует фиксированный порт 5173 (`strictPort: true`).

Проверки из терминала контейнера:

```bash
curl -i http://localhost:8080/api/me
curl --fail http://localhost:8081/api/live
curl --fail http://localhost:8081/api/ready
```

Java `/api/me` без JWT должен ответить 401. Это проверяет доступность HTTP и защиты; для успешного ответа войдите и передайте токен.

Готовность окружения и health-ответы не подтверждают сквозное планирование. React по умолчанию использует Java API; расчёт, согласование и отчёт 1С проверяются отдельным сценарием; см. [архитектуру](03-architecture.md). Полная [программа проверок](../tests/README.md) выполняется отдельно.

## Повторное открытие и пересборка

Для обычной работы снова откройте проект через `Dev Containers: Reopen in Container`. При изменении конфигурации используйте `Dev Containers: Rebuild Container`; для сборки без кэша — `Dev Containers: Rebuild Container Without Cache`.

Пересборка не равнозначна очистке именованных томов: в них сохраняются данные PostgreSQL, npm-зависимости, Go/Maven-кэши и Java target. Сборка без кэша также не означает очистку этих томов. Повторный post-create применяет новые Go-миграции и перезаписывает локальный `.env`, как описано выше.

## Если настройка не завершилась

- Docker недоступен: проверьте Docker Engine командой `docker info` на хосте.
- Не загрузился образ или зависимость: найдите первую ошибку в журнале Dev Containers, проверьте доступ к соответствующему реестру; после устранения причины повторите настройку.
- PostgreSQL не готов: из корня репозитория на хосте выполните `docker compose ps` и `docker compose logs postgres`. Проверьте, свободен ли порт 5433.
- Нет `go_db` или Go-таблиц: проверьте завершение post-create и его шаги создания БД/миграций; отдельный `migrate ... up` не создаёт саму базу.
- Не запускается компонент: проверьте его журнал, доступность `air`, `go`, `npm`, `java` и исполняемость Java Wrapper. Предупреждение об ожидании порта не является успешной проверкой запуска.

[Повседневная разработка и запуск с хоста](local-development.md) · [Скрипты](../Scripts/README.md) · [Оглавление](../README.md).
