# When an update comes out

This page shows what you see when one of your plugins has a new version, and
how to install it.

## Step 1 - The message

When PluginPulse finds an update, every admin who is online gets a message, and
so does every admin who joins later. The console gets one too.

<figure><img src="../.gitbook/assets/update-notice.png" alt="Chat: [HomesPlus] You are using version 1.0, latest version is 1.1. [Download Latest Version] [Download &amp; Install] [Ignore]"><figcaption></figcaption></figure>

| Button | What it does |
| --- | --- |
| **[Download Latest Version]** | Opens the plugin's download page, to read what changed |
| **[Download & Install]** | Downloads the new version in the background and gets it ready to install |
| **[Ignore]** | No more messages about this version. The next version is announced as normal |

## Step 2 - Download it

Click **[Download & Install]**, or type:

```
/pluginpulse download ShopKeeper
```

PluginPulse downloads the file, checks it against the fingerprint the author
published, and keeps a copy of the version you have now.

<figure><img src="../.gitbook/assets/download-restart.png" alt="Chat: ShopKeeper: downloading 2.4.0 in the background... downloaded 2.4.0. To finish, restart the server to apply it."><figcaption></figcaption></figure>

## Step 3 - Restart

Restart the server when it suits you. The new version is put in place while
the server starts, and `/pluginpulse` then shows it as up to date.

{% hint style="info" %}
**Don't want to wait for a restart?** A plugin with `hot-reload: true` can be
swapped while the server runs. See
[Install without a restart](hot-reload.md).
{% endhint %}

{% hint style="info" %}
**"downloaded WITHOUT checksum verification"** in the console means the
author's page publishes no fingerprint to check against (Jenkins never does).
PluginPulse refuses such a file unless the plugin's entry has
`require-hash: false`.
{% endhint %}

## Check now instead of waiting

PluginPulse looks every few hours (the tour's second question). To look right
away:

```
/pluginpulse check
```

`/pluginpulse check ShopKeeper` looks for one plugin only. `all` works in place
of a name for `check`, `download` and `restore`.

Next: [Install without a restart](hot-reload.md).
