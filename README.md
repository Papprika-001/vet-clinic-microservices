[![Vet Clinic CI/CD Pipeline](https://github.com/Papprika-001/vet-clinic-microservices/actions/workflows/ci-cd.yml/badge.svg)](https://github.com/Papprika-001/vet-clinic-microservices/actions/workflows/ci-cd.yml)

# Лабораторная работа №3. Декомпозиция и проектирование микросервисной системы: «Ветеринарная клиника»

---

## Шаг 1. Анализ предметной области

### Описание системы
Информационная система сети ветеринарных клиник автоматизирует онлайн-запись питомцев на приём, ведение электронных медицинских карт (история болезней, вакцинация, диагностические снимки), расчёт стоимости услуг с онлайн-предоплатой и автоматические напоминания владельцам. Система обслуживает владельцев животных, ветеринарных врачей и администраторов клиники. Единой точкой входа для веб- и мобильного приложения служит API Gateway, а межсервисное синхронное взаимодействие строится на базе **gRPC**, при этом каждый сервис владеет собственной изолированной базой данных **PostgreSQL**.

### Акторы
**Пользователи системы:**
* **Владелец питомца (`OWNER`)** — регистрирует питомцев, выбирает врача и услугу, записывается на приём, вносит предоплату, просматривает медкарту и получает уведомления.
* **Ветеринарный врач (`VET`)** — просматривает своё расписание записей, заполняет медицинскую карту по итогам приёма, прикрепляет результаты анализов и снимки (УЗИ/рентген).
* **Администратор клиники (`ADMIN`)** — управляет справочником филиалов, врачей, прайс-листом услуг и графиком смен, помогает с отменой/переносом записей.

**Внешние системы:**
* **Платёжный шлюз (ЮKassa / CloudPayments)** — принимает онлайн-оплату от клиента, возвращает ссылку на платёжную форму, отправляет вебхуки о результате оплаты и выполняет возвраты (refunds).
* **SMS / Email / Push-провайдеры (SMS.ru, SMTP, FCM)** — доставляют подтверждения записей, напоминания о визите и уведомления о готовности анализов.

### Ключевые пользовательские сценарии
1. **Как владелец питомца**, я хочу посмотреть список врачей, услуг и свободных слотов в нужном филиале, **чтобы** выбрать удобное время для визита.
2. **Как владелец питомца**, я хочу создать профиль своего животного (вид, порода, вес, аллергии), **чтобы** врач видел анамнез до начала приёма.
3. **Как владелец питомца**, я хочу записаться на приём онлайн и внести предоплату в течение 15 минут, **чтобы** гарантированно закрепить за собой слот врача.
4. **Как владелец питомца**, я хочу отменить запись и получить автоматический возврат предоплаты, **чтобы** не потерять деньги при изменении планов.
5. **Как ветеринарный врач**, я хочу после приёма внести диагноз, назначения и прикрепить PDF-анализы/рентген к медкарте питомца, **чтобы** история лечения сохранялась централизованно.
6. **Как владелец питомца**, я хочу автоматически получать SMS/Push о подтверждении записи, отмене и готовности результатов анализов, **чтобы** ничего не пропустить.
7. **Как администратор клиники**, я хочу обновлять расписание врачей и стоимость процедур в прайс-листе, **чтобы** клиенты всегда видели актуальные цены и слоты.

### Доменные события (упрощённый Event Storming)
* `УслугаОбновлена` / `ГрафикВрачаОбновлён`
* `ПитомецЗарегистрирован`
* `СлотУдержан` → `ЗаписьСоздана`
* `ПлатёжСоздан` → `ПлатёжПрошёл` (`payment.completed`) / `ПлатёжОтклонён` (`payment.failed`)
* `ЗаписьПодтверждена` (`appointment.confirmed`) / `ЗаписьОтменена` (`appointment.cancelled`) / `ВремяОплатыИстекло` (`appointment.expired`)
* `ВозвратЗапрошен` (`billing.refund.requested`) → `ВозвратВыполнен` (`payment.refunded`)
* `МедЗаписьДобавлена` (`medical.record.created`)
* `УведомлениеОтправлено`

### Ограниченные контексты и глоссарии

1. **Контекст «Каталог и расписание клиники» (`clinic-catalog-service`)**
   * **Услуга (`ServiceItem`)** — позиция прайс-листа с фиксированной длительностью, ценой и признаком обязательной предоплаты.
   * **Ветеринар (`Veterinarian`)** — специалист клиники со специализацией, привязкой к филиалу и графиком смен.
   * **Рабочий слот (`WorkSlot`)** — базовый временной интервал работы врача (без учёта статуса конкретной клиентской брони).
2. **Контекст «Пациенты и медкарты» (`patient-service`)**
   * **Пациент / Питомец (`Pet`)** — животное с клиническим профилем (вид, порода, вес, номер чипа, аллергии).
   * **Владелец (`Owner`)** — контактное лицо, несущее ответственность за питомца.
   * **Медицинская запись (`MedicalRecord`)** — заключение врача, диагноз, назначения и ссылки на диагностические файлы в S3.
3. **Контекст «Записи на приём» (`appointment-service`)**
   * **Запись (`Appointment`)** — забронированный визит питомца к врачу в конкретный слот со статусом жизненного цикла (`PENDING_PAYMENT`, `CONFIRMED`, `COMPLETED`, `CANCELLED`, `EXPIRED`).
   * **Удержание слота (`SlotHold`)** — временная 15-минутная блокировка слота в Redis на время оплаты.
4. **Контекст «Биллинг и платежи» (`billing-service`)**
   * **Счёт (`Invoice`)** — финансовое требование по конкретной записи на приём.
   * **Платёж (`Payment`)** — транзакция во внешнем платёжном шлюзе со статусом и ключом идемпотентности.
   * **Возврат (`Refund`)** — компенсирующая операция возврата денежных средств клиенту.
5. **Контекст «Коммуникации» (`notification-service`)**
   * **Уведомление (`Notification`)** — факт доставки сообщения клиенту по каналу (SMS, Email, Push) на основе шаблона.
   * **Шаблон (`NotificationTemplate`)** — параметризованный текст сообщения для конкретного типа события.

---

## Шаг 2. Список и описание микросервисов

Авторизацию и аутентификацию выполняет **Keycloak**, единой точкой входа выступает **Kong API Gateway** — в число 5 бизнес-сервисов они не входят.

### 1. `clinic-catalog-service`
| Поле | Значение |
| :--- | :--- |
| **Название** | `clinic-catalog-service` |
| **Ответственность** | Хранение и выдача справочника филиалов, ветеринаров, прайс-листа услуг и базового расписания смен врачей. |
| **Владеет данными** | `Branch`, `Veterinarian`, `ServiceItem`, `WorkSchedule` (`catalog_db` в PostgreSQL). |
| **Предоставляет** | REST: `GET /api/v1/catalog/services`, `GET /api/v1/catalog/veterinarians`, `GET /api/v1/catalog/veterinarians/{vetId}/schedule`.<br>gRPC (`clinic_catalog.proto`): `GetServiceAndVetSlot`, `GetVeterinarian`. |
| **Зависит от** | Не зависит от других бизнес-сервисов (полностью автономен). |
| **Нефункциональные требования** | Соотношение чтений к записям ~100:1; целевая задержка p95 < 50 мс (за счёт кэширования в Redis); высокая доступность. |
| **Обоснование границы** | Разные нефункциональные требования (интенсивное чтение и кэширование отдельно от транзакционной записи); отдельная бизнес-возможность управления справочником. |

### 2. `patient-service`
| Поле | Значение |
| :--- | :--- |
| **Название** | `patient-service` |
| **Ответственность** | Ведение профилей владельцев и карточек питомцев, электронных медицинских карт, журнала прививок и диагностических вложений. |
| **Владеет данными** | `Owner`, `Pet`, `MedicalRecord`, `Vaccination`, `DiagnosticAttachment` (`patient_db` в PostgreSQL + файлы в MinIO). |
| **Предоставляет** | REST: `GET/POST /api/v1/pets`, `GET/POST /api/v1/pets/{petId}/medical-records`.<br>gRPC (`patient.proto`): `VerifyPetOwnership`.<br>Kafka (pub): `medical.record.created` (`vet.medical`). |
| **Зависит от** | gRPC → `clinic-catalog-service` (`GetVeterinarian` для отображения ФИО врача в выписке); Kafka (sub): `appointment.confirmed` (`vet.appointments`) для создания черновика визита. |
| **Нефункциональные требования** | Средняя нагрузка; строгие требования к сохранности и конфиденциальности медицинских данных; поддержка загрузки файлов до 50 МБ (снимки/PDF). |
| **Обоснование границы** | Независимая бизнес-возможность (клинический учёт и медкарта); владение медицинскими данными и файлами в S3, которые не нужны на этапе биллинга или поиска слотов. |

### 3. `appointment-service`
| Поле | Значение |
| :--- | :--- |
| **Название** | `appointment-service` |
| **Ответственность** | Онлайн-запись на приём, защита от двойного бронирования слота (удержание в Redis на 15 мин), управление жизненным циклом визита и оркестрация Саги. |
| **Владеет данными** | `Appointment`, `SlotHold`, `ProcessedEvent` (`appointment_db` в PostgreSQL + TTL-ключи в Redis). |
| **Предоставляет** | REST: `POST/GET /api/v1/appointments`, `GET /api/v1/appointments/{id}`, `POST /api/v1/appointments/{id}/cancel`.<br>Kafka (pub): `appointment.confirmed`, `appointment.cancelled`, `appointment.expired` (`vet.appointments`); команда `billing.refund.requested` (`vet.billing.commands`). |
| **Зависит от** | gRPC → `patient-service` (`VerifyPetOwnership`), `clinic-catalog-service` (`GetServiceAndVetSlot`), `billing-service` (`CreatePrepayment`); Kafka (sub): `payment.completed`, `payment.failed` (`vet.payments`). |
| **Нефункциональные требования** | Высокая критичность (ядро бизнеса); строгая защита от race condition при одновременной записи двух клиентов на один слот; p95 < 300 мс. |
| **Обоснование границы** | Ядро бизнес-логики со сложной конкурентной логикой бронирования слотов и управлением состоянием распределённой транзакции (Саги). |

### 4. `billing-service`
| Поле | Значение |
| :--- | :--- |
| **Название** | `billing-service` |
| **Ответственность** | Выставление счетов, создание онлайн-предоплат через внешний шлюз, приём и проверка криптографической подписи вебхуков, выполнение возвратов. |
| **Владеет данными** | `Invoice`, `Payment`, `Refund` (`billing_db` в PostgreSQL). |
| **Предоставляет** | REST: `GET /api/v1/invoices`, `GET /api/v1/invoices/{id}`, `POST /api/v1/payments/webhook`.<br>gRPC (`billing.proto`): `CreatePrepayment`.<br>Kafka (pub): `payment.completed`, `payment.failed`, `payment.refunded` (`vet.payments`). |
| **Зависит от** | Внешний платёжный шлюз (HTTPS); Kafka (sub): команда `billing.refund.requested` (`vet.billing.commands`). |
| **Нефункциональные требования** | Максимальная надёжность и строгие ACID-транзакции; обязательная идемпотентность всех платёжных операций; изолированный финансовый аудит. |
| **Обоснование границы** | Интеграция с внешним платёжным шлюзом, повышенные требования к безопасности и аудиту; сбой или смена шлюза не должны затрагивать логику расписания. |

### 5. `notification-service`
| Поле | Значение |
| :--- | :--- |
| **Название** | `notification-service` |
| **Ответственность** | Асинхронная отправка SMS, Email и Push-уведомлений владельцам питомцев о статусе записей, возвратах и готовности анализов. |
| **Владеет данными** | `NotificationLog`, `NotificationTemplate` (`notification_db` в PostgreSQL с полями `JSONB`). |
| **Предоставляет** | REST: `GET /api/v1/notifications`, `POST /internal/v1/notifications/send`. |
| **Зависит от** | Kafka (sub): `vet.appointments`, `vet.medical`, `vet.payments`; внешние SMS/SMTP/Push-провайдеры. |
| **Нефункциональные требования** | Eventual consistency; отказоустойчивые ретраи с Dead Letter Queue (DLQ); недоступность провайдера SMS не должна влиять на оформление записи. |
| **Обоснование границы** | Вспомогательная бизнес-возможность; слабая связность — сбой отправки SMS не должен ломать запись на приём или оплату. |

### Отвергнутые альтернативные варианты разбиения
1. **Объединение `appointment-service` и `billing-service` в один сервис** — отказались, так как финансовый модуль интегрируется с внешним платёжным шлюзом, требует отдельного аудита, строгой изоляции секретов подписи вебхуков и независимого цикла релизов при смене платёжного провайдера.
2. **Выделение `medical-records-service` отдельно от `patient-service`** — отказались, чтобы избежать излишнего дробления: медицинские записи тесно связаны с карточкой питомца (аллергии, вес, прививки), почти всегда читаются и изменяются совместно, поэтому их разделение создало бы лишние синхронные вызовы (распределённый монолит).
3. **Собственный `user-auth-service`** — отказались в пользу готового **Keycloak**, так как самостоятельная реализация OAuth 2.0 / OIDC и хранения хэшей паролей небезопасна и избыточна.

---

## Шаг 3. Выбор инфраструктурного ПО

| Компонент ПО | Какие сервисы используют | Обоснование выбора |
| :--- | :--- | :--- |
| **PostgreSQL** (5 отдельных БД: `catalog_db`, `patient_db`, `appointment_db`, `billing_db`, `notification_db`) | Все 5 бизнес-сервисов (строго своя БД на сервис) | Требуются строгие ACID-транзакции (финансовый учёт в `billing`, уникальность слотов в `appointment`), ссылочная целостность (`patient` ↔ `medical_records`) и поддержка `JSONB` для гибких параметров шаблонов и логов в `notification-service`. Общая БД между сервисами запрещена. |
| **Redis** | `clinic-catalog-service`, `appointment-service` | В `clinic-catalog-service` снимает нагрузку на чтение прайс-листа и графиков врачей (кэш с TTL). В `appointment-service` обеспечивает атомарное удержание слота на 15 минут через `SET key value NX EX 900`, предотвращая гонку при одновременной записи. |
| **MinIO (S3-совместимое хранилище)** | `patient-service` | Хранение бинарных файлов (рентген-снимки, УЗИ, PDF-результаты анализов) вне реляционной БД PostgreSQL, чтобы не раздувать бэкапы и индексы `patient_db`. |
| **Apache Kafka** | `appointment-service`, `billing-service`, `patient-service`, `notification-service` | Надёжный брокер событий с партиционированием по `appointmentId` (гарантия порядка событий одной записи), возможностью повторного чтения лога и доставкой одного события (`appointment.confirmed`) сразу нескольким независимым подписчикам (`notification-service` и `patient-service`). |
| **gRPC (HTTP/2 + Protobuf)** | `appointment-service`, `clinic-catalog-service`, `patient-service`, `billing-service` | Высокопроизводительный бинарный протокол для внутренних синхронных вызовов с жёсткой типизацией контрактов (`.proto`), встроенными таймаутами (deadlines) и поддержкой генерации клиентов/серверов на любом языке. |
| **Kong API Gateway** | Входная точка для всех клиентов | Единая точка входа, маршрутизация REST-запросов `/api/v1/*`, валидация JWT-токенов по ключам JWKS от Keycloak, rate limiting и централизованное логирование. |
| **Keycloak** | API Gateway (и клиенты для логина) | Готовое решение OAuth 2.0 / OpenID Connect для аутентификации и ролевой модели (`OWNER`, `VET`, `ADMIN`) без написания собственного сервиса пользователей. |

---

## Шаг 4. Схема взаимодействий и сценарии Саги

Редактируемый исходник всех трёх схем (4 вкладки внутри одного файла) находится в [`docs/architecture.drawio`](docs/architecture.drawio) — его можно открыть и изменить в [app.diagrams.net](https://app.diagrams.net/) или в VS Code.

### Архитектурная схема (Container View)
![Архитектура системы](docs/architecture.png)

### Таблица взаимодействий между сервисами
| № | Инициатор → Получатель | Тип | Протокол / Эндпоинт или событие | Назначение |
| :-: | :--- | :---: | :--- | :--- |
| 1 | Клиент → `clinic-catalog-service` (через Gateway) | sync | REST `GET /api/v1/catalog/services`, `/veterinarians` | Просмотр врачей, услуг и рабочих слотов |
| 2 | Клиент → `appointment-service` (через Gateway) | sync | REST `POST /api/v1/appointments` | Инициировать запись на приём |
| 3 | `appointment-service` → `patient-service` | sync | **gRPC** `PatientService.VerifyPetOwnership` | Проверить, что питомец существует и принадлежит владельцу |
| 4 | `appointment-service` → `clinic-catalog-service` | sync | **gRPC** `ClinicCatalogService.GetServiceAndVetSlot` | Проверить график врача, получить цену и длительность услуги |
| 5 | `appointment-service` → `billing-service` | sync | **gRPC** `BillingService.CreatePrepayment` | Создать счёт и получить `paymentUrl` на предоплату |
| 6 | `patient-service` → `clinic-catalog-service` | sync | **gRPC** `ClinicCatalogService.GetVeterinarian` | Получить ФИО и специализацию врача для выписки |
| 7 | `billing-service` → `appointment-service` | async | Kafka `vet.payments`: `payment.completed`, `payment.failed` | Подтвердить или отменить запись по итогам оплаты |
| 8 | `appointment-service` → `notification-service`, `patient-service` | async | Kafka `vet.appointments`: `appointment.confirmed` | Отправить подтверждение клиенту; создать черновик визита |
| 9 | `appointment-service` → `notification-service` | async | Kafka `vet.appointments`: `appointment.cancelled`, `appointment.expired` | Уведомить клиента об отмене или истечении брони |
| 10 | `appointment-service` → `billing-service` | async | Kafka `vet.billing.commands`: `billing.refund.requested` | Компенсирующая команда: вернуть деньги клиенту |
| 11 | `patient-service` → `notification-service` | async | Kafka `vet.medical`: `medical.record.created` | Уведомить владельца о готовности выписки/анализов |

### Диаграмма последовательности: успешная запись с предоплатой
![Успешный сценарий](docs/sequence-success.png)

### Диаграмма последовательности: сбои оплаты, истечение TTL и возврат (Сценарии 1–3)
![Сценарии 1-3: сбои оплаты и TTL](docs/sequence-failure.png)

### Диаграмма последовательности: сбой gRPC и дубликат события из Kafka (Сценарии 4–5)
![Сценарии 4-5: таймаут gRPC и идемпотентность](docs/sequence-failure-resilience.png)

**Описание обработки сбоев в Саге:**
1. **Оплата отклонена (`payment.failed`)**: `billing-service` публикует `payment.failed` → `appointment-service` переводит запись в `CANCELLED`, удаляет блокировку слота в Redis (слот мгновенно возвращается в продажу) и публикует `appointment.cancelled` для `notification-service`.
2. **Клиент не оплатил за 15 минут**: ключ в Redis истекает автоматически по TTL; фоновая задача в `appointment-service` переводит запись в `EXPIRED` и публикует `appointment.expired`.
3. **Поздняя оплата (после `EXPIRED`)**: `appointment-service` получает `payment.completed`, видит статус `EXPIRED` (слот уже мог занять другой клиент), **не** подтверждает запись, а отправляет компенсирующую команду `billing.refund.requested` в топик `vet.billing.commands`. `billing-service` выполняет автоматический возврат через платёжный шлюз и публикует `payment.refunded`.
4. **Сбой/таймаут gRPC при вызове `billing-service`**: `appointment-service` немедленно переводит запись в `CANCELLED`, удаляет ключ в Redis и возвращает клиенту `503 Service Unavailable`.
5. **Повторная доставка события из Kafka (дубликат)**: все потребители хранят обработанные `eventId` в локальной таблице `processed_events` в рамках той же транзакции PostgreSQL и игнорируют повторы (гарантия идемпотентности).

---

## Перечень асинхронных событий (Apache Kafka)

Полная машиночитаемая спецификация событий оформлена в [`api/asyncapi.yaml`](api/asyncapi.yaml).

| Событие / Команда | Топик Kafka | Ключ партиции | Издатель | Подписчики | Схема |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `payment.completed` | `vet.payments` | `appointmentId` | `billing-service` | `appointment-service` | [`asyncapi.yaml`](api/asyncapi.yaml) |
| `payment.failed` | `vet.payments` | `appointmentId` | `billing-service` | `appointment-service` | [`asyncapi.yaml`](api/asyncapi.yaml) |
| `payment.refunded` | `vet.payments` | `appointmentId` | `billing-service` | `notification-service` | [`asyncapi.yaml`](api/asyncapi.yaml) |
| `appointment.confirmed` | `vet.appointments` | `appointmentId` | `appointment-service` | `notification-service`, `patient-service` | [`asyncapi.yaml`](api/asyncapi.yaml) |
| `appointment.cancelled` | `vet.appointments` | `appointmentId` | `appointment-service` | `notification-service` | [`asyncapi.yaml`](api/asyncapi.yaml) |
| `appointment.expired` | `vet.appointments` | `appointmentId` | `appointment-service` | `notification-service` | [`asyncapi.yaml`](api/asyncapi.yaml) |
| `billing.refund.requested` | `vet.billing.commands` | `appointmentId` | `appointment-service` | `billing-service` | [`asyncapi.yaml`](api/asyncapi.yaml) |
| `medical.record.created` | `vet.medical` | `petId` | `patient-service` | `notification-service` | [`asyncapi.yaml`](api/asyncapi.yaml) |

---

## Шаг 5. Контракты API

### Спецификации OpenAPI 3.1.0 (REST / Gateway + тег `internal`)
* [`api/clinic-catalog-service.yaml`](api/clinic-catalog-service.yaml) — каталог услуг, врачей и расписаний
* [`api/patient-service.yaml`](api/patient-service.yaml) — питомцы и электронные медицинские карты
* [`api/appointment-service.yaml`](api/appointment-service.yaml) — онлайн-запись, удержание слотов и отмена
* [`api/billing-service.yaml`](api/billing-service.yaml) — счета, предоплаты и вебхуки шлюза
* [`api/notification-service.yaml`](api/notification-service.yaml) — история и отправка уведомлений

### Спецификация асинхронных событий (AsyncAPI 3.0.0)
* [`api/asyncapi.yaml`](api/asyncapi.yaml) — топики Kafka, издатели, подписчики и JSON-схемы конвертов событий

### Межсервисные контракты gRPC (Protocol Buffers v3)
* [`api/proto/clinic_catalog.proto`](api/proto/clinic_catalog.proto) — `GetServiceAndVetSlot`, `GetVeterinarian`
* [`api/proto/patient.proto`](api/proto/patient.proto) — `VerifyPetOwnership`
* [`api/proto/billing.proto`](api/proto/billing.proto) — `CreatePrepayment`

---

# Лабораторная работа №4. Реализация микросервисов

## Выбор стека технологий
* **Язык и фреймворк:** Java 17 + **Spring Boot 3.2.5** (`spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-boot-starter-test`). Обоснование: единый корпоративный стек, встроенный `RestClient` для синхронных вызовов, удобный `@RestControllerAdvice` для единой модели ошибок RFC 7807 (`application/problem+json`) и встроенное логирование **SLF4J + Logback**.
* **Хранилище данных:** изолированная **H2 in-memory БД** в каждом сервисе (`catalog_db`, `patient_db`, `appointment_db`, `billing_db`, `notification_db`) — позволяет запускать и тестировать систему локально без ручной установки PostgreSQL, сохраняя принцип Database-per-Service.
* **Логирование:** во всех сервисах подключён стандартный для Spring Boot логгер **SLF4J (`org.slf4j.Logger` / `LoggerFactory`)**, который выводит в консоль трассировку входящих запросов, межсервисных вызовов, событий брокера и шагов компенсации Саги.
* **Интерфейс:** пользовательский интерфейс (UI) намеренно не создаётся; тестирование и демонстрация выполняются через **Postman** (`postman/vet-clinic-lab4.postman_collection.json`).

## Реализованные сервисы и компоненты

| Сервис / Модуль | Порт | Путь | Назначение |
| :--- | :-: | :--- | :--- |
| `api-gateway` | `8080` | `services/api-gateway` | Единая точка входа, маршрутизация `/api/v1/*`, мок проверки JWT (`Bearer demo-owner-token`, `demo-vet-token`). |
| `clinic-catalog-service` | `8081` | `services/clinic-catalog-service` | Справочник услуг, ветеринаров, расписание и валидация слота (H2 `catalog_db`). |
| `patient-service` | `8082` | `services/patient-service` | Питомцы, проверка владельца, электронные медкарты (H2 `patient_db`). |
| `appointment-service` | `8083` | `services/appointment-service` | Онлайн-запись, удержание слотов, оркестратор Саги и компенсации (H2 `appointment_db`). |
| `billing-service` | `8084` | `services/billing-service` | Счета, предоплата, обработка вебхуков и возвраты (H2 `billing_db`). |
| `notification-service` | `8085` | `services/notification-service` | Асинхронные SMS/Email-уведомления по событиям (H2 `notification_db`). |
| `event-broker` (мок) | `8089` | `mocks/event-broker` | In-memory брокер событий (замена Kafka для локального запуска) с журналом `GET /events`. |
| WireMock stub (мок) | — | `mocks/wiremock` | Конфигурация заглушки внешнего платёжного шлюза. |

## Что работает реально, а что через моки
* **Реальные межсервисные синхронные вызовы (HTTP REST по `/internal/v1/...`):**
  1. `appointment-service` → `patient-service` (`GET /internal/v1/pets/{petId}/verify`)
  2. `appointment-service` → `clinic-catalog-service` (`GET /internal/v1/catalog/validate-slot`)
  3. `appointment-service` → `billing-service` (`POST /internal/v1/payments`)
  4. `patient-service` → `clinic-catalog-service` (`GET /internal/v1/catalog/veterinarians/{vetId}`)
* **Асинхронные взаимодействия (через in-memory мок-брокер `mocks/event-broker`):**
  1. `billing-service` → `appointment-service` (`vet.payments`: `payment.completed`, `payment.failed`)
  2. `appointment-service` → `notification-service` и `patient-service` (`vet.appointments`: `appointment.confirmed`, `appointment.cancelled`, `appointment.expired`)
  3. `appointment-service` → `billing-service` (`vet.billing.commands`: `billing.refund.requested`)
  4. `billing-service` → `notification-service` (`vet.payments`: `payment.refunded`)
  5. `patient-service` → `notification-service` (`vet.medical`: `medical.record.created`)
* **Моки внешней инфраструктуры:** Keycloak (мок проверки `Bearer`-токена в `api-gateway`), Redis (потокобезопасная `ConcurrentHashMap` блокировок слотов в `appointment-service`), ЮKassa (имитация вебхука + стаб WireMock), SMS-провайдер (логирование в `notification-service`).

## Инструкция по запуску и проверке

### Вариант 1: Локальный запуск через Maven (рекомендуется, Docker не нужен)
Требуются **Java 17+** и **Maven 3.8+** (либо запуск классов `*Application` прямо из IntelliJ IDEA).

1. **Прогнать все unit- и интеграционные тесты одной командой из корня репозитория:**
   ```bash
   mvn test
   ```
2. **Запустить сервисы** (в отдельных терминалах или через вкладку *Services* в IntelliJ IDEA):
   ```bash
   mvn -f mocks/event-broker/pom.xml spring-boot:run
   mvn -f services/clinic-catalog-service/pom.xml spring-boot:run
   mvn -f services/patient-service/pom.xml spring-boot:run
   mvn -f services/billing-service/pom.xml spring-boot:run
   mvn -f services/notification-service/pom.xml spring-boot:run
   mvn -f services/appointment-service/pom.xml spring-boot:run
   mvn -f services/api-gateway/pom.xml spring-boot:run
   ```

### Вариант 2: Запуск через Docker Compose
```bash
docker compose up
```

### Проверка сценариев через Postman
1. Импортируйте файл [`postman/vet-clinic-lab4.postman_collection.json`](postman/vet-clinic-lab4.postman_collection.json) в Postman (*Import → выбрать JSON*).
2. Последовательно выполните запросы в папке **«1. Happy Path»** (переменные `appointmentId` и `paymentId` сохранятся автоматически).
3. Выполните папки **«2. Сценарий сбоя №1»**, **«3. Сценарий сбоя №2»** и **«4. Проверка идемпотентности и ошибок»**.
4. Подробное описание всех шагов и ожидаемых ответов приведено в [`docs/demo-scenarios.md`](docs/demo-scenarios.md).

---

# Реализация CI/CD

* **Работающий пайплайн (GitHub Actions):** [github.com/Papprika-001/vet-clinic-microservices/actions](https://github.com/Papprika-001/vet-clinic-microservices/actions)
* **Конфигурация пайплайна:** [`.github/workflows/ci-cd.yml`](.github/workflows/ci-cd.yml)
* **Подробное описание CI/CD, секретов, кэширования и сценариев демонстрации:** [`docs/cicd.md`](docs/cicd.md)

## Что делает пайплайн на каждом этапе
Пайплайн автоматически запускается при `push` и `pull_request` в ветку `main` (а также вручную через `workflow_dispatch`):
1. **`openapi-lint`** — проверяет валидность всех 5 OpenAPI-спецификаций (`api/*-service.yaml`) с помощью **Redocly CLI**.
2. **`build-and-test`** — в матрице параллельно собирает и запускает unit- и интеграционные тесты (`mvn test`) для всех 6 сервисов (`clinic-catalog-service`, `patient-service`, `appointment-service`, `billing-service`, `notification-service`, `api-gateway`) с кэшированием зависимостей Maven (`cache: 'maven'`) и сохранением отчётов Surefire.
3. **`docker-package-and-publish` (CD)** — собирает multi-stage Docker-образы всех 6 сервисов с кэшированием слоёв Buildx и (при `push` в `main`) публикует их в **GitHub Container Registry (`ghcr.io`)** с авторизацией через встроенный защищённый `${{ secrets.GITHUB_TOKEN }}`.
4. **`deploy-staging-smoke` (CD)** — скачивает опубликованный образ `clinic-catalog-service:latest` из `ghcr.io`, запускает контейнер на раннере и проверяет его работоспособность smoke-тестом (`GET /api/v1/catalog/services`).

## Как запустить проверку локально и в CI
* **Локально (эквивалент этапов CI):**
  ```bash
  # 1. Линтинг OpenAPI-контрактов
  npx @redocly/cli@latest lint api/*-service.yaml

  # 2. Сборка и прогон всех тестов
  mvn test

  # 3. Локальная сборка Docker-образа (пример для clinic-catalog-service)
  docker build -t vet-clinic-catalog:local ./services/clinic-catalog-service
  ```
* **В GitHub Actions:** откройте вкладку **Actions → Vet Clinic CI/CD Pipeline** и нажмите **Run workflow** (или сделайте `git push` в `main` / откройте Pull Request).
