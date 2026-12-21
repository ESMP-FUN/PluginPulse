# PluginPulse

PluginPulse keeps your server's plugins up to date. It looks at the page where
each plugin publishes its releases, tells you when a new version is out, and
installs it for you when you say so.

<figure><img src=".gitbook/assets/update-notice.png" alt="Chat: [HomesPlus] You are using version 1.0, latest version is 1.1, with Download Latest Version, Download &amp; Install and Ignore buttons"><figcaption></figcaption></figure>

## Which part is for you?

| You... | Read |
| --- | --- |
| **run a server** (Paper, Spigot, Folia, Purpur) and want your plugins kept up to date | [Start here](getting-started/install.md), the whole tutorial in order |
| **run a Velocity proxy** in front of your servers | [Install it](getting-started/install.md), then [On a Velocity proxy](guides/velocity.md) |
| **have a plugin jar** you can't rebuild and want it to update itself | [Browser tool](web-tool.md) |
| **write plugins** and want yours to update itself | [Shade the library](adopting-the-library.md) |

## What it does for you

* **Looks in the right place.** Modrinth, GitHub, Hangar, BuiltByBit and
  Jenkins, with a second place to try if the first one is down.
* **Tells your staff.** A message when an admin joins, with a button that
  downloads and installs the update.
* **Installs safely.** The download is checked against the fingerprint the
  author published, your current jar is backed up first, and one command
  puts the old version back.
* **No restart where it is safe.** A plugin you allow can be swapped while the
  server runs. Everything else is installed at the next restart.
* **Waits out bad releases if you want.** A brand-new release can be left alone
  for a few hours, so an author's quick fix lands first.

## Two downloads

| Download | For |
| --- | --- |
| `pluginpulse-companion-<version>.jar` | Every regular Minecraft server: Paper, Purpur, Folia and Spigot, Minecraft 1.20.5 up to 26.4.1, one file for all of them |
| `pluginpulse-companion-velocity-<version>.jar` | Velocity proxies, version 3.4 to 4.4 |

Both are on [Modrinth](https://modrinth.com/plugin/pluginpulse) and the
[GitHub releases page](https://github.com/ESMP-FUN/PluginPulse/releases).

Next: [Install it](getting-started/install.md).
