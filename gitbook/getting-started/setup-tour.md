# Run the setup tour

The tour asks five questions about how updates are handled, in plain words.
Every answer is saved straight away. About a minute.

## Step 1 - Open the tour

Click **[Start the setup]** in the reminder, or type:

```
/pluginpulse setup
```

The first question asks which language in-game messages should use (`en`,
`pt_BR`, `es`, `de`, `ru`, `pl`, or **Player's language** to match each
player's Minecraft language). Changing it updates the rest of the tour straight
away. After that, the next question opens in a window:

<figure><img src="../.gitbook/assets/tour-default-mode.png" alt="PluginPulse setup (1/4): What to do when an update comes out, with Tell me, Download by itself, Only when I ask, Skip, Pause and Stop"><figcaption></figcaption></figure>

* **The top line** says where you are, here question 2 of 5 (after the
  language question).
* **The yellow line** is the question, with what each answer does underneath.
* **Right now** shows the setting as it is.
* **The blue answers**, or **Turn on** and **Turn off**, save your answer and
  go to the next question.
* **Skip** goes on and keeps the setting as it is. **Back** goes to the
  question before.
* **Pause** closes the window; `/pluginpulse setup continue` carries on from
  the same question later. **Stop** ends the tour.

## Step 2 - What to do when an update comes out

| Answer | What happens |
| --- | --- |
| **Tell me** (the default) | Admins get a message when they join and in the console, with a button to download and install it. Nothing is downloaded until someone clicks |
| **Download by itself** | Every update is downloaded as soon as it is found and installed at the next restart |
| **Only when I ask** | Nothing is said. Only `/pluginpulse` shows what is new |

Emerald SMP clicks **Tell me**. This is the choice for every plugin you add.
You can still give one plugin its own choice later.

## Step 3 - How often to look

<figure><img src="../.gitbook/assets/tour-check-interval.png" alt="PluginPulse setup (2/4): How often to look for updates, from Every hour to Once a day"><figcaption></figcaption></figure>

Emerald SMP clicks **Every 6 hours**, which suits most servers.

## Step 4 - Let brand-new releases settle

<figure><img src="../.gitbook/assets/tour-hold.png" alt="PluginPulse setup (3/4): Let brand-new releases settle first, with Turn on and Turn off"><figcaption></figcaption></figure>

Sometimes an update turns out to be broken and its author puts out a fix a few
hours later. **Turn on** leaves every new release alone for a while, so the fix
usually comes first. Question 4 asks how long. Emerald SMP turns it on and
picks **18 hours**. [Let new releases settle](../guides/waiting.md) shows what
it looks like.

## Step 5 - Finish

<figure><img src="../.gitbook/assets/tour-finish.png" alt="Setup complete: your answers are saved in config.yml. Last step: list the plugins to keep up to date"><figcaption></figcaption></figure>

Your answers are already in `config.yml` and working, no restart needed. Run
`/pluginpulse setup` again at any time to change one.

{% hint style="info" %}
**On Spigot, or Paper 1.21.6 and older,** the tour shows in chat instead of a
window, with the same questions and clickable answers:

<figure><img src="../.gitbook/assets/tour-chat.png" alt="The same question in chat: PluginPulse setup (3/4), with [Turn on] [Turn off] and [Back] [Skip] [Pause] [Stop]"><figcaption></figcaption></figure>

On Spigot the answers can't be clicked, so each one is shown with the command
to type.
{% endhint %}

Next: [Add your plugins](../companion-plugin.md).
