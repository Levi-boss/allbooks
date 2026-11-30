# BookMriya (AllBooks)

[![Build APK](https://github.com/Levi-boss/allbooks/actions/workflows/build.yml/badge.svg)](https://github.com/Levi-boss/allbooks/actions/workflows/build.yml)

**[Українська](#українська)** · **[English](#english)** · **[Русский](#русский)**

OPDS client for Android · OPDS-клієнт для Android · OPDS-клиент для Android

**[Завантажити APK / Download APK / Скачать APK](https://github.com/Levi-boss/allbooks/releases/latest)** · Android 7.0+ (API 24)

| Каталоги / Catalogs | Книга / Book | Читалка / Reader | Мої книги / My books |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/01-catalogs.jpg" width="160" alt="Catalogs" /> | <img src="docs/screenshots/07-book.jpg" width="160" alt="Book" /> | <img src="docs/screenshots/08-reader.jpg" width="160" alt="Reader" /> | <img src="docs/screenshots/04-my-books.jpg" width="160" alt="My books" /> |

---

## Українська

OPDS-клієнт для Android: каталоги електронних книг, завантаження, вбудована читалка та підписки.

Підтримує Flibusta, CoolLib, unglue.it і власні OPDS-каталоги (з логіном/паролем за потреби).

Коротко: пошук у кількох каталогах, завантаження, читання FB2 / FB2.ZIP / EPUB / TXT, підписки на новинки, проксі та DoH.

### Можливості

<details>
<summary>Усі можливості: каталоги, читалка, підписки, мережа та оформлення</summary>

- **Каталоги OPDS** — перегляд стрічок, пошук у каталозі та глобальний пошук одразу по кількох джерелах
- **Власні каталоги** — додавання URL через меню «+ Додати каталог», опційна авторизація
- **Завантаження** — через системний DownloadManager або у вибрану папку (SAF); з проксі/DoH — через OkHttp
- **Мої книги** — список завантажених файлів, сітка обкладинок, відкриття зовнішньою читалкою або вбудованою; «Продовжити читання»
- **Вбудована читалка** — FB2, FB2.ZIP, EPUB, TXT; режими прокрутки і сторінок, розмір шрифту (A−/A+) та пам’ять позиції, закладки, зміст, виноски FB2, нічний режим і E-Ink
- **Вибране** — книги й автори з каталогів
- **Підписки** — фонова перевірка нових книг (раз на день), фільтри за ключовими словами і форматом, автозавантаження новинок, накопичення міток «НОВЕ», сповіщення
- **Резервна копія** — експорт/імпорт налаштувань, каталогів і підписок у JSON
- **Мережа** — HTTP/SOCKS5 проксі, DNS over HTTPS (Cloudflare)
- **Тема** — системна / світла / темна, чорна AMOLED, Material You (динамічні кольори)
- **Мови інтерфейсу** — українська, англійська, російська

</details>

### Скріншоти

<details>
<summary>Показати 10 скріншотів, зокрема список книг і сітку обкладинок</summary>

| Головний екран | Меню | Каталог |
|:---:|:---:|:---:|
| ![Каталоги](docs/screenshots/01-catalogs.jpg) | ![Меню](docs/screenshots/02-menu.jpg) | ![Flibusta](docs/screenshots/03-flibusta.jpg) |

| Книга | Читалка | Мої книги |
|:---:|:---:|:---:|
| ![Книга](docs/screenshots/07-book.jpg) | ![Читалка](docs/screenshots/08-reader.jpg) | ![Мої книги](docs/screenshots/04-my-books.jpg) |

| Налаштування | unglue.it |
|:---:|:---:|
| ![Налаштування](docs/screenshots/05-settings.jpg) | ![unglue.it](docs/screenshots/06-unglue.jpg) |

| Список книг | Сітка обкладинок |
|:---:|:---:|
| ![Список](docs/screenshots/feed-list.jpg) | ![Сітка](docs/screenshots/feed-grid.jpg) |

</details>

### Вимоги

- Android 7.0+ (API 24)
- Дозволи: інтернет; на Android 13+ — сповіщення; до Android 12 включно — доступ до сховища (далі — вибір папки через файловий менеджер)

### Збірка

<details>
<summary>JDK 17, Android SDK, команди збірки та підпис CI</summary>

Потрібні JDK 17 і Android SDK.

```bash
# З Gradle Wrapper:
./gradlew assembleDebug

# Або через встановлений Gradle (як у CI):
gradle assembleDebug

# APK:
# app/build/outputs/apk/debug/app-debug.apk
```

Підписані debug- і release-збірки через GitHub Actions (`Build APK`) з’являються в Artifacts після push у `main` і для pull request.

#### Секрети CI для підпису

| Secret | Опис |
|--------|------|
| `KEYSTORE_BASE64` | Keystore у Base64 |
| `KEYSTORE_PASSWORD` | Пароль сховища та ключа |

Локально: змінні середовища `KEYSTORE_FILE` і `KEYSTORE_PASSWORD`.

</details>

### Структура проєкту

<details>
<summary>Файли застосунку, OPDS-парсер і мережевий шар</summary>

```
app/
  src/main/java/app/allbooks/
    MainActivity.kt      # головний UI (каталоги, стрічки, пошук)
    CatalogViewModel.kt  # стан каталогів і навігація
    BookDetail.kt        # сторінка книги
    FeedCards.kt         # картки стрічки і книг
    HomeList.kt          # головний список каталогів
    Dialogs.kt           # діалоги (каталог, авторизація)
    Downloads.kt         # завантаження DM + SAF + OkHttp (проксі)
    DownloadsScreen.kt   # екран завантажень
    RoomDb.kt            # база завантажень (Room)
    Reader.kt            # вбудована читалка FB2/EPUB/TXT
    MyBooks.kt           # список локальних книг
    MyBooksScreen.kt     # екран «Мої книги»
    SubscriptionsScreen.kt, SubscriptionsStore.kt  # підписки
    SubCheck.kt, SubCheckJobService.kt  # фонова перевірка підписок
    Favourites.kt, FavouritesScreen.kt  # вибране
    SettingsScreen.kt    # екран налаштувань
    SettingsStore.kt     # налаштування
    Strings.kt, LanguageStore.kt  # тексти і мова інтерфейсу
    Backup.kt            # експорт/імпорт JSON
    AppLog.kt            # журнал застосунку
    SecretBox.kt         # шифрування паролів (Android Keystore)
    Theme.kt             # Material 3 + Material You
    Components.kt        # спільні елементи UI
    CatalogModel.kt      # моделі каталогів
    opds/                # моделі та парсер OPDS/Atom
    net/                 # OkHttp, проксі, DoH
.github/workflows/build.yml
docs/screenshots/        # скріншоти для README
```

</details>

### Бібліотеки

<details>
<summary>Compose, Material 3, OkHttp, Coil, Room, Coroutines і kxml2</summary>

- Jetpack Compose + Material 3
- OkHttp (+ DNS over HTTPS)
- Coil (обкладинки)
- Room (завантаження) + KSP
- Kotlin Coroutines
- kxml2 (юніт-тести)

Сторонніх «важких» читалок немає: FB2/EPUB розбираються власним кодом (XmlPullParser).

</details>

### Каталоги за замовчуванням

<details>
<summary>Flibusta, CoolLib, unglue.it і додавання власних каталогів</summary>

| Назва | Примітка |
|-------|----------|
| [Flibusta](http://flibusta.is/opds) | OPDS, HTTP |
| [CoolLib](https://coollib.com/opds) | OPDS |
| [unglue.it](https://unglue.it/api/opds/) | Вільні ліцензії |

Інші джерела — через меню «+ Додати каталог».

</details>

### Ліцензія

Код поширюється за ліцензією [MIT](LICENSE).  
Каталоги третіх сторін мають власні умови використання — застосунок лише клієнт OPDS.

### Зворотний зв’язок

[Issues](https://github.com/Levi-boss/allbooks/issues). У налаштуваннях застосунку є «Поділитися логами» (без паролів).

---

## English

<details>
<summary>Read the full English documentation: features, screenshots, requirements and build</summary>

OPDS client for Android: ebook catalogs, downloads, a built-in reader, and subscriptions.

Supports Flibusta, CoolLib, unglue.it, and custom OPDS catalogs (optional login/password).

### Features

- **OPDS catalogs** — browse feeds, in-catalog search, and global search across several sources
- **Custom catalogs** — add a URL from the “+ Add catalog” menu, optional authentication
- **Downloads** — system DownloadManager or a user-picked folder (SAF); with proxy/DoH — via OkHttp
- **My books** — local library, cover grid, open with an external reader or the built-in one; “Continue reading”
- **Built-in reader** — FB2, FB2.ZIP, EPUB, TXT; scroll and paged modes, font size (A−/A+) and last position, bookmarks, table of contents, FB2 footnotes, night mode and E-Ink
- **Favourites** — books and authors from catalogs
- **Subscriptions** — daily background check for new books, keyword and format filters, auto-download of new books, accumulating “NEW” badges, notifications
- **Backup** — export/import of settings, catalogs and subscriptions as JSON
- **Network** — HTTP/SOCKS5 proxy, DNS over HTTPS (Cloudflare)
- **Theme** — system / light / dark, black AMOLED, Material You (dynamic colors)
- **UI languages** — Ukrainian, English, Russian

### Screenshots

| Home | Menu | Catalog |
|:---:|:---:|:---:|
| ![Catalogs](docs/screenshots/01-catalogs.jpg) | ![Menu](docs/screenshots/02-menu.jpg) | ![Flibusta](docs/screenshots/03-flibusta.jpg) |

| Book | Reader | My books |
|:---:|:---:|:---:|
| ![Book](docs/screenshots/07-book.jpg) | ![Reader](docs/screenshots/08-reader.jpg) | ![My books](docs/screenshots/04-my-books.jpg) |

| Settings | unglue.it |
|:---:|:---:|
| ![Settings](docs/screenshots/05-settings.jpg) | ![unglue.it](docs/screenshots/06-unglue.jpg) |

| Book list | Cover grid |
|:---:|:---:|
| ![List](docs/screenshots/feed-list.jpg) | ![Grid](docs/screenshots/feed-grid.jpg) |

### Requirements

- Android 7.0+ (API 24)
- Permissions: internet; notifications on Android 13+; storage only through Android 12 (then folder access via the system file picker)

### Build

JDK 17 and Android SDK required.

```bash
# With Gradle Wrapper:
./gradlew assembleDebug

# Or system Gradle (as in CI):
gradle assembleDebug

# APK:
# app/build/outputs/apk/debug/app-debug.apk
```

Signed debug and release builds from GitHub Actions (`Build APK`) appear under Artifacts after a push to `main` and for pull requests.

#### CI signing secrets

| Secret | Description |
|--------|-------------|
| `KEYSTORE_BASE64` | Keystore as Base64 |
| `KEYSTORE_PASSWORD` | Store and key password |

Locally: environment variables `KEYSTORE_FILE` and `KEYSTORE_PASSWORD`.

### Project layout

```
app/
  src/main/java/app/allbooks/
    MainActivity.kt      # main UI (catalogs, feeds, search)
    CatalogViewModel.kt  # catalog state and navigation
    BookDetail.kt        # book page
    FeedCards.kt         # feed and book cards
    HomeList.kt          # home catalog list
    Dialogs.kt           # dialogs (catalog, auth)
    Downloads.kt         # DM + SAF + OkHttp (proxy) downloads
    DownloadsScreen.kt   # downloads screen
    RoomDb.kt            # downloads database (Room)
    Reader.kt            # built-in FB2/EPUB/TXT reader
    MyBooks.kt           # local books list
    MyBooksScreen.kt     # “My books” screen
    SubscriptionsScreen.kt, SubscriptionsStore.kt  # subscriptions
    SubCheck.kt, SubCheckJobService.kt  # background subscription check
    Favourites.kt, FavouritesScreen.kt  # favourites
    SettingsScreen.kt    # settings screen
    SettingsStore.kt     # settings
    Strings.kt, LanguageStore.kt  # strings and UI language
    Backup.kt            # JSON export/import
    AppLog.kt            # app log
    SecretBox.kt         # password encryption (Android Keystore)
    Theme.kt             # Material 3 + Material You
    Components.kt        # shared UI elements
    CatalogModel.kt      # catalog models
    opds/                # OPDS/Atom models and parser
    net/                 # OkHttp, proxy, DoH
.github/workflows/build.yml
docs/screenshots/        # README screenshots
```

### Libraries

- Jetpack Compose + Material 3
- OkHttp (+ DNS over HTTPS)
- Coil (covers)
- Room (downloads) + KSP
- Kotlin Coroutines
- kxml2 (unit tests only)

No heavy third-party readers: FB2/EPUB are parsed with XmlPullParser.

### Default catalogs

| Name | Note |
|------|------|
| [Flibusta](http://flibusta.is/opds) | OPDS, HTTP |
| [CoolLib](https://coollib.com/opds) | OPDS |
| [unglue.it](https://unglue.it/api/opds/) | Free-licensed books |

Add more OPDS roots from the “+ Add catalog” menu.

### License

This project is licensed under the [MIT License](LICENSE).  
Third-party catalogs have their own terms; this app is only an OPDS client.

### Feedback

[Issues](https://github.com/Levi-boss/allbooks/issues). Settings include “Share logs” (no passwords).

</details>

---

## Русский

<details>
<summary>Полная документация: возможности, скриншоты, требования и сборка</summary>

OPDS-клиент для Android: каталоги электронных книг, загрузки, встроенная читалка и подписки.

Поддерживает Flibusta, CoolLib, unglue.it и свои OPDS-каталоги (логин/пароль при необходимости).

### Возможности

- **Каталоги OPDS** — ленты, поиск в каталоге и глобальный поиск сразу по нескольким источникам
- **Свои каталоги** — добавление URL через меню «+ Добавить каталог», опциональная авторизация
- **Загрузки** — системный DownloadManager или выбранная папка (SAF); с прокси/DoH — через OkHttp
- **Мои книги** — список загруженных файлов, сетка обложек, открытие внешней или встроенной читалкой; «Продолжить чтение»
- **Встроенная читалка** — FB2, FB2.ZIP, EPUB, TXT; режимы прокрутки и страниц, размер шрифта (A−/A+) и запоминание позиции, закладки, содержание, сноски FB2, ночной режим и E-Ink
- **Избранное** — книги и авторы из каталогов
- **Подписки** — фоновая проверка новых книг (раз в день), фильтры по ключевым словам и формату, автозагрузка новинок, накопление меток «НОВОЕ», уведомления
- **Резервная копия** — экспорт/импорт настроек, каталогов и подписок в JSON
- **Сеть** — HTTP/SOCKS5 прокси, DNS over HTTPS (Cloudflare)
- **Тема** — системная / светлая / тёмная, чёрная AMOLED, Material You (динамические цвета)
- **Языки интерфейса** — украинский, английский, русский

### Скриншоты

| Главный экран | Меню | Каталог |
|:---:|:---:|:---:|
| ![Каталоги](docs/screenshots/01-catalogs.jpg) | ![Меню](docs/screenshots/02-menu.jpg) | ![Flibusta](docs/screenshots/03-flibusta.jpg) |

| Книга | Читалка | Мои книги |
|:---:|:---:|:---:|
| ![Книга](docs/screenshots/07-book.jpg) | ![Читалка](docs/screenshots/08-reader.jpg) | ![Мои книги](docs/screenshots/04-my-books.jpg) |

| Настройки | unglue.it |
|:---:|:---:|
| ![Настройки](docs/screenshots/05-settings.jpg) | ![unglue.it](docs/screenshots/06-unglue.jpg) |

| Список книг | Сетка обложек |
|:---:|:---:|
| ![Список](docs/screenshots/feed-list.jpg) | ![Сетка](docs/screenshots/feed-grid.jpg) |

### Требования

- Android 7.0+ (API 24)
- Разрешения: интернет; на Android 13+ — уведомления; до Android 12 включительно — доступ к хранилищу (далее — выбор папки через файловый менеджер)

### Сборка

Нужны JDK 17 и Android SDK.

```bash
# С Gradle Wrapper:
./gradlew assembleDebug

# Или системный Gradle (как в CI):
gradle assembleDebug

# APK:
# app/build/outputs/apk/debug/app-debug.apk
```

Подписанные debug- и release-сборки через GitHub Actions (`Build APK`) появляются в Artifacts после push в `main` и для pull request.

#### Секреты CI для подписи

| Secret | Описание |
|--------|----------|
| `KEYSTORE_BASE64` | Keystore в Base64 |
| `KEYSTORE_PASSWORD` | Пароль хранилища и ключа |

Локально: переменные окружения `KEYSTORE_FILE` и `KEYSTORE_PASSWORD`.

### Структура проекта

```
app/
  src/main/java/app/allbooks/
    MainActivity.kt      # основной UI (каталоги, ленты, поиск)
    CatalogViewModel.kt  # состояние каталогов и навигация
    BookDetail.kt        # страница книги
    FeedCards.kt         # карточки ленты и книг
    HomeList.kt          # главный список каталогов
    Dialogs.kt           # диалоги (каталог, авторизация)
    Downloads.kt         # загрузки DM + SAF + OkHttp (прокси)
    DownloadsScreen.kt   # экран загрузок
    RoomDb.kt            # база загрузок (Room)
    Reader.kt            # встроенная читалка FB2/EPUB/TXT
    MyBooks.kt           # список локальных книг
    MyBooksScreen.kt     # экран «Мои книги»
    SubscriptionsScreen.kt, SubscriptionsStore.kt  # подписки
    SubCheck.kt, SubCheckJobService.kt  # фоновая проверка подписок
    Favourites.kt, FavouritesScreen.kt  # избранное
    SettingsScreen.kt    # экран настроек
    SettingsStore.kt     # настройки
    Strings.kt, LanguageStore.kt  # тексты и язык интерфейса
    Backup.kt            # экспорт/импорт JSON
    AppLog.kt            # журнал приложения
    SecretBox.kt         # шифрование паролей (Android Keystore)
    Theme.kt             # Material 3 + Material You
    Components.kt        # общие элементы UI
    CatalogModel.kt      # модели каталогов
    opds/                # модели и парсер OPDS/Atom
    net/                 # OkHttp, прокси, DoH
.github/workflows/build.yml
docs/screenshots/        # скриншоты для README
```

### Библиотеки

- Jetpack Compose + Material 3
- OkHttp (+ DNS over HTTPS)
- Coil (обложки)
- Room (загрузки) + KSP
- Kotlin Coroutines
- kxml2 (только юнит-тесты)

Тяжёлых сторонних читалок нет: FB2/EPUB разбираются своим кодом (XmlPullParser).

### Каталоги по умолчанию

| Название | Примечание |
|----------|------------|
| [Flibusta](http://flibusta.is/opds) | OPDS, HTTP |
| [CoolLib](https://coollib.com/opds) | OPDS |
| [unglue.it](https://unglue.it/api/opds/) | Свободные лицензии |

Другие источники — через меню «+ Добавить каталог».

### Лицензия

Код распространяется по лицензии [MIT](LICENSE).  
Каталоги третьих сторон имеют свои условия — приложение только OPDS-клиент.

### Обратная связь

[Issues](https://github.com/Levi-boss/allbooks/issues). В настройках приложения есть «Поделиться логами» (без паролей).

</details>
