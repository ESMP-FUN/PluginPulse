# Add your plugins

The tour set how updates are handled. Now tell PluginPulse which plugins to
look after and where each one publishes its updates.

{% hint style="info" %}
**Came here for the companion plugin?** This is it: the PluginPulse Companion
is the plugin from [Install it](getting-started/install.md). The Velocity
proxy version has its own page, [On a Velocity proxy](guides/velocity.md).
{% endhint %}

## Step 1 - Find each plugin's name

Type `/plugins` in game. The names it lists are the names PluginPulse needs,
spelled exactly the same, capitals included. Emerald SMP has `HomesPlus`,
`ShopKeeper` and `TreeFeller`.

## Step 2 - Find where each one is published

Open the page you downloaded the plugin from. The part PluginPulse needs is in
its address:

| You downloaded it from | Address looks like | Write |
| --- | --- | --- |
| Modrinth | `modrinth.com/plugin/homesplus` | `modrinth: homesplus` |
| GitHub | `github.com/someone/ShopKeeper/releases` | `github: someone/ShopKeeper` |
| Hangar | `hangar.papermc.io/someone/TreeFeller` | `hangar: someone/TreeFeller` |
| BuiltByBit | `builtbybit.com/resources/name.12345/` | `builtbybit: 12345` |
| Jenkins | `ci.example.com/job/Name/` | `jenkins: https://ci.example.com/job/Name/` |

[Finding your update source](update-sources.md) has the details for each one,
including private GitHub repositories and BuiltByBit keys.

## Step 3 - Write them into config.yml

Open `plugins/PluginPulseCompanion/config.yml` and find `[Part 2]`. Add one
entry per plugin under `plugins:`, two spaces in:

```yaml
plugins:
  HomesPlus:
    modrinth: homesplus
    hot-reload: true
  ShopKeeper:
    github: someone/ShopKeeper
  TreeFeller:
    hangar: someone/TreeFeller
```

* The name on the left is the name from `/plugins`.
* `hot-reload: true` lets HomesPlus be updated without a restart.
  [Install without a restart](guides/hot-reload.md) explains when that is safe.
* An entry can have its own `mode:` line when one plugin should be handled
  differently from the answer you gave in the tour. `mode: off` leaves a plugin
  alone.

While you are in the file, fill in `user-agent-contact` in `[Part 1]` with your
email address or website. Modrinth asks every server that checks for updates
for a way to reach its owner:

```yaml
user-agent-contact: "owner@emerald-smp.example"
```

## Step 4 - Reload

Save the file and type:

```
/pluginpulse reload
```

PluginPulse looks for updates a few seconds later. Then type `/pluginpulse` to
see what it found:

<figure><img src=".gitbook/assets/command-list.png" alt="Chat: PluginPulse Companion: managing 3 plugin(s): HomesPlus update available 1.1 (you have 1.0), ShopKeeper update available 2.4.0 (you have 2.3.0), TreeFeller up to date (1.5.0)"><figcaption></figcaption></figure>

Two of Emerald SMP's plugins have an update waiting. If a plugin shows under
**Skipped** instead, the line says why, for example `not installed` when its
name doesn't match `/plugins`.

{% hint style="success" %}
**Only testing?** Put any plugin you already have in the list, with
`mode: check-only`. PluginPulse then only looks and never downloads anything.
{% endhint %}

Next: [When an update comes out](guides/updates.md).
