# Commands & permissions

## Server commands

The command is `/pluginpulse`, also `/ppc` or `/pulse`. Where a plugin name is
asked for, `all` works too, and is the same as leaving the name out.

| Command | What it does |
| --- | --- |
| `/pluginpulse` | Lists every plugin it looks after and whether an update is out |
| `/pluginpulse check [plugin]` | Looks for updates now |
| `/pluginpulse download [plugin]` | Downloads an update and gets it ready for the next restart |
| `/pluginpulse apply [plugin]` | Installs a downloaded update without a restart, for a plugin with `hot-reload: true` |
| `/pluginpulse restore [plugin]` | Gets the version from before the last update ready for the next restart |
| `/pluginpulse ignore <plugin> <version>` | No more messages about that version |
| `/pluginpulse unignore <plugin> <version>` | Takes a version off the ignore list |
| `/pluginpulse reload` | Reads `config.yml` and `messages.yml` again |
| `/pluginpulse setup` | Opens the setup tour; `/pluginpulse setup continue` carries on after a Pause |

## Proxy commands

`/pulseproxy`, also `/ppp`, with the same actions except `apply` and `setup`.

## Permissions

| Permission | Who has it | Lets them |
| --- | --- | --- |
| `pluginpulse.admin` | Operators | Use the command and get the update messages |
| `pluginpulse.setup` | Operators, and anyone with `pluginpulse.admin` | Run the setup tour and get its reminder |

On a proxy there are no operators; give `pluginpulse.admin` with a permissions
plugin.
