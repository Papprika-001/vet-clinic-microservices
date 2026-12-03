# Демонстрационные сценарии (Лабораторная работа №4)

Все запросы выполняются через **Postman** (коллекция [`postman/vet-clinic-lab4.postman_collection.json`](../postman/vet-clinic-lab4.postman_collection.json)) строго через единую точку входа **API Gateway (`http://localhost:8080`)**. Пользовательский интерфейс (UI) не создаётся.

## Какие взаимодействия реальные, а какие через моки

| Взаимодействие | Реализация в ЛР №4 | Комментарий |
| :--- | :---: | :--- |
| Клиент → `api-gateway` (8080) → 5 сервисов | **Реальный HTTP** | Spring Boot прокси-шлюз, мок проверки JWT-токена (`Bearer demo-owner-token` / `demo-vet-token`). |
| `appointment-service` → `patient-service` (`verify`) | **Реальный HTTP** | Синхронный вызов `GET /internal/v1/pets/{petId}/verify`. |
| `appointment-service` → `clinic-catalog-service` (`validate-slot`) | **Реальный HTTP** | Синхронный вызов `GET /internal/v1/catalog/validate-slot`. |
| `appointment-service` → `billing-service` (`createPrepayment`) | **Реальный HTTP** | Синхронный вызов `POST /internal/v1/payments` с `Idempotency-Key`. |
| `patient-service` → `clinic-catalog-service` (`getVeterinarian`) | **Реальный HTTP** | Синхронный вызов `GET /internal/v1/catalog/veterinarians/{vetId}`. |
| Обмен событиями между сервисами (Kafka) | **In-memory мок-брокер** | `mocks/event-broker` (порт `8089`) хранит события в памяти и асинхронно доставляет их подписчикам. |
| Внешний платёжный шлюз (ЮKassa) | **Мок / WireMock** | Имитация вебхука через `POST /api/v1/payments/webhook` + стаб `mocks/wiremock/mappings/payment-gateway-stub.json`. |
| SMS / Email провайдер | **Мок (логирование)** | `notification-service` сохраняет запись в H2 и пишет `[MOCK SMS]` в лог SLF4J. |
| Базы данных сервисов | **H2 in-memory** | 5 отдельных изолированных H2-баз (`catalog_db`, `patient_db`, `appointment_db`, `billing_db`, `notification_db`). |

---

## Сценарий 1. Успешный сквозной сценарий (Happy Path)

Задействованы **все 5 бизнес-сервисов + API Gateway + Event Broker**.

1. **Просмотр каталога (`GET /api/v1/catalog/services`)** — возвращает прайс-лист из `clinic-catalog-service` (услуга `7c9e6679-7425-40de-944b-e07fc1f90ae7`, 2500 RUB, 30 мин).
2. **Создание записи (`POST /api/v1/appointments`)** с заголовками `Authorization: Bearer demo-owner-token` и `Idempotency-Key`:
   * `appointment-service` синхронно проверяет питомца в `patient-service`;
   * `appointment-service` синхронно проверяет врача и цену в `clinic-catalog-service`;
   * удерживает слот в памяти и сохраняет запись в статусе `PENDING_PAYMENT`;
   * синхронно вызывает `billing-service` для создания счёта;
   * возвращает `201 Created` с полями `id`, `paymentId`, `paymentUrl`, `status: "PENDING_PAYMENT"`.
3. **Успешная оплата (`POST /api/v1/payments/webhook`)** с `status: "SUCCEEDED"` и подписью `sha256=...`:
   * `billing-service` переводит счёт в `PAID` и публикует событие `payment.completed` в топик `vet.payments` (`event-broker`).
   * `appointment-service` получает `payment.completed`, переводит запись в `CONFIRMED` и публикует `appointment.confirmed` в топик `vet.appointments`.
   * `notification-service` получает `appointment.confirmed` и сохраняет SMS `APPOINTMENT_CONFIRMED`.
   * `patient-service` получает `appointment.confirmed` и логирует создание черновика визита.
4. **Проверка результата**:
   * `GET /api/v1/appointments/{id}` → `status: "CONFIRMED"`.
   * `GET /api/v1/notifications` → запись с `templateCode: "APPOINTMENT_CONFIRMED"`.
   * `GET http://localhost:8089/events` → видно всю цепочку событий (`payment.completed` → `appointment.confirmed`).

---

## Сценарий 2. Сбой оплаты и компенсация Саги (освобождение слота)

1. Клиент создаёт запись на слот `2026-12-15T11:00:00Z` (`201 Created`, статус `PENDING_PAYMENT`, слот заблокирован).
2. Приходит вебхук `POST /api/v1/payments/webhook` со статусом **`FAILED`**.
3. `billing-service` переводит счёт в `FAILED` и публикует `payment.failed` в `vet.payments`.
4. **Компенсация**: `appointment-service` получает `payment.failed`, переводит запись в `CANCELLED`, **снимает блокировку со слота** и публикует `appointment.cancelled` для `notification-service`.
5. **Проверка**: повторный запрос `POST /api/v1/appointments` на тот же слот `11:00` с новым `Idempotency-Key` успешно проходит (`201 Created`), что доказывает освобождение слота.

---

## Сценарий 3. Поздняя оплата после истечения 15 минут (компенсирующий возврат)

1. Клиент создаёт запись на слот `2026-12-15T12:00:00Z` (`PENDING_PAYMENT`).
2. Имитируется истечение 15-минутного таймера: `POST http://localhost:8083/internal/v1/appointments/{id}/expire` → статус `EXPIRED`, слот освобождён.
3. Приходит запоздалый вебхук `POST /api/v1/payments/webhook` с `status: "SUCCEEDED"`.
4. **Компенсация**: `appointment-service` получает `payment.completed`, видит статус `EXPIRED`, **не подтверждает** запись, а отправляет команду `billing.refund.requested` в топик `vet.billing.commands`.
5. `billing-service` получает команду, переводит счёт в статус **`REFUNDED`** и публикует `payment.refunded` → `notification-service` отправляет уведомление `PAYMENT_REFUNDED`.

---

## Сценарий 4. Идемпотентность, конфликты и единая модель ошибок (RFC 7807)

* **Повторный `POST /api/v1/appointments` с тем же `Idempotency-Key`** → возвращает уже созданную запись с тем же `id` (дубликат в БД не создаётся).
* **Попытка занять уже занятый слот с новым `Idempotency-Key`** → `409 Conflict`, `Content-Type: application/problem+json` с полями `type`, `title`, `status`, `detail`, `instance`, `traceId`.
* **Запрос без заголовка `Authorization: Bearer ...`** → `401 Unauthorized` в формате `application/problem+json`.
* **Остановка `billing-service` во время создания записи** → `appointment-service` немедленно откатывает запись в `CANCELLED`, снимает блокировку слота и возвращает `503 Service Unavailable` в формате `application/problem+json`.
