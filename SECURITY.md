# Security review — CW-BattlePass 1.0.1

**Author:** ClacyWorld  
**Review type:** source-level review of the plugin code and build dependencies  
**Date:** 2026-12-10

## Scope and result

Reviewed command permission checks, player-provided command arguments, SQL access, the PlaceholderAPI expansion lifecycle, GUI reward claims, quest event handlers, configuration parsing, and bundled SQLite JDBC.

No direct player-controlled SQL injection or player-controlled server-console command execution path was identified in the reviewed source, provided the server configuration and installed plugins are trusted and permissions are assigned correctly. This is not a formal penetration test, bytecode audit, or live multiplayer test.

## Changes made during review

- The plugin descriptor and PlaceholderAPI expansion now identify the author as **ClacyWorld**.
- Administrator commands remain protected by `anarchybp.admin` (OP by default).
- SQL statements use prepared statements for UUID and player-name parameters.
- Block-break, craft and fish quest progress ignores cancelled events and runs at monitor priority.
- Quest expiration is checked before progress is applied.
- Quest IDs are restricted to a conservative character set; quest counts, goals, rewards and reset intervals are bounded.
- The balance field read by PlaceholderAPI is volatile to make cross-thread reads visible.
- The internal PlaceholderAPI expansion is unregistered when this plugin shuts down, while remaining persistent across a PlaceholderAPI reload.
- Reward claims are written to SQLite before the reward is delivered, avoiding repeat claims after a crash.
- SQLite WAL durability is configured with `synchronous=FULL`.
- SQLite JDBC was upgraded to 3.55.0.0, bundling SQLite 3.55.0. This is newer than the 3.54.0 fix line for CVE-2026-119371, CVE-2026-119372 and CVE-2026-119373.

## Remaining operational risks

1. **Console reward commands:** values in `battlepass.levels.*.(free|premium).commands` are dispatched as the server console. Only trusted administrators should be able to edit `config.yml`. Leave these lists empty unless a command reward is deliberately configured and reviewed.
2. **At-most-once reward delivery:** the claim is persisted before delivery to prevent duplication. A process crash in the small interval after the database commit and before inventory/command delivery can consume the claim without delivering the reward. This trade-off favors preventing duplicated items/commands.
3. **PlaceholderAPI 26.4 support:** the project compiles against PlaceholderAPI 2.12.3, but upstream currently lists its compatibility through Paper 26.2. The expansion uses the basic PlaceholderExpansion API; runtime behavior on Paper 26.4 still depends on the PlaceholderAPI build installed on the server and has not been live-tested.
4. **Permissions:** do not give `anarchybp.admin` to untrusted users. The `wipe` command permanently deletes all plugin player data.
5. **Environment:** keep server, Paper, Java, PlaceholderAPI and other plugins updated; restrict filesystem access to the plugin data folder and its `database.db`.

## Build verification

The CI workflow compiles the plugin for the Paper 1.21.4 API with Java 21 and for the Paper 26.4 API with Java 25. Both jobs must pass before treating a release artifact as build-verified. Compilation is not a substitute for testing on a staging server.
