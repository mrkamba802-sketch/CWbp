# CW-BattlePass

**Author:** ClacyWorld

**Version:** 1.0.0

Боевой пропуск для Paper: две ветки наград, задания трёх категорий, SQLite-экономика «Боевой опыт» и PlaceholderAPI.

## Настройка наград и меню (1.0.0)

Настройки разделены на два файла:

- `plugins/CW-BattlePass/config.yml` — уровни, требования опыта, бесплатные и премиум-награды, задания.
- `plugins/CW-BattlePass/menu.yml` — внешний вид главного меню и меню заданий: заголовки, размер, рамки, слоты, материалы, названия, описания и подсветка предметов.

Пример настройки награды уровня:

```yaml
- level: 1
  xp: 0
  free:
    material: DIAMOND
    amount: 3
    name: "&bТри алмаза"
    lore:
      - "&7Награда первого уровня"
      - "&eУдачи на сервере!"
    glow: true
    commands: []
  premium:
    material: NETHERITE_INGOT
    amount: 1
    name: "&6Незеритовый слиток"
    commands: []
```

Вместо предмета можно выдать награду командой от консоли сервера:

```yaml
commands:
  - "lp user {player} parent add vip"
```

Поддерживаются плейсхолдеры `{player}` и `{level}`. Когда список `commands` не пустой, выполняются команды, а предмет из `material` не выдаётся. Внимание: команды выполняются с правами консоли, поэтому редактировать их должны только доверенные администраторы.

В `menu.yml` можно менять `title`, `size`, `border`, расположение всех кнопок и наград через `slots`, а также `material`, `name`, `lore`, `glow` для каждого элемента. Слоты считаются с нуля. Массивы `free`, `levels`, `premium` в главном меню должны иметь одинаковое количество позиций; позиции заданий задаются отдельно. Размер меню должен быть кратен 9 и не превышать 54.

После изменений выполните `/bp reload` — обе конфигурации перечитаются без перезапуска сервера. Уже сохранённый прогресс игроков и полученные награды не сбрасываются.

## Настройка сообщений

Все тексты вынесены в `plugins/CW-BattlePass/messages.yml`. Там можно менять:
- красивое сообщение при открытии `/bp` с подсказкой `/bp quests`;
- сообщение при открытии заданий;
- текст получения награды, включая уровень, ветку, название и количество;
- ошибки получения наград, ответы на команды, баланс, перезагрузку и сброс сезона;
- общий префикс сообщений.

Используй цвета Minecraft через `&`. Доступные плейсхолдеры: `{prefix}`, `{player}`, `{level}`, `{reward}`, `{amount}`, `{track}`, `{balance}`, `{operation}`, `{xp}`. Сообщения могут состоять из нескольких строк. После редактирования выполни `/bp reload`.

Пример изменения подсказки при открытии меню:

```yaml
messages:
  menu:
    opened:
      - "&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━"
      - "&b✦ &fБоевой пропуск"
      - "&7Чтобы открыть задания, используй &b/bp quests"
      - "&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━"
```

## Сборка

Требуется JDK 21 и Maven 3.9+:

```bash
mvn -B clean package
```

JAR появится в `target/CW-BattlePass-1.0.0.jar`. GitHub Actions также собирает его при каждом push в `main` и публикует как артефакт workflow **Build CW-BattlePass**.

## Установка

1. Скопируйте JAR в `plugins/`.
2. Перезапустите Paper.
3. Настройте `plugins/CW-BattlePass/config.yml`.
4. Для плейсхолдера установите PlaceholderAPI и перезапустите сервер.

Плейсхолдер: `%battle_pass%`.

## Команды

- `/bp`, `/battlepass` — меню пропуска.
- `/bp quests` — все активные задания на одной странице.
- `/bp balance [игрок]` — баланс.
- `/bp give <игрок> <количество>`, `take`, `set` — управление валютой.
- `/bp reset <игрок>` — сброс данных игрока.
- `/bp wipe` — сброс сезона для всех игроков.
- `/bp reload` — перечитать конфигурацию.

## Права

- `cwbp.admin` — администрирование (по умолчанию OP).
- `cwbp.premium` — премиум-награды и премиум-задания.

`/bp set` устанавливает и баланс, и накопленный сезонный опыт. `/bp take` списывает только тратимый баланс: уже открытые уровни не закрываются при покупке товара.

## Совместимость Java / Paper

Исходники компилируются в байткод Java 21 и используют API Paper 1.21.4. Серверы Paper 1.21.x работают на Java 21. Для Paper 26.x требуется Java 25 на самом сервере; Java 21 не может запускать сервер 26.x. Совместимость плагина с будущими изменениями API Paper 26.x зависит от обратной совместимости конкретного выпуска.

Данные сохраняются в `plugins/CW-BattlePass/database.db` (SQLite).


## Dependency versions

- PlaceholderAPI compile API: 2.12.3. Upstream currently lists support through Paper 26.2; runtime compatibility with Paper 26.4 is not formally certified by that project.
- SQLite JDBC: 3.55.0.0, bundling SQLite 3.55.0. This includes fixes for SQLite CVEs fixed in 3.54.0.

## Security notes

- Admin commands require `cwbp.admin` (OP by default).
- Menu reward claims are stored in SQLite before delivery to prevent reward duplication after a server crash. This is an at-most-once policy: a crash after the database write but before item delivery can consume the claim without delivering the item.
- Cancelled block-break, crafting and fishing events do not advance quests. Quest reset times are checked before progress is applied.
- SQL queries use prepared statements. Never grant `cwbp.admin` to untrusted users.
- The optional `commands` reward field executes commands as the server console. Only trusted administrators should be allowed to edit `config.yml`; use only commands you trust.
- The plugin has received a source-level review, not a penetration test or a live multiplayer exploit test.


## Крафт, интерфейс и разрешения (1.0.0)

На Paper с `ItemCraftedEvent` учитываются фактически скрафченные предметы. На старых версиях Paper используется сравнение матрицы верстака до и после действия. Поэтому задания не зависят от того, попал ли результат крафта в инвентарь; выбрасывание результата после крафта не отменяет прогресс. Пакетный shift-click учитывается по числу обработанных операций крафта.

Команда `/bp` открывает меню наград, а `/bp quests` — задания. В меню заданий обычные и премиум-квесты располагаются парами с одной стеклянной ячейкой между ними, средние — три подряд. Все свободные ячейки, включая нижний ряд, заполняются чередующимися голубыми и салатовыми стёклами.

Для доступа к администрированию используется `cwbp.admin`, для премиум-наград и премиум-заданий — `cwbp.premium`.
