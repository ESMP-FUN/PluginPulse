# Language and messages.yml

PluginPulse ships with six languages and lets you edit any in-game line in
`messages.yml`.

## Supported languages

Set `language` in `config.yml` (under `[Part 1]`):

| Value | Language |
| --- | --- |
| `en` | English (default) |
| `pt_BR` | Portuguese (Brazil) |
| `es` | Spanish |
| `de` | German |
| `ru` | Russian |
| `pl` | Polish |
| `auto` | Each player's own Minecraft language (falls back to English) |

On a Paper or Spigot server, you can also pick the language as the first
question of `/pluginpulse setup`. Changing it there updates the rest of the
tour straight away.

Regional codes such as `de_AT`, `es_MX` and `pt_PT` match the closest bundled
translation automatically.

## Console stays in English

Server and proxy console logs always stay in English. That keeps errors easy to
search for and easier to share when asking for help.

## Customizing wording with messages.yml

On first start, PluginPulse writes a `messages.yml` file to its folder:

* Paper/Spigot: `plugins/PluginPulseCompanion/messages.yml`
* Velocity: `plugins/pluginpulse/messages.yml`

Every line in that file starts commented out with `# `. That way changing
`language:` in `config.yml` works right away without English defaults hiding
the built-in translation.

To override a line:

1. Remove `# ` from the section headers above the line you want to change.
2. Remove `# ` from that line and edit the text after the colon.
3. Run `/pluginpulse reload` (or `/pulseproxy reload` on Velocity).

Your uncommented edits always win over the built-in translation. Any line you
leave commented out keeps using the built-in translation (or English if a key
is missing).

If you copy an older full English `messages.yml` onto your server and switch
`language:`, untouched lines that still match English fall through to the
chosen translation, while lines you edited still win.

## Formatting and placeholders

* Lines use MiniMessage tags such as `<gray>`, `<green>`, `<yellow>` and
  `<white>`. On Spigot, tags are removed automatically and plain text is sent.
* Keep placeholders like `{plugin}`, `{version}`, `{current}`, `{latest}`,
  `<prefix>`, `<current>`, `<latest>`, `<page>`, `<download_cmd>`,
  `<ignore_cmd>` and `<apply_cmd>` unchanged so PluginPulse can fill them in.
* If you override a line whose key is `on` or `off`, keep quotes around the
  key (`"on":` and `"off":`) so YAML treats it as text.
