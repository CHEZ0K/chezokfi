<div align="center">
  <img src="art/chezokfi_logo.png" alt="chezokfi" width="160" />
  <h1>chezokfi</h1>
</div>

**chezokfi** — открытый нативный Android-клиент (Kotlin + Jetpack Compose + Material 3), форк проекта [Quackify](https://github.com/23fpsz/Quackify) (продолжение SpotiDuck) со встроенным визуальным **UI Editor** и отправкой правок напрямую в GitHub для автоматической пересборки APK.

> [!IMPORTANT]
> Проект распространяется по лицензии **GNU GPL v3.0 (Copyleft)** — подробнее в [LICENSE](LICENSE).
> Кто угодно может скачивать, изучать, изменять и распространять код при условии сохранения указания авторства и публикации любых производных версий под той же открытой лицензией GPL-3.0.

## Возможности

- **Нативный UI на Jetpack Compose** (без WebView): Главная с фильтрами, Поиск, Медиатека, Плейлисты, Альбомы, Исполнители, Подкасты, Тексты песен, История, Spotify Connect и виджеты.
- **Встроенный визуальный UI Editor (`com.quackify.app.uieditor`):**
  - Перетаскиваемая полупрозрачная кнопка-таблетка поверх любого экрана приложения.
  - 3 режима: **Обычный** / **Удалить** / **Править**.
  - Прямой обход дерева Jetpack Compose / Android View (`AccessibilityNodeProvider` — без root и без AccessibilityService).
  - Навигация по дереву элементов **`↑ Выше` / `↓ Вглубь`**.
  - Мгновенное **превью удаления**: скрытые элементы перекрываются маской с автоподбором цвета окружающего фона (`PixelCopy`, API 26+) или ручной заливкой (`#000000` / `#121212` / `#1E1E1E` / `#282828`).
  - Очередь правок с отменой (`Undo`), тумблер превью-масок и сохранение состояния.
  - **Экспорт `.md`** (буфер обмена + `Downloads/` + системный Share) и **прямая отправка на GitHub** (`ui_edits/ui_spec_*.md`) с опциональным автозапуском сборки APK через GitHub Actions.
- **Обновления** направлены на релизы [`CHEZ0K/chezokfi`](https://github.com/CHEZ0K/chezokfi/releases/latest).
- **Улучшение приватности:** конфиденциальные хранилища (`quackify_secure.xml`, `quackify.presence.xml`, `quackify_ui_editor_secure.xml`, `lastfm_secure.xml`) исключены из облачного бэкапа и переноса данных Android.

## Скачать APK

Готовые сборки публикуются на странице релизов:
**[github.com/CHEZ0K/chezokfi/releases/latest](https://github.com/CHEZ0K/chezokfi/releases/latest)**

## Сборка из исходников

```bash
git clone https://github.com/CHEZ0K/chezokfi.git
cd chezokfi

# Release APK (variant standard, com.quackify.app)
./gradlew assembleStandardRelease

# Debug APK
./gradlew assembleStandardDebug
```

В GitHub Actions (`.github/workflows/build.yml`) каждый push в `main` автоматически собирает `standardRelease` и публикует готовый APK в Releases.

## Как пользоваться циклом правок через UI Editor

1. Нажмите плавающую кнопку справа/слева на экране.
2. Выберите **«Удалить»** (чтобы скрыть элемент с превью-маской) или **«Править»** (чтобы описать желаемый редизайн).
3. При необходимости уточните выбор кнопками **«↑ Выше»** / **«↓ Вглубь»**.
4. Откройте **«Отправить на GitHub (Сборка)»** (укажите репозиторий, ветку и токен с правами `contents: write`, `actions: write`) или экспортируйте `.md` локально.
5. После применения правок в `.kt`-файлах GitHub Actions автоматически соберёт новый APK.

## Лицензия и авторство (Copyleft / GPL-3.0)

- Лицензия репозитория: **GNU General Public License v3.0 (GPL-3.0)** — см. [LICENSE](LICENSE).
- Вы можете свободно использовать, менять и распространять код **chezokfi**, но:
  1. Должны сохранять уведомления об авторских правах и текст лицензии GPL-3.0.
  2. Любая распространяемая производная программа обязана быть открытой и распространяться под **GPL-3.0** (принцип **copyleft**).
- Основано на открытом проекте **[Quackify](https://github.com/23fpsz/Quackify)** (авторы: 23fpsz, xzyyysh, AldySan) и идеях **SpotiDuck**. Оригинальные заголовки файлов и уведомления об авторских правах сохранены в неизменном виде.

## Отказ от ответственности

См. [DISCLAIMER.md](DISCLAIMER.md). Проект не аффилирован со Spotify AB и не распространяет защищённый авторским правом контент.
