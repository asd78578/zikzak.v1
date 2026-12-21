# ZikZak Messenger

Серверная часть мессенджера на Java 21 и Spring Boot 3.3.2. Участники личного чата отправляют сообщения через REST, получают обновления через STOMP и загружают историю по курсору.

## Что запустить

| Задача | Команда из корня проекта в PowerShell |
|---|---|
| Поднять четыре PostgreSQL, Kafka и Zipkin | `docker compose up -d --wait` |
| Собрать и запустить все 10 контейнеров | `.\start-full.ps1` |
| Запустить готовые образы без пересборки | `docker compose -f docker-compose.yml -f docker-compose.full.yml up -d --no-build --wait --wait-timeout 180` |

При первом запуске сначала настройте окружение. Запуск инфраструктуры сам по себе не останавливает уже работающие приложения.

## Первичная настройка

Понадобятся JDK 21 с утилитой `jar`, Maven 3.9, PowerShell и Docker Desktop с Linux-контейнерами и Docker Compose. Проверьте `mvn -version` и `docker info`.

1. Если в проекте уже есть `.env`, сохраните его. Для новой установки выполните команду ниже.

   ```powershell
   if (!(Test-Path .env)) { Copy-Item .env.example .env }
   ```

2. Заполните в локальном `.env` пароли четырёх баз и общий `JWT_SECRET` в Base64. Для нового окружения можно получить 48 случайных байт следующей командой. Результат сохраните только в локальном файле.

   ```powershell
   $bytes = New-Object byte[] 48
   $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
   try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
   [Convert]::ToBase64String($bytes)
   ```

3. Для существующих томов сохраните действующие учётные данные PostgreSQL и ID кластера Kafka. Изменение пароля в файле само по себе не меняет пароль в существующей базе. Не публикуйте `.env`, JWT и полный вывод `docker compose config`.
4. Проверьте внешний том командой `docker volume inspect zikzak_kafka_data`. Если ожидаете существующие данные, а том отсутствует, остановитесь и проверьте контекст Docker и резервную копию. Только для новой пустой установки создайте том и подготовьте его для пользователя Kafka 3.7.1.

   ```powershell
   docker volume create zikzak_kafka_data
   docker run --rm --user 0:0 -v zikzak_kafka_data:/data --entrypoint chown apache/kafka:3.7.1 1000:1000 /data
   docker run --rm --entrypoint /opt/kafka/bin/kafka-storage.sh apache/kafka:3.7.1 random-uuid
   ```

   Для нового кластера внесите полученный ID в `KAFKA_CLUSTER_ID`. Для уже инициализированного тома используйте исходный `cluster.id` из `meta.properties`.

5. Проверьте конфигурацию и запустите проект.

   ```powershell
   docker compose -f docker-compose.yml -f docker-compose.full.yml config --quiet
   if ($LASTEXITCODE -ne 0) { throw "Compose configuration failed" }
   .\start-full.ps1
   ```

Скрипт собирает JAR локально через Maven с пропуском тестов. Затем Compose использует `Dockerfile.runtime` и каталог `target` каждого модуля. После изменения Java-кода запустите скрипт повторно. Если политика PowerShell запрещает запуск, проверьте `Get-ExecutionPolicy -List`. Для проверенного локального скрипта при разрешённой политике организации можно задать `Set-ExecutionPolicy -Scope Process -ExecutionPolicy RemoteSigned` на время сеанса.

## Сервисы и порты хоста

| Приложение | HTTP | Назначение | PostgreSQL |
|---|---:|---|---:|
| auth-service | 8081 | Регистрация, вход, JWT и обновление токенов | 5432 |
| user-service | 8082 | Профиль и отображаемое имя | 5433 |
| chat-service | 8083 | Участники, список чатов и последнее сообщение | 5435 |
| message-service | 8084 | Отправка, история, изменение и мягкое удаление | 5439 |

Порты приведены для локального шаблона. В сети Compose все PostgreSQL слушают порт 5432. Kafka доступна с хоста по `localhost:9092`, внутри сети по `kafka:29092`. Интерфейс [Zipkin](http://localhost:9411) доступен на порту 9411.

## Как проходит сообщение

1. Пользователь получает токен через `POST /api/v1/auth/login`. Для REST передаёт его в заголовке `Authorization: Bearer <token>`.
2. При `POST /api/v1/chats/{chatId}/messages` сервис сообщений проверяет участие через `GET /api/v1/chats/{chatId}/membership/me` в chat-service.
3. Сервис сохраняет сообщение в PostgreSQL, отправляет обновление подписчикам `/topic/chats/{chatId}` через STOMP на `/ws` и публикует событие в Kafka.
4. Chat-service обрабатывает событие из `message.events.v1`, регистрирует его ID в `processed_message_events` и обновляет последнее сообщение чата. Топик для проблемных событий — `message.events.v1.DLT`.
5. Для сверки доставки сравните ID из ответа HTTP 201, события STOMP и истории `GET /api/v1/chats/{chatId}/messages/cursor?size=20`. Если `hasMore=true`, передайте `nextBeforeId` в параметре `beforeId`.

## Отладка в IntelliJ IDEA

Из полного окружения остановите только тот сервис, который будете запускать в IDE. Пример для message-service:

```powershell
$full = @('-f','docker-compose.yml','-f','docker-compose.full.yml')
docker compose @full stop message-service
```

В конфигурации Run/Debug задайте переменные из настроек приложения, включая `JWT_SECRET`, `MESSAGE_DB_USER` и `MESSAGE_DB_PASSWORD`. Проверьте адреса хоста для PostgreSQL (5439), Chat (8083), Kafka (9092) и Zipkin (9411). Compose читает локальный файл окружения для своих контейнеров. Для процесса IDE настройте переменные отдельно.

После отладки остановите Java-процесс в IDE и выполните `docker compose @full start message-service`. Чтобы оставить только инфраструктуру, выполните `docker compose @full stop auth-service user-service chat-service message-service`.

## Тесты и диагностика

```powershell
mvn -pl auth-service,user-service,chat-service,message-service -am test
```

Для интеграционных тестов Testcontainers нужен работающий Docker. Отчёты находятся в `target/surefire-reports` каждого модуля.

```powershell
$full = @('-f','docker-compose.yml','-f','docker-compose.full.yml')
docker compose @full ps -a
docker compose @full logs --tail 60 message-service chat-service
docker exec zikzak-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:29092 --group chat-service --describe
Invoke-RestMethod http://localhost:9411/api/v2/services
```

Статус healthy дополните запросом с авторизацией. При HTTP 401 проверьте токен через `GET /api/v1/auth/me`. При HTTP 403 проверьте участие в чате. Для отказа в подписке сопоставьте STOMP ERROR с записью `NOT_CHAT_MEMBER` для нужного чата и времени. Один тайм-аут не подтверждает отказ.

## Остановка с сохранением контейнеров

```powershell
docker compose -f docker-compose.yml -f docker-compose.full.yml stop
```

Данные хранятся в четырёх томах PostgreSQL и внешнем томе Kafka. Не используйте `down -v` для обычной остановки. Перед миграцией сохраните резервные копии.
