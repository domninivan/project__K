# JWT и доступ к заказам

Вся конфигурация безопасности находится в `src/main/resources/security-context.xml`:
провайдер проверки пароля, BCrypt, JWT, CORS, stateless filter chain и правила URL.
XML подключается через существующий `@ImportResource` приложения; Java SecurityConfig нет.
Используется Spring Security OAuth2 Resource Server для проверки Bearer JWT.

## Настройка и запуск

Для Dev Container храните `JWT_SECRET_BASE64` в `JavaBackend/production-java-backend/.env`: Base64 от
минимум 32 случайных байт. Compose передаёт переменные из этого файла сервису
`app` через `env_file`. Файл исключён из Git; шаблон — `JavaBackend/production-java-backend/.env.example`.
Dev Containers initializeCommand автоматически создаёт .env и ключ до запуска Compose. Существующий непустой ключ сохраняется. Для прямого запуска Compose порядок подготовки описан в docs/local-development.md.
Используйте один и тот же ключ при перезапусках: смена ключа делает прежние
токены недействительными. Не публикуйте `.env` и не добавляйте его в Git.

После изменения `.env` пересоздайте Dev Container (Dev Containers: Rebuild Container),
затем запускайте Java как обычно: `bash ./mvnw spring-boot:run` из каталога backend.
Обычный restart уже созданного контейнера не перечитывает env_file.
Java сама `.env` не читает: при запуске с Windows передайте ключ через окружение.

Пример разового запуска с Windows через PowerShell в каталоге JavaBackend
(генерирует новый временный ключ, для постоянного использования загрузите сохранённый):

```powershell
$jwtKeyBytes = [byte[]]::new(32)
[Security.Cryptography.RandomNumberGenerator]::Fill($jwtKeyBytes)
$env:JWT_SECRET_BASE64 = [Convert]::ToBase64String($jwtKeyBytes)
.\mvnw.cmd spring-boot:run
```

`JWT_TTL_SECONDS` по умолчанию 900 (15 минут), допустимо 60–86400.
`CORS_ALLOWED_ORIGIN` по умолчанию `http://localhost:5173`; при другом адресе
React задайте точный origin. Cookie-аутентификации нет; CSRF отключена для
этого Bearer-only API. При внешнем доступе используйте HTTPS.

Миграция V3 добавила nullable `production_order.client_id` с FK и индексом;
V12 переименовывает колонку в `manager_id`, сохраняя значения и внешний ключ.
Новые заказы получают владельца из проверенного principal. Старые заказы остаются
без владельца и доступны только планировщику. Назначение владельца выполняется
явно после проверки принадлежности; готовой автоматической привязки нет:

```sql
UPDATE production_order
SET manager_id = :verified_manager_id
WHERE id = :verified_order_id AND manager_id IS NULL;
```

Владелец должен быть существующим MANAGER. После привязки всех исторических заказов
отдельной будущей миграцией можно сделать manager_id обязательным. Старые даты,
статусы и позиции в этом блоке не мигрируются. Baseline существующей БД описан
в `docs/local-development.md`.

## Сотрудники и первый администратор

Роли MANAGER, ADMIN, PLANNER, SHOP_MANAGER, WORKER, REPORTING. Миграция V12
переводит существующих CLIENT в MANAGER без смены логинов, паролей и владельцев заказов.
MANAGER создаёт свои заказы и отвечает на предложение срока. PLANNER работает
с производственными планами. ADMIN не получает автоматически права PLANNER.

Открытая регистрация закрыта. `GET /api/admin/users` и `POST /api/admin/users`
требуют Bearer JWT администратора. Старый `/api/users` — защищённый ADMIN-алиас.

```json
{"fullName":"Иван Петров","username":"ivan-new","password":"your-password","role":"MANAGER"}
```

Создание — 201, дубликат логина — 409 USERNAME_TAKEN, неверные поля — 400.
Без JWT — 401, другая роль — 403. Пароль от 8 символов и до 72 байт UTF-8,
хранится BCrypt; пароль и хеш в список/ответ не включаются.

Для однократного создания первого администратора передайте окружение:

```text
JAVA_ADMIN_BOOTSTRAP_ENABLED=true
JAVA_ADMIN_USERNAME=admin
JAVA_ADMIN_PASSWORD=<свой пароль минимум 8 символов>
JAVA_ADMIN_FULL_NAME=Администратор
```

XML-инициализатор работает после Flyway. По умолчанию выключен. Создаёт первого
активного ADMIN только при его отсутствии; при повторе не сбрасывает пароль.
Существующий логин не повышается в роли: при коллизии выберите другой username.
После создания уберите параметры bootstrap, особенно пароль. Новых сотрудников
создавайте через API. При использовании `.env` его передаёт Compose; Java сама
этот файл не читает. Тестовые пароли существующих аккаунтов не меняются.

## Заказ менеджера и заказчик

`POST /api/orders` принимает обязательный объект customer:

```json
{"dueDate":"2099-01-01","comment":"Поставка","customer":{"customerName":"ООО Пример","contactPerson":"Анна","phone":"+7 900 000-00-00","email":""},"items":[{"productId":1,"quantity":20}]}
```

Обязательны customerName и хотя бы один контакт phone/email; пустые необязательные
строки нормализуются в null. Старые заказы без заказчика имеют customer=null.
Владелец берётся из JWT; присланный managerId не назначает другого владельца.
Ответ содержит `managerId`, `managerName` и `customer`. Текущий React уже использует
MANAGER и эти поля. `CLIENT` и `clientId/clientName` — исторические имена до V12,
не текущий контракт. Поле `clientResponse` сохраняет прежнее техническое имя
ответа менеджера на предложение срока и не обозначает отдельную роль клиента.

## Контракт для React

`POST /api/auth/login` с Content-Type application/json:

```json
{"username":"manager-login","password":"your-password"}
```

Успех 200:

```json
{"accessToken":"<JWT>","tokenType":"Bearer","expiresIn":900}
```

Последующие запросы отправляются с `Authorization: Bearer <JWT>`.
Текущий React хранит токен в `sessionStorage` под ключом `auth.accessToken`,
восстанавливая пользователя через `/api/me` после перезагрузки вкладки.
Refresh-токена нет: после истечения срока нужно войти повторно. Выход удаляет
токен из `sessionStorage`; обработка 1С хранит его только в памяти формы.
Выход не отзывает копии токена до истечения срока. Блокировка пользователя
или его удаление запрещает доступ сразу; роль перечитывается из БД на каждом запросе.

`GET /api/me` возвращает только `{id, fullName, role}`.
JWT содержит issuer, стабильный ID в sub, iat и exp; роль и хеш пароля в JWT не включаются.
Неверный, просроченный токен и неактивный пользователь → 401.
Действие чужой роли → 403. Чужой заказ, включая отмену, → 404.

## Права существующих API

| API | Доступ |
| --- | --- |
| POST /api/auth/login | Без токена |
| GET /api/me | Любой вошедший активный пользователь |
| GET/POST /api/admin/users, GET/POST /api/users | Только ADMIN |
| GET /api/products и /api/products/{id} | MANAGER, ADMIN, PLANNER, SHOP_MANAGER, WORKER |
| POST /api/orders | MANAGER, владелец из principal |
| GET /api/orders и /api/orders/{id} | MANAGER только свои; PLANNER все, включая старые без владельца |
| DELETE /api/orders/{id} | MANAGER только свой заказ до согласия на срок; после согласия — 409; повтор CANCELLED идемпотентен |
| POST /api/orders/{id}/date-response | MANAGER, только свой заказ и актуальный planId |
| /api/admin/** | ADMIN |
| /api/notifications, /api/notifications/unread-count, /api/notifications/{id}/read | MANAGER, только собственные уведомления |
| GET /api/reports/work-center-utilization | PLANNER или ADMIN |
| /api/planner/** | PLANNER |
| Остальные URL | Запрещены, кроме внутреннего /error |

Списки менеджера фильтруются запросом БД, а не после загрузки чужих заказов.
REPORTING имеет доступ только к `/api/me`: существующий отчёт загрузки доступен
PLANNER и ADMIN, а отдельного рабочего сценария REPORTING нет. SHOP_MANAGER и
WORKER дополнительно допускаются к чтению каталога API, но не имеют готовых
ролевых страниц React. Реализованные роли интерфейса — MANAGER, PLANNER и ADMIN.
Интеграция планирования, согласование, отказ и повторный расчёт сохраняются.
Отмена согласованного заказа менеджером запрещена; планировщик может отменить
план до начала производства. Эти действия используют существующие Java–Go методы.

## Проверки

`./mvnw test` проверяет XML, JWT, login, роли, CORS и бизнес-доступ к заказам.
Для PostgreSQL-тестов задайте JAVA_MIGRATION_TEST_URL, JAVA_MIGRATION_TEST_USER,
JAVA_MIGRATION_TEST_PASSWORD. Используйте исключительно отдельную тестовую БД:
AuthPostgresTest запускает приложение на её public и создаёт тестовые данные;
MigrationTest создаёт и удаляет свои уникальные схемы.
