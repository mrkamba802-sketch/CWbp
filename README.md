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
- `cwbp.premium` — доступ к премиум-наградам и премиум-заданиям.
- `cwbp.premium` — доступ к премиум-заданиям.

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


## Crafting progress fix (1.0.2)

Crafting quests count the actual increase in the player's inventory and cursor after a crafting action, rather than only the result amount of one recipe. Shift-click batches (for example, 128 torches crafted in one action) are coalesced and measured once per player per tick to avoid double counting when the server emits more than one craft event for a batch.


## Крафт и упрощённое меню (1.0.0)

Прогресс заданий на крафт считается по факту успешных событий крафта, а не по количеству предметов, оставшихся в инвентаре. Поэтому крафт засчитывается, даже если результат не поместился в заполненный инвентарь и был выброшен в мир; последующее выбрасывание результата не отменяет прогресс. Пакетные события shift-click суммируются по материалу за тик.

Главное меню `/bp` упрощено: добавлена чередующаяся рамка из голубого и салатового стекла и скрыты отдельные элементы заголовка и баланса; в разделе заданий убраны три нижних индикатора таймера. Сохранены три ряда бесплатных наград, уровней и премиум-наград, а также кнопки страниц и перехода к заданиям. Настройки расположения остаются доступны в `menu.yml`.
