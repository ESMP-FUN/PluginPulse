# Let new releases settle

If you answered **Turn on** to the tour's third question, PluginPulse leaves a
brand-new release alone until it has been out for a while. A broken release is
usually followed by a fix within hours, and this way the fix comes first.

## What you see

Nothing is announced or downloaded while a release waits. `/pluginpulse` and
`/pluginpulse check` tell you about it:

<figure><img src="../.gitbook/assets/held-release.png" alt="Chat: TreeFeller: version 1.6.0 is out (you have 1.5.0), but it is brand new. It will be offered in about 16 hours."><figcaption></figcaption></figure>

TreeFeller 1.6.0 came out two hours ago, so with Emerald SMP's 18 hours it is
offered in about 16 hours. The clock starts when the author published it, not
when your server first saw it.

## Install it now anyway

You are never locked out. Typing the download yourself installs it straight
away:

```
/pluginpulse download TreeFeller
```

## Change the wait

Run `/pluginpulse setup` again, or change these two lines in `config.yml`:

```yaml
hold-new-updates: true
hold-new-updates-hours: 18
```

One plugin can wait longer or not at all with its own lines in its entry:

```yaml
  ShopKeeper:
    github: someone/ShopKeeper
    hold-new-updates: false
```

That is the whole tutorial for a regular server.

Next: [On a Velocity proxy](velocity.md), if you run one, or
[Commands & permissions](../reference/commands.md).
