# Проверка #67: шаги 7–8

Запись о состоянии этапов 7 и 8 задачи #67 (фронтенд-интеграция ролей, каталога,
админки и заказчика с Java API). Ветка `feature/frontend-manager-admin-integration`.

## Шаг 7 — замена заглушек на компоненты #65

**Статус: заблокирован, изменений не требуется.**

- В репозитории нет React-компонентов #65 (только статические HTML-макеты в
  `docs/mockups/`, коммит `934beb2`). Открытого PR с компонентами #65 нет.
- Ветки `src/components/catalog/`, `src/components/admin/`,
  `src/components/equipment/`, `src/components/notifications/` отсутствуют.
- Временные заглушки лежат в `Frontend/src/pages/_stubs/` и повторяют контракт из
  `Frontend/docs/components-contract.md`. Они остаются до появления компонентов #65,
  после чего импорты заменяются, а `_stubs/` удаляется.

## Шаг 8 — E2E с Java #70/#71

**Статус: выполнен на уровне API. UI-E2E невозможен до появления компонентов #65
(в браузере работают только заглушки).**

### Окружение

- Java: `origin/feature/product-catalog-norms` (содержит #70 + #71), detached
  worktree, свежая БД `java_e2e_67` (PostgreSQL 17, Flyway мигрировал до V13).
- Администратор создан через `JAVA_ADMIN_BOOTSTRAP_*`.
- Проверка выполнялась HTTP-запросами (`curl`) к `http://localhost:8080`.

### Результаты (все пункты — PASS)

| Проверка | Результат |
| --- | --- |
| `POST /api/auth/login` + `GET /api/me` отдаёт `role: ADMIN` | 200, `role=ADMIN` |
| `GET /api/products` — каталог активных изделий | 200, summary без `operations` |
| `GET /api/admin/products?includeInactive=true` | 200, полные карточки с `operations`/`materials` |
| `POST /api/admin/products` (создание) | 201, `version=0` |
| `PUT /api/admin/products/{id}` с `expectedVersion` | 200, `version` увеличивается |
| `PUT` с устаревшим `expectedVersion` | 409 `Деталь уже изменена…`, форма не теряется |
| `PUT /api/admin/products/{id}/operations` (маршрут) | 200, новые операции `id:null` получают серверные id |
| `POST /api/admin/products/{id}/archive` | 200, `active=false` |
| повторный archive со старой версией | 409 |
| `GET /api/admin/users` | 200, список без паролей/хешей |
| `POST /api/admin/users` (создание сотрудника) | 201 |
| дубликат логина | 409 `USERNAME_TAKEN` |
| некорректная роль (`CLIENT`) | 400 `VALIDATION_ERROR` |
| `POST /api/orders` с `customer` (manager из JWT) | 200, `managerId`/`managerName` берутся из токена |
| заказ без `customer` | 400 `fieldErrors.customer` |
| заказ без телефона и email | 400 `customer.contactProvided` |
| `quantity=0` | 400 `items[0].quantity` |
| manager → `/api/admin/users` | 403 `FORBIDDEN` |
| admin → `/api/planner/**` | 403 `FORBIDDEN` |
| planner → `/api/admin/users` | 403 `FORBIDDEN` |
| planner → `/api/products` | 200 |
| без токена → `/api/products` | 401 `UNAUTHORIZED` |

### Вывод по контракту фронтенда

Ошибки сервера приходят в виде `{code, message, fieldErrors, retryable, status}` и
разбираются `httpClient.js`; `fieldErrors` нормализуются в `productData.js`.
Адаптеры и контейнеры (`adminProductsApi.js`, `adminUsersApi.js`, `productsApi.js`,
страницы админки, каталога и `OrderForm`) отправляют именно те DTO, которые ожидает
Java. Несоответствий контракта не найдено, правки кода не потребовались.

## Итог

- Шаг 7 — дождаться компонентов #65; заглушки корректны и подлежат замене.
- Шаг 8 — API-контракт подтверждён против Java #70/#71; UI-E2E остаётся на этап
  подключения реальных компонентов.

## Дополнительная проверка после ревью PR #72

- Список заказов планировщика показывает организацию из `customer.customerName`
  и отдельную колонку `managerName`. Карточка показывает также контакты заказчика.
- В редакторах карточки и маршрута появилась кнопка «Обновить данные».
  Перед заменой формы требуется подтверждение, автоматического повтора PUT нет.
- Проверено на реальных React-компонентах в DOM с подменёнными HTTP-ответами:
  сохранение возвращает 409; отмена обновления сохраняет введённые значения;
  GET с ошибкой 503 сохраняет форму; успешный GET загружает версию 2;
  следующий PUT отправляет expectedVersion=2 и новые данные/ID операций.
- `npm run build` проходит. Эти проверки не заменяют сквозную приёмку с Java.

Ручная проверка: открыть деталь в двух вкладках, сохранить изменения в первой,
во второй изменить поля и сохранить (409). Нажать «Обновить данные», отменить
и убедиться, что ввод остался. Повторить с подтверждением: форма заменяется
актуальными данными; после повторного редактирования сохранение проходит.
Повторить для маршрута. При недоступном API обновление должно оставлять ввод.
