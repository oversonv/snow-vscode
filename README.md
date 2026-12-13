<p align="center">
  <img src="docs/logo/vscodroid.png" alt="Snow VS Code logo" width="180">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Version-1.13.0-7c3aed?style=for-the-badge" alt="Version 1.13.0">
  <img src="https://img.shields.io/badge/Android-26%2B-3ddc84?style=for-the-badge&logo=android&logoColor=white" alt="Android 26+">
  <img src="https://img.shields.io/badge/Snowman-1.0.3-58c4dc?style=for-the-badge" alt="Snowman 1.0.3">
  <img src="https://img.shields.io/badge/License-MIT-blue?style=for-the-badge" alt="MIT License">
</p>

<h1 align="center">❄️ Snow VS Code</h1>

<p align="center">
  VS Code on Android with a real Termux-style bionic userland and the Snowman package manager built in.
</p>

<p align="center">
  <a href="#english">🇺🇸 English</a> · <a href="#русский">🇷🇺 Русский</a> ·
  <a href="https://github.com/oversonv/snow-vscode/releases">Releases</a> ·
  <a href="https://github.com/oversonv/snowman">Snowman</a>
</p>

---

<a id="english"></a>

## 🇺🇸 English

Snow VS Code is a full VS Code-compatible IDE on Android, based on VSCodroid by Yudhi Armyndharis (MIT). The editor, terminal, and extensions run locally: the VS Code server, Node.js, Python, Git, OpenSSH, tmux, and native addons all live in the app's own Termux-style prefix (`/data/data/com.vscodroid.bionic/files/usr`), built from termux-packages for that prefix.

### Why Bionic?

- **Real Termux model:** prefix under `files/usr`, home under `files/home`, login shell, Termux exec policy (`termux-exec`, targetSdk 28).
- **Snowman package manager:** [Snowman](https://github.com/oversonv/snowman) is integrated — install packages into profiles from the `termux-main` channel and list them back with `snowman env list`.
- **Files app storage:** the app registers its own DocumentsProvider root ("Snow VS Code") in the system file picker, like Termux does.
- **Side by side:** package id `com.vscodroid.bionic` installs next to the original VSCodroid with no conflicts.

Not affiliated with Microsoft. VS Code is a trademark of Microsoft Corporation; the editor is built from Code - OSS under the MIT license.

### Quick start

1. Download `app-debug.apk` from [Releases](https://github.com/oversonv/snow-vscode/releases) and install it (the app targets the Termux exec model, so Play Protect may warn about the old target SDK — choose "Install anyway").
2. Launch the app. First run extracts the bootstrap and the VS Code server — give it a few minutes.
3. Open a terminal and manage packages with Snowman:

```sh
snowman env search neofetch
snowman env install termux#neofetch#latest
snowman env list
snowman-update            # update the Snowman binary itself from GitHub Releases
```

### Building

This repository is the migration tree. For the ordered, no-context-required build procedure (keystore workflow, package/bootstrap build, debug APK), see [`MIGRATION/BUILD_FOR_AGENT.md`](MIGRATION/BUILD_FOR_AGENT.md) and [`termux-build/README.md`](termux-build/README.md).

### Compatibility and security

The exec policy is identical to Termux (targetSdk 28, `termux-exec` preload), which is why this build is distributed as a direct APK instead of Google Play. Packages installed through Snowman are verified (signed APT metadata via `gpgv`, SHA-256 hashes) into Snowman's Store profiles; maintainer scripts are recorded and reported, not executed.

### Links

- [Architecture and migration notes](MIGRATION/ARCH_TARGET.md)
- [Snowman (integrated package manager)](https://github.com/oversonv/snowman)
- [Upstream VSCodroid](https://github.com/rmyndharis/VSCodroid)
- [MIT License](LICENSE) · [Third-party notices](NOTICE.md)

---

<a id="русский"></a>

## 🇷🇺 Русский

Snow VS Code — это полноценная VS Code-среда на Android на базе VSCodroid от Yudhi Armyndharis (MIT). Редактор, терминал и расширения работают локально: сервер VS Code, Node.js, Python, Git, OpenSSH, tmux и нативные аддоны живут в собственном Termux-префиксе приложения (`/data/data/com.vscodroid.bionic/files/usr`), собранном из termux-packages под этот префикс.

### Чем отличается Bionic?

- **Настоящая модель Termux:** префикс в `files/usr`, домашняя папка в `files/home`, login-шелл, политика исполнения Termux (`termux-exec`, targetSdk 28).
- **Пакетный менеджер Snowman:** встроен [Snowman](https://github.com/oversonv/snowman) — установка пакетов в профили из канала `termux-main`, список через `snowman env list`.
- **Хранилище в Files:** приложение регистрирует собственный корень DocumentsProvider («Snow VS Code») в системном выборе файлов — как Termux.
- **Параллельно с оригиналом:** id пакета `com.vscodroid.bionic` ставится рядом с исходным VSCodroid без конфликтов.

Проект не аффилирован с Microsoft. VS Code — товарный знак Microsoft Corporation; редактор собран из Code - OSS под лицензией MIT.

### Быстрый старт

1. Скачайте `app-debug.apk` из [релизов](https://github.com/oversonv/snow-vscode/releases) и установите (приложение идёт по Termux-модели исполнения, поэтому Play Protect может ругнуться на старый target SDK — нажмите «Установить всё равно»).
2. Запустите приложение. Первый запуск распаковывает bootstrap и сервер VS Code — дайте ему несколько минут.
3. Откройте терминал и управляйте пакетами через Snowman:

```sh
snowman env search neofetch
snowman env install termux#neofetch#latest
snowman env list
snowman-update            # обновить сам бинарник Snowman с GitHub Releases
```

### Сборка

Этот репозиторий — дерево миграции. Пошаговая процедура сборки без контекста (воркфлоу ключа, сборка пакетов/bootstrap, debug APK) — в [`MIGRATION/BUILD_FOR_AGENT.md`](MIGRATION/BUILD_FOR_AGENT.md) и [`termux-build/README.md`](termux-build/README.md).

### Совместимость и безопасность

Политика исполнения идентична Termux (targetSdk 28, preload `termux-exec`), поэтому сборка распространяется прямым APK, а не через Google Play. Пакеты, установленные через Snowman, проверяются (подписанные APT-метаданные через `gpgv`, хеши SHA-256) и попадают в профили Store; maintainer-скрипты фиксируются и показываются в предупреждении, но не запускаются.

### Ссылки

- [Заметки об архитектуре и миграции](MIGRATION/ARCH_TARGET.md)
- [Snowman (встроенный пакетный менеджер)](https://github.com/oversonv/snowman)
- [Исходный VSCodroid](https://github.com/rmyndharis/VSCodroid)
- [Лицензия MIT](LICENSE) · [Сведения о сторонних компонентах](NOTICE.md)
