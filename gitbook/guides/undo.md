# Undo a bad update

Every time PluginPulse installs an update, it keeps a copy of the version you
had before. One command puts it back.

## Step 1 - Ask for the old version

```
/pluginpulse restore HomesPlus
```

<figure><img src="../.gitbook/assets/restore.png" alt="Chat: HomesPlus: the previous version is ready. Restart the server to go back to it."><figcaption></figcaption></figure>

## Step 2 - Restart

Restart the server. The old version is back.

## Step 3 - Stop the bad version coming back

The next check would offer the broken version again. Tell PluginPulse to leave
it alone:

```
/pluginpulse ignore HomesPlus 1.1
```

The next version after it is announced as normal. `/pluginpulse unignore
HomesPlus 1.1` takes it off the list again.

{% hint style="info" %}
The copies are in `plugins/<plugin name>/pluginpulse/backups/`. The newest
three are kept and older ones are deleted by themselves.
{% endhint %}

Next: [Let new releases settle](waiting.md).
