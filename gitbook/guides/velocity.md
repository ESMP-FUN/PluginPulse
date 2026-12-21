# On a Velocity proxy

A Velocity proxy gets its own PluginPulse, which keeps the plugins on the proxy
up to date. The servers behind the proxy each run the regular one from
[Install it](../getting-started/install.md).

Velocity has no windows or clickable setup tour, so the proxy version is set up
in its `config.yml`, which walks you through it. The console lines below are
what you see.

## Step 1 - Install it

1. Download **`pluginpulse-companion-velocity-<version>.jar`** from
   [Modrinth](https://modrinth.com/plugin/pluginpulse) or the
   [GitHub releases page](https://github.com/ESMP-FUN/PluginPulse/releases).
   It runs on Velocity 3.4 to 4.4.
2. Put it in the proxy's `plugins` folder and restart the proxy.

```
[pluginpulse]: No plugins configured yet: edit config.yml and run /pulseproxy reload.
```

## Step 2 - Add the proxy's plugins

Open `plugins/pluginpulse/config.yml`. It has the same parts as the server
version:

* `[Part 1]`: `language` (`en`, `pt_BR`, `es`, `de`, `ru`, `pl` or `auto`),
  your email address or website in `user-agent-contact`, and how often to look.
  To edit any in-game line yourself, uncomment it in
  `plugins/pluginpulse/messages.yml` (see
  [Language and messages.yml](../reference/language-and-messages.md)).
* `[Part 2]`: one entry per plugin. The name on the left is the plugin's id as
  `/velocity plugins` shows it.
* `[Waiting]`: let brand-new releases settle, as on a server.

```yaml
plugins:
  luckperms:
    modrinth: luckperms
    mode: notify
```

When a plugin publishes one file for Paper and one for Velocity, the proxy
version picks the Velocity one by itself.

## Step 3 - Reload and check

In the proxy console:

```
> pulseproxy reload
PluginPulse Companion reloaded: managing 1 plugin(s).
> pulseproxy
PluginPulse Companion: managing 1 plugin(s):
 - luckperms: update available: 5.5.1 (you have 5.5.0).
```

The command is `/pulseproxy` (or `/ppp`), so that `/pluginpulse` still reaches
the servers behind the proxy. It has the same actions: `check`, `download`,
`restore`, `ignore`, `unignore` and `reload`.

## Step 4 - Install an update

```
> pulseproxy download luckperms
luckperms: downloading 5.5.1 in the background...
[luckperms] Update 5.5.1 downloaded. It is put in place when the proxy shuts down, so restart the proxy to apply it.
```

Velocity can't swap a plugin while the proxy runs, so the new file waits. When
you stop or restart the proxy, it is put in place:

```
Installed the downloaded update of luckperms. It runs from the next start of the proxy.
```

PluginPulse never restarts the proxy or reloads its plugins by itself, so your
permissions plugin is never switched off under your players. You choose when
the proxy restarts.

{% hint style="info" %}
**Permissions on a proxy.** Velocity has no operators. Give
`pluginpulse.admin` to your staff with a permissions plugin such as
LuckPerms. The proxy console can always use `/pulseproxy`.
{% endhint %}

{% hint style="warning" %}
**On Windows** the running jar is locked, so putting the update in place can
fail. The console then names the file to move and where, with the proxy
stopped.
{% endhint %}

Next: [Commands & permissions](../reference/commands.md).
