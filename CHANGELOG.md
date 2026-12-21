# Changelog

## [0.13.0] - 2026-12-22

### Added
- **PluginPulse speaks six languages.** Set `language` in `config.yml` to `en`, `pt_BR`, `es`, `de`, `ru` or `pl`, or to `auto` to match each player's own Minecraft language. It is also the first question of `/pluginpulse setup`, and the rest of the tour switches straight away. The console stays in English, so errors are easy to search for and share.
- **Change any in-game line yourself in `messages.yml`.** Every line starts switched off with `# `; remove it from the lines you want to change and run `/pluginpulse reload` (or `/pulseproxy reload`). Your own lines always win over the built-in translation.
- **`default-mode` on Velocity too**, the mode for every plugin on the proxy that doesn't set its own.
- **Supports Minecraft 26.4.1 and Velocity 4.4.**

### Changed
- **The setup tour asks five questions**, with the language first.
- **For Hangar, the project name is enough** (`hangar: Project-Name`). `Owner/Project-Name` still works, and the link in the notice points at the right owner's page.
- **Hangar checks only offer full releases made for your kind of server.**
- **GitHub checks look further back** (the newest 30 releases), and when a release has jars for several platforms, one without Velocity, BungeeCord, Fabric, Forge or Sponge in its name is picked first, unless the plugin chooses its own file.
- **The browser tool takes whole page links.** Paste the Modrinth, GitHub or Hangar address of the project and it keeps just the part it needs.

### Fixed
- **`mode: off` without quotes turns a plugin off.** The settings reader took a bare `off` as "false", so the plugin kept being checked with an "unknown mode" warning.
- **A download that isn't a real plugin jar is refused**, such as an error page a site sent instead of the file, and a download over 256 MB is stopped.
- **A site that asks PluginPulse to wait a very long time no longer stops checks for good.** The wait is capped at once a day, like other failures.
- **`check-only` notices no longer show a download button.**
- **Two backups made in the same second no longer overwrite each other**, and putting back an older version with `/pluginpulse restore` can't leave a half-copied jar.
- **A failed update without a restart rolls back cleanly**, even when the new jar only half loaded. A jar made for both Paper and Spigot can be updated without a restart on Spigot again.
- **Reloading the companion on a Velocity proxy no longer puts downloaded updates in place while the proxy is running.** They still go in when it shuts down.
- **A plugin listed with different capitals from `/plugins` is still found**, and the console says which plugin it matched.
- **A name in `source-order` that isn't set up is reported in the console** instead of being skipped without a word.
- **Colours and formatting show in the setup window on Paper**, admins with only `pluginpulse.setup` get tab completion for `/pluginpulse setup`, and the proxy only suggests commands to people allowed to run them.
- **Release notes shown in the console can't change its colours or move the cursor.**
- **The command-line injector no longer empties the input jar when told to write over it**, and both injectors handle signed jars and plugins already set up once before.
- **The browser tool reads a plugin's main class correctly** when `plugin.yml` has quotes or a comment on that line, and warns when the Jenkins file filter is filled in without a Jenkins address.

### For developers
- **Notices take three new placeholders**, `<download_cmd>`, `<ignore_cmd>` and `<apply_cmd>`, for the commands behind the buttons.

## [0.12.0] - 2026-12-13

### Added
- **A setup tour.** Join as an admin and run `/pluginpulse setup`: four questions about what happens when an update comes out, how often to look and whether brand-new releases should wait a while. Every answer works straight away. It opens in a window on Paper 1.21.7 and newer and in chat elsewhere. Admins get a short reminder when they join, at most three times, until they open it once (`setup-reminder: false` turns it off). New permission `pluginpulse.setup`, which operators and `pluginpulse.admin` have.
- **A step-by-step tutorial with pictures** for server owners, from install to undoing a bad update, plus a page for Velocity proxies.
- **`default-mode` in `config.yml`**, the mode for every plugin that doesn't set its own. Existing entries keep their own `mode:` lines.
- **Supports Minecraft 26.4.** The same companion jar runs on Paper 26.4, including updates installed without a restart. The Velocity jar runs on Velocity builds with 26.4 support (4.3.2 build 54 and newer).

### Fixed
- **Asks the update sites far less.** A restart or `/pluginpulse reload` reuses the last answer instead of asking every site again, so it only looks once per `check-interval-hours`. When a site can't be reached, the console warns once (and says when it works again), and the next tries wait longer each time, up to once a day. A site that says it is busy is left alone for as long as it asks. Only one check runs at a time.
- **The "update available" line is shown once per new version** instead of again at every check. Admins who join still get the reminder.
- **A failed automatic download (`auto-stage`) is not retried at every check.** The console says so once; `/pluginpulse download <plugin>` tries again.
- **After a plugin was updated without a restart, `/pluginpulse` still showed the old version, and that plugin was no longer checked until `/pluginpulse reload`.** The companion now starts afresh for that plugin once it is back.
- **The guides and store pages no longer say `mode: download` downloads updates by itself.** It never did: it works like `notify`, where an admin's click starts the download. `auto-stage` is the mode that downloads by itself.
- **A downloaded update offers [Install Now] in the companion when the plugin can be swapped without a restart.** The message used to say "restart the server" even for a plugin set to `hot-reload: true`. The button runs `/pluginpulse apply <plugin>`.

### Changed
- **The companion's `config.yml` is arranged in parts** ("About you", "The plugins", "Waiting", "Advanced"), like the Velocity one. Existing files keep working as they are.
- **Two downloads, for every version.** One jar for every regular Minecraft server (Paper, Purpur, Folia and Spigot, 1.20.5 to 26.4) and one for Velocity proxies. There are no per-version downloads or update tracks for PluginPulse itself.

## [0.11.0] - 2026-11-23

### Added
- **Tab completion, clickable buttons, and `ignore` / `unignore` in the companion plugin.** Typing `/pluginpulse` now completes actions, managed plugin names and available versions, Paper update notices include clickable download and ignore buttons, and both `/pluginpulse` and `/pulseproxy` support `ignore <plugin> <version>` and `unignore <plugin> <version>`.

### Changed
- **One companion download for every Minecraft version.** The same PluginPulse Companion jar now runs on 1.20.5 to 1.21.x and on 26.x, on Paper, Folia and Spigot, so there is no separate `-mc26` download any more. If you run the old `-mc26` jar, replace it with this one; your `config.yml` stays as it is.
- **The companion says at startup what your server supports.** The console names the Minecraft version, the kind of server it found and whether plugins set to `hot-reload: true` can be updated without a restart there.

### Fixed
- **Running two downloads of the same plugin at once no longer clashes.** Clicking download twice or overlapping with `auto-stage` now skips the duplicate download instead of writing to the same temporary file.
- **Reloading the companion plugin is safe on Folia and Velocity** while commands or tab completion are in use.
- **Backups work when a plugin's version string contains slashes, colons or spaces,** and remote changelog lines are logged as plain text so HTML or markup in release notes is not swallowed.
- **The default placeholder email in `config.yml` is no longer sent** in API requests if left unchanged.

## [0.10.3] - 2026-10-27

### Fixed
- **Plugins set up with the browser tool or the injector keep checking for updates after an update.** The update is the author's own jar, which has no PluginPulse in it, so the updater used to disappear after the first one. PluginPulse now adds itself to the new jar, with the same settings, before installing it. If that isn't possible (the author moved the main class, or the command-line tool changed a `final` main class in place), the console says so.

## [0.10.2] - 2026-10-26

### Added
- **BuiltByBit as an update source, for checking only.** Set `builtbybit:` to the resource id and `builtbybit-token:` to your own BuiltByBit API key, best as an environment variable (`"${BBB_TOKEN}"`) since the key belongs to your account. BuiltByBit doesn't let outside tools download files, so PluginPulse tells you a new version is out and links to the resource's updates page; you download it there yourself.
- **The browser tool and the command-line injector now handle Velocity plugins.** They add the proxy version of the updater to a Velocity plugin jar, leaving its `velocity-plugin.json` as it is, and a jar made for both Paper and Velocity gets both. Updates are installed when the proxy shuts down; nothing restarts the proxy or reloads plugins on its own.

### Changed
- **The guides now say plainly that PluginPulse never restarts or reloads anything on a Velocity proxy**, so a permissions plugin such as LuckPerms is never switched off underneath your players.

## [0.10.1] - 2026-10-26

### Fixed
- **Paper and Spigot servers no longer get offered a Fabric, NeoForge or Velocity file from Modrinth.** When a project publishes one version per platform, the newest one could be for another platform (LuckPerms' newest is a NeoForge build). PluginPulse now asks Modrinth only for files this server can run: Paper, Spigot, Bukkit, Purpur or Folia on a server, Velocity on a proxy. A source with its own loader list keeps it.

## [0.10.0] - 2026-10-26

### Added
- **Velocity support, for the library and the companion.** Plugins for Velocity proxies can shade `pluginpulse-velocity` and use the same `pluginpulse.yml`, and proxy owners get their own companion jar, run with `/pulseproxy` (or `/ppp`) so it never hides `/pluginpulse` on the servers behind it. Works on Velocity 3.4 up to 4.3. Downloaded updates are put in place when the proxy shuts down, since Velocity can't swap a running plugin.
- **Picks the Velocity download** when a plugin publishes one file per platform: Modrinth and Hangar are asked for Velocity builds, and on GitHub a file with "velocity" in its name is preferred.

### Changed
- **The platform-free part of the library now lives in `pluginpulse-common`.** `pluginpulse-core` pulls it in on its own, so a build that shades core keeps working with no change. The Paper API is untouched.
- **Updated the build tools and libraries** to their current releases, including Gradle 9.8.2.

### Fixed
- **The command-line injector reads plugins built for Java 25**, which most Minecraft 26.x plugins are. It used to stop with an "unsupported class file" error.

## [0.9.0] - 2026-09-23

Tested on Paper 26.3 (build 35) and Spigot 26.3: update checks, downloads, installs on restart, installs without a restart, and the companion plugin.

### Added
- **Picks the download made for your server's Minecraft version.** When a plugin publishes separate jars (for example 1.21, 26.1 and 26.3), PluginPulse takes the one Modrinth or Hangar lists for your server, with no `track` needed. Turn it off with `match-server-version: false`.
- **Releases are built and published automatically** when a version is tagged, with both companion jars attached.

### Fixed
- **Stopping the server during an update check no longer prints errors.** It used to show a "nag the author" error, or a "zip file closed" error against the plugin that bundles PluginPulse.
- **The companion plugin now manages plugins that start after it.** Before, it skipped them with "Managing 0 plugin(s)", depending on the order the server enabled plugins.
- **After an install without a restart, the update command works again.** It kept talking to the old version and failed until the next restart.
- **Installing without a restart works on Spigot.** It used to fail halfway, leaving the plugin switched off with no commands until a restart.
- **Installing without a restart no longer runs the plugin's startup step twice** on Paper.
- **Update notices on Spigot read cleanly.** Part of the button text used to show up as raw markup.
- **Installing without a restart now respects plugins that depend on it** through `paper-plugin.yml`, not only `plugin.yml`.
- **`update status` tells the truth before the first check and after a failed one.** It used to say "up to date" in both cases.
- **The self-registered update command now tells players they lack permission** instead of saying nothing.
- **A track that has no release never falls back to another track's jar** on Modrinth. A plain version with no suffix is still accepted.
- **Servers with a Turkish system language get the right default permission** (`plugin.update`, not a dotless-i spelling).
- **Version text from an update source can no longer change what a clickable message does.**
