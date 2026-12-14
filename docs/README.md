# Документация проекта

Актуальная редакция для сдачи — 15.12.2026. [Комплект и оставшиеся действия передачи](16-submission.md) · [Репозиторий GitVerse](https://gitverse.ru/zakhar_buldin/case22).

## Основные документы

| Назначение | Документ |
| --- | --- |
| Обзор, запуск, ограничения | [README](../README.md) |
| Команда и правила | [TEAM](../TEAM.md), [CONTRIBUTING](../CONTRIBUTING.md), [RACI](07-raci.md) |
| Цели и границы | [Паспорт](01-charter.md) |
| Требования и критерии | [Требования](02-requirements.md) |
| Устройство, технологии и данные | [Архитектура](03-architecture.md), [C4](10-c4-responsibility.md), [ERD](images/erd.mmd) |
| Причины решений | [ADR стека](adr/0001-tech-stack.md), [реестр ADR](adr/README.md) |
| Что сделано | [Прогресс](04-progress.md) |
| Проверки и доказательства | [tests](../tests/README.md), [последняя сверка](../tests/results/2026-12-14-docs/README.md) |
| Демонстрация | [Данные](DEMO_DATA.md), [видео и скриншоты](../output/presentation/README.md) |

## Итоговый перечень

- [Соответствие всем 32 пунктам](17-submission-compliance.md) — расположение, содержание и честные границы готовности.
- [Аналитическая записка](05-analytical-note.md) — назначение, архитектурные представления и сквозная трассируемость.
- [Защита в Markdown](defense/presentation.md) — содержание, рисунки, QR и тайминг 300 с.
- [Карточки GitVerse](defense/tasks-gitverse.md) — 18 подготовленных задач и правила второго ревью.
- [Происхождение изображений](images/SOURCES.md) — C4 из правильного архива, ERD по миграциям.

## Разработка и контракты

[Подготовка Dev Container](initial_setup.md), [локальный запуск и первый ADMIN](15-local-development.md). Инструкции: [Frontend](../Frontend/README.md), [Java](../JavaBackend/production-java-backend/README.md), [Go](../GoBackend/README.md), [1С](../OneC/plan-report-demo/README.md), [Scripts](../Scripts/README.md).

Заказы: [связь с Go-планом](order-go-plan-link.md), [согласование срока](order-date-agreement.md), [отмена](order-plan-cancellation.md). [API фронтенда](../Frontend/docs/api.md), [миграции Java](../JavaBackend/production-java-backend/src/main/resources/db/migration/MIGRATIONS.md).

## Учебная история

[Границы](05-system-boundaries.md), [MoSCoW](06-moscow.md), [Use Case](08-use-cases.md), [аналоги](09-market-analysis.md), [план проверок и риски](11-acceptance-and-risks.md), [план работ](12-work-plan.md), [управление](13-project-management.md), [трассируемость](14-traceability.md), [Word-комплект практик 5–6](practice-5-6/README.md).

Исторические редакции сохраняют исходные даты, оценки и статусы. Их незавершённые функции не подменяют текущую архитектуру, а условные часы не являются табелем. Word-комплект сохранён как учебная история, актуальная версия для проверки реализации — Markdown редакции 14.12.2026. Документы и проверки не заменяют одобрение преподавателя.
