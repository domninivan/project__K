# Go backend — планирование производства

Go (версия в `go.mod`), Gin и pgx. Сервис владеет оборудованием, рабочим календарём, планами, интервалами операций и резервами. Он не читает таблицы Java: заказ и снимок маршрута поступают через API.

## Запуск

Основной способ — из корня проекта в Dev Container:

```bash
bash Scripts/app-start.sh
```

Для отдельного запуска сначала подготовьте `GoBackend/.env` по `.env.example`, создайте отдельную БД Go и примените миграции из корня:

```bash
bash Scripts/migrate-go-helper.sh up
cd GoBackend
go run ./cmd/api
```

Для автоматического перезапуска при изменениях используйте `air` из каталога GoBackend. Сам бинарный Go-сервис миграции не запускает: это делает общий скрипт, post-create или помощник миграций.

| Параметр | Назначение |
| --- | --- |
| `GO_DB_HOST`, `GO_DB_PORT` | PostgreSQL: в Compose `postgres:5432`, с хоста `localhost:5433` |
| `GO_DB_USER`, `GO_DB_PASSWORD`, `GO_DB_NAME` | Подключение к отдельной БД `go_db` |
| `SERVER_PORT` | HTTP-порт, в примере 8081 |
| `TIME_ZONE` | Часовой пояс планирования, `Europe/Moscow` |
| `GO_LOG_LEVEL`, `GO_LOG_FORMAT` | Уровень и формат журнала |

Рабочий пример параметров: [.env.example](.env.example). Не публикуйте локальный `.env`.

## HTTP API

Все маршруты используют `/api`, без `/v1`.

| Метод | Назначение |
| --- | --- |
| `GET /api/live`, `GET /api/ready` | Процесс жив / БД доступна |
| `GET /api/work-centers`, `POST /api/work-centers` | Оборудование |
| `GET /api/work-centers/{id}/schedule`, `PUT /api/work-centers/{id}/schedule` | Недельный календарь |
| `GET /api/work-centers/{id}/availability` | Доступность за диапазон дат |
| `POST /api/plans` | Расчёт плана по переданному заказу и маршруту |
| `GET /api/plans/orders/{orderId}` | План по ID заказа Java |
| `POST /api/plans/{planId}/accept`, `POST /api/plans/{planId}/reject` | Утверждение / отказ |
| `POST /api/plans/orders/{orderId}/cancel` | Отмена плана заказа |
| `GET /api/schedule` | Общее расписание |

Фронтенд и 1С работают через Java-фасад, где проверяются JWT и бизнес-права. Go не является публичным API для браузера. Различайте ID заказа и плана. Одна операция может состоять из нескольких интервалов на разные дни; потребители должны отображать все интервалы. Даты передаются как `YYYY-MM-DD`, моменты — RFC3339.

## Код и проверки

`cmd/api/main.go` собирает зависимости и запускает сервер. `internal/router` описывает маршруты, `handler` — HTTP, `service` — расчёт и бизнес-правила, `repository` — PostgreSQL. SQL находится в `migrations/`.

```bash
go test ./...
go vet ./...
```

CI дополнительно проверяет gofmt, согласованность go.mod/go.sum и выполняет тесты с race detector. Это не заменяет проверку полного сценария Java → Go на отдельном стенде.

[Общий запуск](../Scripts/README.md) · [Проверки](../tests/README.md) · [Архитектура](../docs/03-architecture.md).
