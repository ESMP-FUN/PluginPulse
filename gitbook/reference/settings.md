# Settings (config.yml)

`plugins/PluginPulseCompanion/config.yml` is split into parts, each with its
own explanation in the file. After a change, type `/pluginpulse reload`.

## [Part 1] - About you

| Setting | Default | What it does |
| --- | --- | --- |
| `language` | `en` | Language for in-game messages: `en`, `pt_BR`, `es`, `de`, `ru`, `pl`, or `auto` (each player's Minecraft language). The tour's first question. See [Language and messages.yml](language-and-messages.md) |
| `user-agent-contact` | (empty) | Your email address or website. Modrinth asks for one |
| `default-mode` | `notify` | What happens when an update is found: `notify`, `auto-stage` or `check-only` |
| `check-interval-hours` | `6` | How often to look, in hours (at least 1) |

| Mode | What happens |
| --- | --- |
| `check-only` | Nothing is said. Only `/pluginpulse` shows what is new |
| `notify` | Admins get a message with a download button |
| `auto-stage` | Every update is downloaded by itself and installed at the next restart (or straight away with `hot-reload: true`) |
| `off` | On a plugin's own entry only: leave that plugin alone |

`download` from older config files still works and means the same as `notify`.

## [Part 2] - The plugins

One entry per plugin under `plugins:`, named as in `/plugins`, with one place
it is published (see [Finding your update source](../update-sources.md)).
Optional lines per entry:

| Line | What it does |
| --- | --- |
| `mode` | This plugin's own choice from the table above |
| `hot-reload: true` | Install this plugin's updates without a restart where safe, see [Install without a restart](../guides/hot-reload.md) |
| `match-server-version: false` | When a plugin publishes one file per Minecraft version, the one made for your server is taken. `false` takes the newest whatever it was made for |
| `track` | Only take versions whose number ends in `-<track>`, for example `track: mc26`. Rarely needed |
| `require-hash: false` | Accept a download that has no published fingerprint (Jenkins) |
| `github-token`, `builtbybit-token` | Keys for private GitHub repositories and BuiltByBit |
| `jenkins-artifact` | Picks the right file when a Jenkins build has several |
| `source-order` | Which place to try first when an entry lists several |
| `hold-new-updates`, `hold-new-updates-hours` | The waiting below, for this plugin only |

## [Waiting]

| Setting | Default | What it does |
| --- | --- | --- |
| `hold-new-updates` | `false` | Leave a brand-new release alone for a while, see [Let new releases settle](../guides/waiting.md) |
| `hold-new-updates-hours` | `18` | How long, in hours |

## [Advanced]

| Setting | Default | What it does |
| --- | --- | --- |
| `setup-reminder` | `true` | Remind admins about `/pluginpulse setup` when they join, until they open it once |
