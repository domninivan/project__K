# Скрипты разработки

Команды выполняются из корня репозитория в Bash/Linux, предпочтительно внутри Dev Container. Нативный PowerShell не исполняет эти `.sh`-файлы.

| Команда | Действие |
| --- | --- |
| `bash Scripts/app-start.sh` | Проверяет окружение и Java-БД, применяет Go-миграции, запускает Air, Java и Vite |
| `bash Scripts/install-dependencies.sh` | Загружает зависимости Go, npm и Maven; не заменяет установку самих инструментов |
| `bash Scripts/migrate-go-helper.sh version` | Показывает версию Go-миграций |
| `bash Scripts/migrate-go-helper.sh up` | Применяет новые Go-миграции |
| `bash Scripts/java-baseline-check.sh` | Проверяет Java-схему и выводит решение о baseline; вызывается общим запуском |
| `bash Scripts/run-sql.sh путь.sql` | Выполняет SQL через psql с настроенным подключением |

## Общий запуск

Нужны Java 21, Go из `GoBackend/go.mod`, Node/npm, Bash, `setsid`, `psql`, Air, migrate и доступная PostgreSQL. Их подготавливает `.devcontainer/post-create.sh`. Зависимости фронтенда должны находиться в `Frontend/node_modules`.

Вывод процессов идёт в терминал. `Ctrl+C` останавливает запущенные скриптом группы процессов. Проверка открытого порта не гарантирует завершения всех бизнес-проверок — при ошибке смотрите вывод соответствующего сервиса.

Java Flyway выполняется самим Java-приложением. Проверка baseline разрешает его только для распознанной исходной V1 без истории; для пустой БД или БД с историей он не нужен. При несовпадении схемы запуск останавливается. `java-schema-state.sql` и `java-v1.signature` — вспомогательные файлы этой проверки, не отдельные миграции.

Миграции Go выполняются до запуска Go; простое выполнение `go run ./cmd/api` их не применяет. В Compose используются отдельные БД Java `postgres` и Go `go_db`.

## Настройки и ограничения

JWT-ключ подготавливает `.devcontainer/init-java-env.sh` до создания Dev Container; файл хранится в `JavaBackend/production-java-backend/.env` и передаётся Compose. Существующий непустой ключ сохраняется.

Команды отката `down`, `down-all`, `force` у помощника миграций изменяют БД; для обычного запуска они не нужны. Не выполняйте SQL и тесты над рабочими данными без понимания последствий.

[Первичная настройка](../docs/local-development.md) · [Локальная разработка](../docs/local-development.md) · [Проверки](../tests/README.md).
