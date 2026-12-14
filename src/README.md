# Где находятся исходники

Этот каталог служит указателем; код компонентов сюда не копируется.

| Компонент | Исходники и конфигурация |
| --- | --- |
| [React](../Frontend/README.md) | `Frontend/src/main.jsx`, маршруты `src/App.jsx`, HTTP-клиент `src/api/`, страницы `src/pages/`, Гант `src/components/orders/PlanGantt.jsx` |
| [Java](../JavaBackend/production-java-backend/README.md) | `src/main/java/ru/mirea/production/`: `product`, `order`, `planning`, `security`; XML в `src/main/resources/` относительно Java-модуля |
| [Go](../GoBackend/README.md) | `GoBackend/cmd/api/main.go`; слои `internal/router`, `handler`, `service`, `repository`; параметры `internal/config` |
| [1С](../OneC/plan-report-demo/README.md) | `OneC/plan-report-demo/src/`, `Module.bsl`, сборка `build.ps1`, обработка `ПроизводственныеОтчеты.epf` |
| [Запуск](../Scripts/README.md) | `Scripts/`, `.devcontainer/`, корневой `docker-compose.yml` |

Java владеет пользователями, изделиями, маршрутами и заказами. При первом расчёте маршрут фиксируется в `order_item_operation`; повторный расчёт использует тот же снимок. В заказе хранятся ссылка на Go-план, состояние расчёта и согласование срока. Сам план, его операции и резервы хранит Go.

Смешанный подход XML и аннотаций сохраняется. Вызов Go выполняется между короткими транзакциями Java; длительная HTTP-операция не должна удерживать транзакцию БД.

React по умолчанию работает через Java API. Mock включается только явно. 1С читает план из Java с JWT планировщика или из JSON-файла.

[Архитектура](../docs/03-architecture.md) · [Проверки](../tests/README.md).
