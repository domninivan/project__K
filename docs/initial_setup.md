# Первоначальная настройка Dev Container

Инструкция сверена с конфигурацией репозитория 30.11.2026. Здесь описана подготовка среды; успешное создание контейнера не заменяет проверку бизнес-сценариев.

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

До создания Dev Container `initializeCommand` запускает `.devcontainer/init-java-env.sh` в одноразовом Docker-контейнере. Он автоматически создаёт `JavaBackend/production-java-backend/.env` из шаблона и заполняет пустой или отсутствующий JWT_SECRET_BASE64 случайным ключом. Непустой существующий ключ и другие настройки сохраняются. Файл исключён из Git, ключ не выводится в лог. Compose затем передаёт его переменные контейнеру app через env_file. После ручного изменения файла пересоздайте Dev Container. Для прямого запуска Compose без Dev Containers сначала выполните подготовку по [инструкции](15-local-development.md).

Java получает `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`; Go — `GO_DB_HOST`, `GO_DB_PORT`, `GO_DB_USER`, `GO_DB_PASSWORD`, `GO_DB_NAME` из Compose. Это демонстрационные настройки локальной среды.

Docker создаёт БД PostgreSQL; Java-таблицы и демонстрационные данные создаёт только Flyway при первом запуске JavaBackend. Миграции находятся в `JavaBackend/production-java-backend/src/main/resources/db/migration` и применяются перед Hibernate validate. Go-миграции применяет post-create отдельно. Общий `Scripts/app-start.sh` сам выбирает однократный baseline для проверенной исходной V1 без истории; неизвестная структура прерывает запуск. Подробности и ручной запуск Maven — в [локальной разработке](15-local-development.md#автоматический-baseline-java). Существующий Docker-том сохраняется. Для JWT нужен заполненный JavaBackend/production-java-backend/.env; первого планировщика можно зарегистрировать без токена через POST /api/users, указав role=PLANNER.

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

[Повседневная разработка и запуск с хоста](15-local-development.md) · [Инструменты](../tools/README.md) · [Оглавление](README.md).
