# Troubleshooting

**A plugin shows under "Skipped".** The line says why:

* `not installed`: the name doesn't match `/plugins`. Copy it exactly,
  capitals included.
* `no ... source configured`: the entry has no `modrinth`, `github`, `hangar`,
  `builtbybit` or `jenkins` line.
* `mode: off`: you asked PluginPulse to leave it alone.

**"has no matching versions" in the console.** The plugin's page has no
release PluginPulse can use for your server. Check the name in the address,
and if the entry has a `track` line, whether the plugin still publishes that
line.

**Modrinth refuses the check.** Fill in `user-agent-contact` in `config.yml`.

**GitHub says "rate limit".** GitHub allows about 60 checks an hour from one
server without a key. Keep `check-interval-hours` at 6 or more, or add a
`github-token`. PluginPulse waits as long as the site asks before it tries again.

**"Update check failed ... Trying again by itself in about 12 hours".** The site
could not be reached. You see this once; the next tries wait longer each time,
up to once a day, and the console says so when checks work again. Run
`/pluginpulse check` to try right away.

**"downloaded WITHOUT checksum verification", or the download is refused for
having no checksum.** The page publishes no fingerprint. Jenkins never does.
Add `require-hash: false` to that plugin's entry if you trust it.

**[Install Now] doesn't show, or "hot reload refused".** The plugin's entry
needs `hot-reload: true`, and it must be safe to swap (see
[Install without a restart](guides/hot-reload.md)). The message says what
stopped it. Restart the server instead.

**After a hot reload on Paper 1.21.1 the plugin's command says "plugin is
disabled".** A Paper 1.21.1 problem; restart the server once. Paper 1.21.11
and newer don't have it.

**The update was downloaded but the old version still runs after a restart.**
Look in `plugins/update/`: the file there must have the same name as the
plugin's jar in `plugins/`. `/pluginpulse` says when an update didn't apply.

**The reminder about the setup keeps coming.** It stops once you open
`/pluginpulse setup`, or set `setup-reminder: false`.

**BuiltByBit updates are never downloaded.** BuiltByBit doesn't allow it. You
get the message with a link and download it yourself.
