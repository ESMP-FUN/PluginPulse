# Docs pictures

Taken on Paper 26.3-258 with the hidden test client (1280x800, GUI scale 2,
render distance 2, max FPS 15), on the profile `install.sh` builds
(`test-servers/profiles/pluginpulse-docs-26.3`, example server "Emerald SMP").
Raw grabs go to the profile's `grabs/`; `crops.py` cuts them into
`gitbook/.gitbook/assets/`. Run `oxipng -o 4` on the results.

Before starting: `./gradlew --stop`, no other client or test server running,
the pretend build server on port 8765 running (see install.sh). The test player
must be op (`op BSTester` in the console, then reconnect: ops.json needs the
offline id).

| Raw grab | How | Pictures |
| --- | --- | --- |
| 01-join | Fresh plugin folder, join as op, wait 2 s, open chat | setup-reminder |
| 02-tour1 | `/pluginpulse setup` | tour-default-mode |
| 03-tour2 | Click Tell me | tour-check-interval |
| 04-tour3 | Click Every 6 hours | tour-hold |
| 05-tour4 | Click Turn on (not used) | |
| 06-finish | Click 18 hours | tour-finish |
| 07-chat-tour | Done, F3+D, `/pluginpulse setup skip 2`, open chat | tour-chat |
| 08-list | Copy config-example.yml in, `/pluginpulse reload`, wait 15 s, `/pluginpulse`, open chat | update-notice, command-list |
| 09-download | Click HomesPlus [Download & Install], open chat | download-install-now |
| 10-hot-reload | Click [Install Now], F3+D, `/homesplus`, `/pluginpulse`, open chat | hot-reload-done |
| 11-download-restart | F3+D, `/pluginpulse download ShopKeeper`, open chat | download-restart |
| 12-restore | F3+D, `/pluginpulse restore HomesPlus`, open chat | restore |
| 13-held | Publish TreeFeller 1.6.0 two hours old in fake-ci, `hold-new-updates: true`, reload, wait 15 s, F3+D, `/pluginpulse check TreeFeller`, open chat | held-release |

The Velocity page uses console text, written from the plugin's own messages.
