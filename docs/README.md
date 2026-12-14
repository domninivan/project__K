# Документация проекта

## Запуск и разработка

- [Быстрый старт и структура репозитория](../README.md).
- [Подготовка Dev Container](initial_setup.md) и [повседневная разработка](15-local-development.md).
- [Демоданные и учебные аккаунты](DEMO_DATA.md).
- [Проверки компонентов и сквозной сценарий](../tests/README.md).
- [Команда](../TEAM.md) и [правила совместной работы](../CONTRIBUTING.md).

Инструкции компонентов: [Frontend](../Frontend/README.md),
[Java](../JavaBackend/production-java-backend/README.md),
[Go](../GoBackend/README.md), [1С](../OneC/plan-report-demo/README.md),
[скрипты](../Scripts/README.md).

## Архитектура и контракты

- [Архитектура сервисов](03-architecture.md).
- [C4 и распределение ответственности](10-c4-responsibility.md); изображения — в `images/`.
- [Архитектурные решения ADR](adr/README.md).
- Заказы: [связь с планом Go](order-go-plan-link.md), [согласование срока](order-date-agreement.md), [отмена](order-plan-cancellation.md).
- [API для фронтенда](../Frontend/docs/api.md).
- [Миграции Java](../JavaBackend/production-java-backend/src/main/resources/db/migration/MIGRATIONS.md).

## Учебные и командные документы

Учебные материалы, включая документы Ручкиной, сохранены отдельно от инструкций
разработки. Основные документы в Markdown:

| Назначение | Документы |
| --- | --- |
| Постановка задачи | [Паспорт](01-charter.md), [требования](02-requirements.md), [границы](05-system-boundaries.md), [MoSCoW](06-moscow.md) |
| Аналитика | [Use Case](08-use-cases.md), [рынок и аналоги](09-market-analysis.md) |
| Ответственность и контроль | [RACI](07-raci.md), [контрольные точки](04-progress.md), [план работ](12-work-plan.md), [протоколы и управление](13-project-management.md) |
| Приёмка | [Проверки и риски](11-acceptance-and-risks.md), [трассируемость требований](14-traceability.md) |

Учебные материалы сохраняют даты и статусы исходных редакций. Плановые часы,
ретроспективные оценки и подтверждённые результаты проверок различаются в самих
документах. Изменение содержания для сдачи требует синхронизации Markdown и Word.
Описания отдельных PR и временные отчёты разработки хранятся в GitHub; дубли в
репозитории не ведутся.
