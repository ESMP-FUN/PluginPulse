# Changelog

All notable changes to PluginPulse are documented in this file.
The format follows [Common Changelog](https://common-changelog.org/) (with an Unreleased section) and [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [0.13.0] - 2026-12-22

### Changed
- Ask five questions in the setup tour, starting with the language.
- Accept just the project name for Hangar, and offer only full releases made for your kind of server.
- Look through the newest 30 GitHub releases and prefer a jar made for your kind of server.
- Accept whole Modrinth, GitHub, and Hangar page links in the browser tool.

### Added
- Speak six languages with the `language` setting, or follow each player's own Minecraft language with `auto`.
- Change any in-game line in `messages.yml`.
- Add `default-mode` on Velocity, and support Minecraft 26.4.1 and Velocity 4.4.
- Add `<download_cmd>`, `<ignore_cmd>`, and `<apply_cmd>` placeholders for plugin developers' notices.

### Fixed
- Turn a plugin off with `mode: off` written without quotes.
- Refuse downloads that aren't a real plugin jar or are larger than 256 MB.
- Cap the wait a site can ask for at one day, so checks never stop for good.
- Keep backups made in the same second apart, and never leave a half-copied jar after `/pluginpulse restore`.
- Roll back cleanly when an update without a restart fails, and allow those updates again for jars made for both Paper and Spigot.
- Wait for a Velocity proxy to shut down before putting updates in place, even after a reload.
- Find plugins listed with different capitals, and report unknown names in `source-order`.
- Keep the download button out of `check-only` notices, and stop release notes from changing the console's colours.
- Show colours and tab completion properly in the setup tour, and suggest proxy commands only to people who may run them.
- Handle signed jars, jars set up before, and quoted main classes in the injectors and browser tool.

## [0.12.0] - 2026-12-13

### Changed
- Arrange the companion's `config.yml` in parts, while existing files keep working.
- Offer two downloads only: one jar for Paper, Purpur, Folia, and Spigot from 1.20.5 to 26.4, and one for Velocity.

### Added
- Add `/pluginpulse setup`, a short tour of the main settings, with a join reminder that `setup-reminder: false` turns off.
- Add `default-mode` in `config.yml` for every plugin that doesn't set its own mode.
- Support Minecraft 26.4, including updates installed without a restart.
- Add a step-by-step tutorial with pictures and a page for Velocity proxies.

### Fixed
- Ask update sites far less often, reuse the last answer after a restart, and wait longer after each failure.
- Show the "update available" line once per new version, and report a failed automatic download once.
- Keep checking a plugin that was updated without a restart, and show its new version.
- Offer [Install Now] when a downloaded update can be installed without a restart.
- Explain in the guides that `auto-stage`, not `download`, is the mode that downloads by itself.

## [0.11.0] - 2026-11-23

### Changed
- Ship one companion jar for Minecraft 1.20.5 through 26.x, so replace an old `-mc26` jar with this one.
- Say at startup which Minecraft version and kind of server was found, and whether updates without a restart work there.

### Added
- Complete actions, plugin names, and versions with tab, and add clickable download and ignore buttons to Paper notices.
- Add `ignore` and `unignore` to `/pluginpulse` and `/pulseproxy`.

### Fixed
- Skip a second download of the same plugin while the first is still running.
- Reload the companion safely on Folia and Velocity while commands are in use.
- Make backups for versions with slashes, colons, or spaces in their name, and show release notes as plain text.
- Stop sending the placeholder email from `config.yml` when it was left unchanged.

## [0.10.3] - 2026-10-27

### Fixed
- Keep checking for updates after updating a plugin that was set up with the browser tool or the injector.

## [0.10.2] - 2026-10-26

### Added
- Check BuiltByBit for new versions with your own API key, and link to the updates page to download them there.
- Set up Velocity plugins with the browser tool and the command-line injector.

### Fixed
- Say plainly in the guides that nothing is ever restarted or reloaded on a Velocity proxy.

## [0.10.1] - 2026-10-26

### Fixed
- Ask Modrinth only for files this server can run, instead of offering a Fabric, NeoForge, or Velocity file.

## [0.10.0] - 2026-10-26

### Added
- Support Velocity proxies from 3.4 to 4.3 in the library, with a companion plugin run through `/pulseproxy`.
- Pick the Velocity download when a plugin publishes one file per platform.

### Fixed
- Read plugins built for Java 25 with the command-line injector.

## [0.9.0] - 2026-09-23

### Added
- Pick the download made for your server's Minecraft version, which `match-server-version: false` turns off.
- Wait a while before acting on brand-new releases when you choose to.

### Fixed
- Stop printing errors when the server stops during an update check.
- Manage plugins that start after the companion plugin.
- Make updates without a restart work on Spigot, run the startup step once, and respect plugins that depend on them.
- Keep the update command working after an update without a restart.
- Show update notices cleanly on Spigot.
- Report the true state in `update status` before the first check and after a failed one.
- Tell players when they lack permission, and set the right default permission on Turkish systems.
- Never fall back to another track's jar on Modrinth, and stop version text from changing what a click does.

## [0.8.0] - 2026-07-10

### Added
- Follow the last successful build of a Jenkins job, with an optional `jenkins-artifact` filter to pick the right jar.

## [0.7.0] - 2026-07-08

### Added
- Update from private GitHub repositories with an access key, and install updates without a click.
- Set up plugins written in Kotlin with the browser tool.

## [0.6.0] - 2026-07-06

### Added
- Add the companion plugin, a browser tool, and a command-line injector for plugins without a built-in updater.
- Choose the order in which update sites are asked with `source-order`.
- Add a separate `-mc26` companion download for Minecraft 26.

## [0.5.0] - 2026-07-05

### Added
- Let plugins register their own update command by themselves.

## [0.4.1] - 2026-07-05

### Fixed
- Follow a separate update track only on the Minecraft version it is meant for.

## [0.4.0] - 2026-07-05

### Added
- Support Spigot, and set everything up from a single file.

## [0.3.2] - 2026-07-05

### Fixed
- Make updates without a restart work on current Paper versions.

## [0.3.1] - 2026-07-05

### Fixed
- Stop Modrinth from offering another track's build to servers that follow no track.

## [0.3.0] - 2026-07-05

### Added
- Install updates without a restart for plugins that turn it on.

## [0.2.0] - 2026-07-05

### Added
- Download and verify updates, back up the current jar, and install on the next restart.

## [0.1.0] - 2026-07-05

*First release.*

### Added
- Check several sites for plugin updates and tell admins about them.
