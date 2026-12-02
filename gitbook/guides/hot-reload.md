# Install without a restart

A plugin with `hot-reload: true` in its entry can be updated while the server
keeps running. HomesPlus on Emerald SMP has it.

## Step 1 - Download it

Download the update as on the last page. For a plugin that can be swapped, the
message after the download has an **[Install Now]** button:

<figure><img src="../.gitbook/assets/download-install-now.png" alt="Chat: HomesPlus: downloaded 1.1. [HomesPlus] Update 1.1 downloaded. [Install Now]"><figcaption></figcaption></figure>

## Step 2 - Install it

Click **[Install Now]**, or type:

```
/pluginpulse apply HomesPlus
```

PluginPulse switches the old version off, puts the new file in place and
switches the new version on. Its commands work straight away:

<figure><img src="../.gitbook/assets/hot-reload-done.png" alt="Chat: [HomesPlus] Version 1.1 is running. /pluginpulse shows HomesPlus with you have 1.1"><figcaption></figcaption></figure>

If the new version fails to start, PluginPulse puts the old one back and says
so in the console.

## When it is refused

PluginPulse only swaps a plugin when that is safe. It refuses, and the update
waits for the next restart instead, when:

* the server runs **Folia**;
* **another plugin depends on this one**, so switching it off would break that
  plugin too;
* the plugin carries its **own database driver** (such as SQLite), which can't
  be loaded twice.

The message says which one applied. Restarting the server always works.

{% hint style="warning" %}
Swapping a plugin while the server runs is never quite as clean as a restart.
Keep `hot-reload` for small plugins you trust, and restart now and then.
{% endhint %}

{% hint style="info" %}
**On Paper 1.21.1**, a swapped plugin's commands can keep answering "plugin is
disabled" until the next restart. Paper 1.21.11 and newer don't have this
problem.
{% endhint %}

Next: [Undo a bad update](undo.md).
