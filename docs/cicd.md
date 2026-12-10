# Настройка CI/CD для микросервисной системы «Ветеринарная клиника» 

## 1. Выбор платформы CI/CD
В качестве платформы CI/CD выбран **GitHub Actions**.

**Обоснование выбора:**
* Исходный код проекта уже размещён на GitHub (`Papprika-001/vet-clinic-microservices`) — пайплайн запускается нативно без настройки стороннего CI-сервера (в отличие от Jenkins или TeamCity).
* Встроенный реестр контейнеров **GitHub Container Registry (`ghcr.io`)** позволяет публиковать Docker-образы всех сервисов без регистрации на Docker Hub и без ручного хранения паролей.
* Бесплатные облачные раннеры (`ubuntu-latest`) с предустановленными Docker и Buildx, а также встроенное кэширование зависимостей Maven и слоёв Docker.
* Поддержка **матричной стратегии (`strategy.matrix`)**: один компактный YAML-файл автоматически и параллельно собирает, тестирует и упаковывает все 6 сервисов.

---

## 2. Структура пайплайна (`.github/workflows/ci-cd.yml`)

Пайплайн запускается автоматически при каждом **`push` в ветку `main`**, при создании **`pull_request` в `main`**, а также вручную через кнопку **Run workflow** (`workflow_dispatch`).

| № | Этап (Job) | Что выполняет | Когда запускается |
| :-: | :--- | :--- | :--- |
| 1 | `openapi-lint` | Проверяет все 5 OpenAPI-спецификаций в `api/*-service.yaml` через **Redocly CLI**. | На каждый `push` / `PR`. |
| 2 | `build-and-test` | Параллельно по матрице для всех 6 сервисов (`clinic-catalog`, `patient`, `appointment`, `billing`, `notification`, `api-gateway`): компиляция, запуск unit- и интеграционных тестов (`mvn test`), сборка JAR и сохранение отчётов Surefire. | На каждый `push` / `PR`. |
| 3 | `docker-package-and-publish` | Собирает multi-stage Docker-образы для всех 6 сервисов (с кэшем слоёв Buildx). При `push` в `main` публикует образы в **`ghcr.io/papprika-001/vet-clinic-microservices/<service>:latest`** и с тегом `sha-<commit>`. При PR только проверяет сборку (`push: false`). | Только если этапы 1 и 2 зелёные. |
| 4 | `deploy-staging-smoke` | Скачивает свежий опубликованный образ `clinic-catalog-service:latest` из `ghcr.io`, поднимает контейнер на раннере и выполняет smoke-тест (`GET /api/v1/catalog/services`). | Только на `push` в `main` после этапа 3. |

---

## 3. Безопасность секретов и кэширование

### Хранение секретов
* В коде и YAML-файлах **нет** паролей, ключей или токенов.
* Для авторизации в реестре `ghcr.io` используется встроенный эфемерный токен GitHub Actions **`${{ secrets.GITHUB_TOKEN }}`** с минимально необходимыми правами (`contents: read`, `packages: write`), который автоматически отзывается сразу после завершения прогона.

### Кэширование для ускорения сборки
1. **Кэш Maven-зависимостей:** в шаге `actions/setup-java@v4` включён параметр `cache: 'maven'` — каталог `~/.m2/repository` кэшируется между запусками, сокращая время сборки Spring Boot сервисов.
2. **Кэш слоёв Docker:** в `docker/build-push-action@v6` используются `cache-from: type=gha` и `cache-to: type=gha,mode=max` + multi-stage `Dockerfile` (сначала копируется только `pom.xml` и выполняется `mvn dependency:go-offline`, и только потом копируется `src/`).

---

## 4. Инструкция по настройке на GitHub и проверке работы

### Первичная настройка прав (если понадобится)
В файле `.github/workflows/ci-cd.yml` уже указаны `permissions: packages: write`, но убедитесь в настройках репозитория:
* **Settings → Actions → General → Workflow permissions** → выбрано **Read and write permissions**.

### Проверка успешного прогона (Happy Path CI/CD)
1. Залейте файлы ЛР №5 в ветку `main` (`git add . && git commit -m "Lab 5: Add GitHub Actions CI/CD" && git push`).
2. Откройте вкладку **Actions** вашего репозитория: [github.com/Papprika-001/vet-clinic-microservices/actions](https://github.com/Papprika-001/vet-clinic-microservices/actions).
3. Убедитесь, что все 4 этапа (`OpenAPI Lint`, `Build & Test` × 6, `Docker Build & Push` × 6, `Staging Smoke Deploy`) завершились с зелёной галочкой.
4. Откройте раздел **Packages** в профиле GitHub — там появятся опубликованные Docker-образы сервисов в `ghcr.io`.

### Демонстрация неуспешного прогона (Fail-Fast / защита ветки)
Чтобы продемонстрировать преподавателю, как пайплайн блокирует сломанный код:
1. Создайте тестовую ветку: `git checkout -b test/broken-ci`.
2. Намеренно сломайте проверку в одном из тестов, например в `services/clinic-catalog-service/src/test/java/ru/vetclinic/catalog/CatalogControllerTest.java` замените `.value(2500.0)` на `.value(9999.0)`.
3. Отправьте ветку и откройте **Pull Request** в `main`.
4. Пайплайн автоматически запустится и **упадёт на этапе `Build & Test (clinic-catalog-service)`**:
   * В логах шага `Run Unit & Integration Tests` отобразится точная причина (`AssertionError: JSON path "$.items[0].price" expected:<9999.0> but was:<2500.0>`).
   * Этапы `Docker Build & Push` и `Staging Smoke Deploy` **будут автоматически пропущены (Skipped)** — сломанный образ не попадёт в реестр и на staging.
   * Отчёт `test-reports-clinic-catalog-service` всё равно сохранится в артефактах прогона.
5. Сделайте скриншот красного прогона (и лога ошибки), затем закройте PR и удалите ветку `test/broken-ci`.

---

## 5. Демонстрация прогонов



* **Успешный прогон (зелёный пайплайн, все 4 этапа):** 

<img width="974" height="344" alt="image" src="https://github.com/user-attachments/assets/a856abc8-2aae-4b74-9f3f-b3fc365cbfe3" />

* **Неуспешный прогон (падение unit-теста и блокировка CD):** 

<img width="974" height="344" alt="image" src="https://github.com/user-attachments/assets/09d6bd5a-62a2-4831-b932-09e224a18a36" />

* **Опубликованные образы в GHCR:**

https://github.com/Papprika-001/vet-clinic-microservices/pkgs/container/vet-clinic-microservices%2Fclinic-catalog-service
