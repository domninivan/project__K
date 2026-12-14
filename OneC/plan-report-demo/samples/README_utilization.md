# Тестовые JSON для отчёта «Использование производственных мощностей» (#69)

Все файлы тестовые, не данные Java. Период 14–20.12.2026 (to = 21.12 00:00, исключительно).

| Файл | Ожидаемый результат |
|---|---|
| utilization_basic.json | TURN-001: фонд 40,00; утверждено 28,00; резерв 8,00; свободно 4,00; 90,00 %. Итого то же |
| utilization_weighted_total.json | A-001 8,00/8,00 → 100 %; B-001 4,00/0 → 0 %. Итого фонд 12,00, занято 8,00, свободно 4,00, **66,67 %** (не 50 %) |
| utilization_zero_capacity.json | Фонд 0, загрузка «—», без деления на ноль |
| utilization_empty.json | «Нет данных за выбранный период», станков нет |
| utilization_multi.json | Порядок: TURN-001 90, GRND-001 50, OLD-001 50 — по коду среди равных, MILL-001 20, OFF-001 «—» в конце. Итого 128,00 / 68,00 / 60,00 / 53,13 % |
| utilization_daily_days.json | Детализация TURN-001: 7 дней, суббота и воскресенье с фондом 0 и «—»; сумма дней = utilization_basic |
| utilization_daily_days_revision_mismatch.json | Ревизия 16 против 15 у сводки: «Данные изменились, обновите отчёт» |
| utilization_invalid_negative.json | Ошибка: отрицательное значение |
| utilization_invalid_duplicate_center.json | Ошибка: workCenterId повторяется |
| utilization_invalid_totals.json | Ошибка: итоги не сходятся |
| utilization_invalid_missing_field.json | Ошибка: нет поля proposedSeconds |
| utilization_invalid_free.json | Ошибка: свободно не равно фонд − занято |
| utilization_invalid_broken.json | Ошибка: файл не является корректным JSON |

Поля станка в сводке: `workCenterId`, `workCenterCode`, `workCenterTitle` и показатели загрузки. Поле `active` отчётный API не возвращает; статус архивирования в сводке не выводится. В списке выбора станков используется отдельный API с полями `id`, `code`, `title`, `active`.
