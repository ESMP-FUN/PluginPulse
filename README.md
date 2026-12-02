# PluginPulse

Keep Minecraft server plugins up to date, three ways, depending on who you are.

## Which of these are you?

| You... | Use | Guide |
|---|---|---|
| **build your own plugin** and want it to self-update | shade the library | **[Adopting the library](https://esmp-fun.gitbook.io/plugins/pluginpulse/guides/adopting-the-library)** |
| **run a server** and just want your installed plugins updated | the companion plugin | **[Companion plugin](https://esmp-fun.gitbook.io/plugins/pluginpulse/guides/companion-plugin)** |
| **have a jar** you can't or won't rebuild | the browser tool | **[Web tool](https://esmp-fun.gitbook.io/plugins/pluginpulse/guides/web-tool)** |

![An update notice in chat, with Download Latest Version, Download & Install and Ignore buttons](gitbook/.gitbook/assets/update-notice.png)

**Server owners:** there are two downloads. `pluginpulse-companion-<version>.jar`
runs on every regular server (Paper, Purpur, Folia and Spigot, Minecraft 1.20.5
up to 26.x, ready for 26.4); `pluginpulse-companion-velocity-<version>.jar` is
for Velocity proxies. Join as an admin and run `/pluginpulse setup` for a short
tour of the main choices, then list your plugins in `config.yml`. The
[step-by-step tutorial](https://esmp-fun.gitbook.io/plugins/pluginpulse) has
pictures of every step.

Each guide stands alone and assumes no prior knowledge. Follow only *yours*.
New to a term? See the **[glossary](https://esmp-fun.gitbook.io/plugins/pluginpulse/reference/glossary)**. Not sure where your
plugin's updates live? See **[finding your update source](https://esmp-fun.gitbook.io/plugins/pluginpulse/reference/update-sources)**.

Everything below is the **developer reference** for the library (Path 1). Server
owners and jar-only users should follow their guide above instead.

---

A small, dependency-free update-checker library for Paper, Spigot **and
Velocity** plugins. Shade it in, point it at where you publish releases, and your plugin
gains:

- **Multi-source update checking**: Modrinth, GitHub Releases, Hangar, Jenkins
  CI, BuiltByBit (check only), or any self-hosted JSON manifest, with ordered
  fallbacks.
- **Clickable admin notifications**: MiniMessage console + in-game notices on
  login, permission-gated, fully re-brandable.
- **Version intelligence**: semver-ish comparison, pre-release awareness
  (`1.2.0-beta1 < 1.2.0`), and distribution *tracks* for projects that ship
  parallel builds (e.g. `1.7.3` and `1.7.3-mc26`).
- **Rate-limit citizenship**: identifying User-Agent (required by Modrinth),
  persisted check state, jittered intervals.
- **Folia support**: automatic scheduler detection, or plug in your own adapter.
- **Verified one-command installs**: downloads are checksum-verified
  (sha512 > sha256 > sha1), the running jar is backed up, and the new jar is
  staged into the server's `plugins/update/` folder to apply on the next
  restart. One-command rollback to the latest backup.

## Requirements

- Paper (or a fork) 1.20.5+, **or Spigot 1.20.5+**, **or Velocity 3.4+**
  (up to 4.3), Java 21+.
- No runtime dependencies. On Paper, notices render as rich clickable
  MiniMessage; on Spigot (no Adventure) they automatically fall back to plain
  text with the download URL spelled out. Everything else works identically.

## Installation

Via [JitPack](https://jitpack.io):

```kotlin
repositories {
    maven("https://jitpack.io")
}

dependencies {
    implementation("com.github.ESMP-FUN.PluginPulse:pluginpulse-core:v0.11.0")
}
```

The `pluginpulse-core` artifact pulls in `pluginpulse-common` (the shared,
platform-free part); both end up in your shaded jar. Shade and **relocate**
them (Gradle Shadow shown, one line covers both):

```kotlin
tasks.shadowJar {
    relocate("io.github.darkstarworks.pluginpulse", "my.plugin.libs.pluginpulse")
}
```

## Quick start (no code, one file)

**1.** Drop a `pluginpulse.yml` into `src/main/resources/`:

```yaml
# Fill in whichever sources apply: the first one is primary, the rest are
# fallbacks. You need at least one.
modrinth: my-project-slug        # Modrinth project slug (optional)
github: me/my-plugin             # GitHub "owner/repo" for Releases (optional)
hangar: my-project               # Hangar project slug (optional)
# jenkins: https://ci.example.org/job/MyPlugin/   # Jenkins job URL (optional)
# jenkins-artifact: "Paper"      # optional regex: which jar when a build ships several
# builtbybit: 12345              # BuiltByBit resource id, check only (optional)
# builtbybit-token: "${BBB_TOKEN}"   # your BuiltByBit API key, needed with builtbybit

permission: myplugin.admin       # who sees notices / can run /myplugin update
command-root: /myplugin          # enables clickable buttons; self-registered if free
user-agent-contact: you@example.com   # required by Modrinth's API rules
mode: notify                     # off | check-only | notify | download | auto-stage
check-interval-hours: 6
# hold-new-updates: false        # true = ignore a release until it has been publicly
# hold-new-updates-hours: 18     # available for this long, so a broken release that
#                                # gets hotfixed hours later is never installed
# match-server-version: true     # default true: when the plugin publishes separate jars
#                                # for 1.21 and 26.x, take the one listed for this
#                                # server's Minecraft version (Modrinth and Hangar)
# track: mc26                    # optional: only take versions ending in "-<track>"
# self-register-command: true    # default true; see below
```

**2.** Three lines in your plugin:

```java
@Override public void onEnable()  { PluginPulse.bootstrap(this); }
@Override public void onDisable() { PluginPulse.shutdown(this); }

// in your command executor, when the first arg is "update":
//   PluginPulse.handleUpdateCommand(this, sender, Arrays.copyOfRange(args, 1, args.length));
```

**Self-registered command.** When `command-root` is set, PluginPulse registers a
matching command (`/myplugin update ...`) straight into the server's command map
if (and only if) that name is not already taken. So:

- If your plugin **already declares** `command-root` in its `plugin.yml`, that
  command is left untouched and you delegate `update` to
  `PluginPulse.handleUpdateCommand(...)` as shown above.
- If it **doesn't** (injected jars, or a one-file adopter who'd rather not write a
  command class), you get a working `/myplugin update` for free, no descriptor
  entry, no executor.

Registration is fail-soft across Spigot/Paper/Folia and never throws into your
lifecycle; set `self-register-command: false` to opt out.

That's it. Server owners can override `mode`, `check-interval-hours`,
`hold-new-updates` and `hold-new-updates-hours` from an `update:` section in your
plugin's own `config.yml` without you doing anything.

### Letting releases settle first

`hold-new-updates` makes the updater ignore a release until it has been publicly
available for `hold-new-updates-hours` (default 18). It exists for the case where
a publisher ships a broken release and hotfixes it a few hours later: a server
that waits never installs the broken one, instead of picking it up and then
sitting on it until the next check.

The clock is the publisher's own release timestamp (Modrinth, GitHub, Hangar and
Jenkins all report one), falling back to the first time this server saw the
version, which can only lengthen the wait, never shorten it. The hold suppresses
notices, downloads and auto-staging alike; an admin running `update download` by
hand still gets the release immediately, and `update status` explains what is
being held and for how much longer.

## Advanced usage (builder)

For custom sources (self-hosted manifests), message overrides, a supplied
scheduler, or the hot-reload engine, use the builder directly:

```java
public final class MyPlugin extends JavaPlugin {
    private Updater updater;

    @Override
    public void onEnable() {
        updater = Updater.builder(this)
            .source(new ModrinthSource("myplugin"))
            .fallbackSource(new GitHubReleasesSource("me/myplugin"))
            .mode(UpdateMode.NOTIFY)
            .checkInterval(Duration.ofHours(6))
            .permission("myplugin.admin")
            .userAgentContact("you@example.com")   // required by Modrinth's API rules
            .build();
        updater.start();
    }

    @Override
    public void onDisable() {
        if (updater != null) updater.shutdown();
    }
}
```

### Commands

Delegate your `/myplugin update ...` subcommand to the bundled handler:

```java
UpdateSubcommand updateCmd = new UpdateSubcommand(updater);
// in your command executor:
case "update" -> updateCmd.handle(sender, Arrays.copyOfRange(args, 1, args.length));
```

which provides `check`, `download`/`install`, `apply` (hot reload, when
enabled), `ignore <v>`, `unignore <v>`, `restore` (stage the latest backup
for rollback), and `status`.

### Update modes

| Mode | Behavior |
|---|---|
| `CHECK_ONLY` | silent checks; results via API only |
| `NOTIFY` | + console & in-game notices (default) |
| `DOWNLOAD` | + admins may `update download` to stage a verified jar for the next restart |
| `AUTO_STAGE` | + new releases are downloaded, verified and staged automatically |

Staging writes the new jar into the server's update folder under the running
jar's exact filename (required by Bukkit's swap-on-restart mechanism), after
backing up the current jar to `plugins/<plugin>/pluginpulse/backups/`
(retention configurable via `.backupRetention(n)`). Downloads without a
published checksum are refused unless you opt out with `.requireHash(false)`.
A `pending-update.json` marker tracks whether a staged update actually applied
on the next boot; if it didn't, the plugin warns instead of re-staging forever.

## Sources

| Source | Constructor | Hashes | Notes |
|---|---|---|---|
| Modrinth | `new ModrinthSource("slug")` | sha1 + sha512 | 300 req/min limit; optional loader/game-version filters |
| GitHub Releases | `new GitHubReleasesSource("owner/repo")` | `digest` field or `.sha256` sidecar asset | 60 req/hr unauthenticated, keep intervals long; optional token |
| Hangar | `new HangarSource("slug")` | sha256 | platform selectable (`PAPER`/`VELOCITY`/`WATERFALL`) |
| Jenkins | `new JenkinsSource("https://ci.example.org/job/X/")` | none: download modes need `require-hash: false` | last successful build; optional artifact-name filter |
| BuiltByBit | `new BuiltByBitSource("12345", token)` | none: check only | the API offers no file download, so updates are announced with a link to the resource's updates page; needs the owner's own API key, best passed as `${ENV_VAR}` |
| Custom JSON | `new CustomJsonSource(url, headers)` | any | self-hosted manifest; headers carry auth (e.g. licence keys) |

### Custom manifest format

```json
{
  "version": "1.0.4",
  "changelog": "Fixed ...",
  "download": "https://example.com/dl/plugin-1.0.4.jar",
  "filename": "plugin-1.0.4.jar",
  "sha256": "...",
  "size": 123456,
  "restart-required": true,
  "page": "https://example.com/plugin",
  "tracks": { "mc26": { "version": "1.0.4-mc26", "download": "...", "sha256": "..." } }
}
```

### Tracks

If you publish parallel builds for different Minecraft generations (tags like
`v1.7.3` and `v1.7.3-mc26`), set `.track("mc26")` on the build that should
follow the suffixed releases. Version comparison ignores the suffix; source
selection uses it to pick the right release/asset/manifest entry.

## Customizing messages

All notices are MiniMessage templates with `<prefix>`, `<current>`, `<latest>`,
`<page>`, `<cmdroot>` placeholders:

```java
.prefix("<gradient:gold:yellow>[MyPlugin]</gradient>")
.message(UpdateNotifier.KEY_PLAYER, "<prefix> <latest> is out! <click:open_url:'<page>'>[Get it]</click>")
```

## Hot reload (opt-in, use with care)

The separate `pluginpulse-hotreload` artifact can apply a staged update
**without a restart**: it unloads the running plugin (disable, unregister
listeners/tasks/services/channels/commands, remove plugin-manager bookkeeping,
close the classloader, which also releases the Windows jar lock), swaps the
jar, and loads + enables the new version. If the new version fails to load it
rolls back to the automatic backup.

```kotlin
implementation("com.github.ESMP-FUN.PluginPulse:pluginpulse-hotreload:v0.11.0")
```

```java
.reloadEngine(HotReloadEngine.create())   // on the Updater builder
```

Admins then get `update apply` (after `update download`) in addition to the
restart path.

**Hard limits, by design:**

- Refused on **Folia**: regionized schedulers can't be torn down safely.
- Refused while other enabled plugins **depend on yours** (hard or soft).
- Your plugin must shut down cleanly: static state, thread pools, coroutine
  dispatchers and objects other plugins captured from the old instance are
  your responsibility. Repeated reloads can leak metaspace.
- Works on Paper's legacy and 1.20.5+ plugin-manager internals; on unknown
  future layouts it refuses with a clear message instead of corrupting state.

Restart-install remains the recommended default; treat hot reload as a
convenience for small, self-contained updates.

## Velocity

Use the `pluginpulse-velocity` artifact instead of `pluginpulse-core`. It reads
the same `pluginpulse.yml`, so the one-file quick start works unchanged:

```kotlin
implementation("com.github.ESMP-FUN.PluginPulse:pluginpulse-velocity:v0.11.0")
```

```java
@Subscribe
public void onInit(ProxyInitializeEvent event) {
    VelocityPulse.bootstrap(proxy, this, dataDirectory); // your @DataDirectory, or null
}
```

Or the builder, with the same options as on Paper:

```java
VelocityUpdater.builder(proxy, this)
    .source(new ModrinthSource("my-project", List.of("velocity"), List.of()))
    .commandRoot("/myplugin")
    .logger(logger)
    .build()
    .start();
```

How it differs from Paper:

- **Updates go in when the proxy stops.** Velocity has no update folder and
  can't swap a running plugin, so a download waits in
  `plugins/<id>/pluginpulse/update/` and is moved over the live jar during
  shutdown. The updater listens for the shutdown itself; `shutdown()` is safe
  to call as well. On Windows the live jar is locked, so the move can fail;
  the console then says which file to move by hand.
- **The right download is picked for you.** Sources set up from
  `pluginpulse.yml` ask Modrinth for `velocity` builds, ask Hangar for the
  `VELOCITY` platform, and prefer a GitHub asset with "velocity" in its name.
- **No hot reload and no `track`.** One proxy serves every Minecraft version,
  so `track` and `match-server-version` don't apply.
- **Permissions** default to `<plugin id>.update`. Velocity has no op, so
  players need a permissions plugin to get it; the console always has it.
- Owners can override `mode`, `check-interval-hours`, `hold-new-updates` and
  `hold-new-updates-hours` in an `update:` section of `config.yml` in the
  plugin's data folder, the same as on Paper.

## License

Source-available: free to view, study, and run; no commercial use or
redistribution. See [LICENSE](LICENSE) for the full terms.
