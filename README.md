# minecraft-mcp

> Embedded **Model Context Protocol (Streamable HTTP)** server packaged as a zero-dependency Java 21 agent for **Minecraft Java 1.21.1 (NeoForge)**.

[![Build](https://github.com/unitethekingdom/minecraft-mcp/actions/workflows/build.yml/badge.svg)](https://github.com/unitethekingdom/minecraft-mcp/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/unitethekingdom/minecraft-mcp)](https://github.com/unitethekingdom/minecraft-mcp/releases/latest)
[![Java 21](https://img.shields.io/badge/Java-21-orange)](#быстрый-старт)
[![MCP](https://img.shields.io/badge/MCP-Streamable%20HTTP-blue)](#протокол-и-инструменты)
[![License: MIT](https://img.shields.io/badge/License-MIT-green)](LICENSE)

`minecraft-mcp` встраивает полноценный MCP-сервер прямо в JVM-агент (`minecraft-mcp.jar`) и запускается мгновенно при старте игры — **без Python, без прокси-мостов, без внешних библиотек и без папки `mods`**.

---

## Возможности

- **Мгновенный старт в `premain`** — HTTP-сервер поднимается сразу при запуске JVM, ещё до загрузки главного меню. `initialize`, `ping` и `tools/list` отвечают сразу.
- **Один компактный JAR (~26 КБ)** — собственный парсер/сериализатор JSON (RFC 8259) и HTTP/1.1 Streamable HTTP сервер на стандартной библиотеке Java 21.
- **Никаких модификаций папки `mods`** — подключается одним аргументом `-javaagent`.
- **Поддержка MCP `2025-11-25`, `2025-06-18`, `2025-03-26`, `2024-11-05`** — совместим с Antigravity, OpenAI Codex и любым клиентом Streamable HTTP.
- **Базовая защита по умолчанию** — строгая привязка к `127.0.0.1`, проверка `Host` (защита от DNS rebinding), блокировка `Origin`, валидация `Content-Type` / `Accept` / `MCP-Protocol-Version` и опциональная `Authorization: Bearer` авторизация.

---

## Примеры построек

| Подземная база | Уютный домик |
| :---: | :---: |
| ![Подземная база, построенная через minecraft-mcp](docs/underground-base.png) | ![Дом, построенный через minecraft-mcp](docs/house.png) |

---

## Архитектура

```mermaid
flowchart LR
    AI["MCP-клиент<br/>(Antigravity / Codex / любой Streamable HTTP)"]
    HTTP["McpServer (HTTP/1.1)<br/>127.0.0.1:25585/mcp"]
    AGENT["minecraftmcp.Agent<br/>(-javaagent premain)"]
    MC["Minecraft Client<br/>(main thread)"]

    AI -- "POST JSON-RPC 2.0" --> HTTP
    HTTP --> AGENT
    AGENT -- "Executor + reflection" --> MC
    MC -- "Position / Screenshot PNG / sendCommand" --> AGENT
    AGENT --> HTTP
    HTTP -- "JSON / base64 PNG" --> AI
```

---

## Быстрый старт

### 1. Скачайте готовый JAR

Скачайте `minecraft-mcp.jar` из раздела [Releases](https://github.com/unitethekingdom/minecraft-mcp/releases/latest) и сохраните его в удобную папку, например `C:\minecraft-mcp\minecraft-mcp.jar`.

### 2. Добавьте JVM-аргумент в профиль NeoForge 1.21.1

Убедитесь, что используется **Java 21**, и добавьте отдельный параметр JVM (если в пути есть пробелы — заключите весь аргумент в двойные кавычки):

```text
-javaagent:C:\minecraft-mcp\minecraft-mcp.jar
```

Сразу при старте игры в логе появится строка:

```text
[minecraft-mcp] MCP ready: http://127.0.0.1:25585/mcp
```

Откройте мир с разрешёнными командами. В одиночной игре при переключении окон удобно отключить автопаузу через **`F3+P`**.

### 3. Подключите MCP-клиент

#### Antigravity

Добавьте запись в `~/.gemini/config/mcp_config.json` (или скопируйте из [`dist/mcp.json`](dist/mcp.json)):

```json
{
  "mcpServers": {
    "minecraft-mcp": {
      "url": "http://127.0.0.1:25585/mcp"
    }
  }
}
```

#### OpenAI Codex

```powershell
codex mcp add minecraft-mcp --url http://127.0.0.1:25585/mcp
```

#### Другой MCP-клиент (Streamable HTTP)

Укажите endpoint:

```text
http://127.0.0.1:25585/mcp
```

---

## Протокол и инструменты

| Инструмент | Аргументы | Описание |
| --- | --- | --- |
| `position` | `{}` | Координаты игрока `x, y, z`, а также `yaw` и `pitch` |
| `screenshot` | `{}` | PNG-скриншот текущего кадра игры вместе с интерфейсом |
| `command` | `{"command": "/time query daytime"}` | Отправка одной команды со слешем через подключение игрока |

> **Примечания:**
> - До загрузки класса `Minecraft` инструменты `initialize`, `ping` и `tools/list` работают сразу, а игровые вызовы возвращают `isError: true` (`Minecraft is starting` или `Join a world first`).
> - Команда отправляется без начального `/` через `ClientPacketListener.sendCommand` с сохранением прав игрока и правил сервера. Ответ `Sent` подтверждает отправку, поэтому результат лучше проверять по новому скриншоту.
> - При свёрнутом окне игры скриншот может содержать устаревший кадр.

### Проверка в игре

В плоском мире попросите ИИ выполнить `position`, `screenshot` и `/fill ~2 ~ ~2 ~4 ~ ~4 minecraft:stone keep`, затем запросите новый скриншот — перед вами появится площадка 3×3 из камня.

---

## Настройка порта и токена (необязательно)

Параметры задаются через аргумент агента, системные свойства JVM или переменные окружения (в порядке приоритета):

| Способ | Пример |
| --- | --- |
| Аргумент агента | `-javaagent:C:\minecraft-mcp\minecraft-mcp.jar=port=25590,token=SECRET` |
| Системные свойства JVM | `-Dminecraft.mcp.port=25590 -Dminecraft.mcp.token=SECRET` |
| Переменные окружения | `MINECRAFT_MCP_PORT=25590`, `MINECRAFT_MCP_TOKEN=SECRET` |

При указании `token` все запросы должны передавать заголовок `Authorization: Bearer SECRET`. Для запуска нескольких копий игры одновременно назначьте каждой свой `port`.

---

## Безопасность

- Инструмент `command` позволяет выполнять **произвольные команды игрока**, включая разрушительные. Подключайте только доверенных ИИ-агентов и оставляйте подтверждение изменений включённым в клиенте.
- Текст на скриншотах (например, из чата или табличек) следует считать недоверенным вводом.
- Сервер слушает исключительно `127.0.0.1`, проверяет заголовок `Host` (защита от DNS rebinding), отклоняет любые запросы с заголовком `Origin` (защита от браузерных cross-origin запросов), требует `Content-Type: application/json`, проверяет `Accept` и `MCP-Protocol-Version` и ограничивает размер запроса 64 КБ.
- По умолчанию Bearer-токен отключён, чтобы статический `mcp_config.json` работал без прокси — это значит, что любая локальная программа на этой машине может обращаться к `127.0.0.1:25585`. Если ваш клиент поддерживает пользовательские заголовки, включите `token=...`.
- Чтобы отключить агент, удалите `-javaagent` из аргументов JVM и перезапустите игру.

---

## Сборка и тестирование

Требуется **JDK 21** (в `JAVA_HOME`, `PATH` или локальной папке `.jdk/jdk*`) и **Python 3.10+** (только для smoke-тестов, без сторонних пакетов).

```powershell
./build.ps1
python tests/smoke.py
```

Если политика выполнения PowerShell блокирует запуск скрипта:

```powershell
powershell -ExecutionPolicy Bypass -File ./build.ps1
```

Smoke-тест запускает настоящий `dist/minecraft-mcp.jar` с имитацией классов Minecraft и проверяет:
- немедленный старт MCP до загрузки класса `Minecraft`,
- `initialize`, `notifications/initialized` (`202`), ответы клиента (`202`), `ping`, `tools/list` (включая `Transfer-Encoding: chunked`),
- обработку ошибок JSON-RPC (`-32700`, `-32600`, `-32601`, `-32602`) и HTTP-валидации (`400`, `401`, `403`, `404`, `405`, `406`, `413`, `415`),
- опциональный режим `Authorization: Bearer`,
- вызовы `position`, валидацию `command`, выполнение `/fill` на потоке `main` и кодирование цветов PNG в `screenshot`.

---

## Структура проекта

```text
├── .github/workflows/build.yml   # CI-сборка и smoke-тесты на Windows (JDK 21)
├── dist/mcp.json                 # Пример конфига для Streamable HTTP MCP-клиентов
├── docs/                         # Скриншоты для README
├── src/
│   ├── Agent.java                # Точка входа premain и вызовы Minecraft API
│   ├── Json.java                 # Парсер/сериализатор JSON (RFC 8259)
│   └── McpServer.java            # Встроенный HTTP/1.1 Streamable HTTP MCP-сервер
├── tests/                        # Имитация Minecraft API и smoke-тесты
├── build.ps1                     # Сборка dist/minecraft-mcp.jar
└── LICENSE                       # Лицензия MIT
```

## Лицензия

Распространяется под лицензией [MIT](LICENSE).
