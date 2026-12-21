# Install it

This page gets PluginPulse running on your server. It takes a minute.

The pictures in this tutorial come from **Emerald SMP**, a small example server
with three plugins to keep up to date: HomesPlus, ShopKeeper and TreeFeller.

## Step 1 - Download the right file

Get **`pluginpulse-companion-<version>.jar`** from
[Modrinth](https://modrinth.com/plugin/pluginpulse) or the
[GitHub releases page](https://github.com/ESMP-FUN/PluginPulse/releases).

It is the same file for every regular server: Paper, Purpur, Folia and Spigot,
from Minecraft 1.20.5 up to 26.4.1. You need Java 21 or newer, which every
server from 1.20.5 on already uses.

{% hint style="info" %}
**Running a Velocity proxy?** It has its own file,
`pluginpulse-companion-velocity-<version>.jar`. Put the regular file on each
server behind the proxy and follow [On a Velocity proxy](../guides/velocity.md)
for the proxy itself.
{% endhint %}

## Step 2 - Put it in plugins

1. Copy the file into your server's `plugins` folder.
2. Restart the server.

The console now says which server it found and whether plugins can be updated
without a restart there:

```
[PluginPulseCompanion] Enabling PluginPulseCompanion v0.13.0
[PluginPulseCompanion] Running on Minecraft 26.4.1, using the support for Paper 1.20.5 and newer. Plugins set to hot-reload: true can be updated without a restart where it is safe.
[PluginPulseCompanion] No plugins configured yet: edit config.yml and run /pluginpulse reload.
```

The last line is expected on a new install. You tell it which plugins to look
after in a moment.

## Step 3 - Join as an admin

Join the server as an operator. A couple of seconds after you join, PluginPulse
offers its setup tour:

<figure><img src="../.gitbook/assets/setup-reminder.png" alt="Chat: [PluginPulse] Want to set up how your plugins are kept up to date? [Start the setup]"><figcaption></figcaption></figure>

This reminder comes back at most three times, a week apart, until you open the
tour once. Turn it off with `setup-reminder: false` in `config.yml`.

{% hint style="info" %}
**Not an operator?** Anyone with the `pluginpulse.admin` permission gets the
notices and can use `/pluginpulse`. See
[Commands & permissions](../reference/commands.md).
{% endhint %}

Next: [Run the setup tour](setup-tour.md).
