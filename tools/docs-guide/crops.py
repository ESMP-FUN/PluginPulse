"""Cuts the full grabs (1280x800, GUI scale 2) into the pictures the docs use.
  python3 tools/docs-guide/crops.py RAW_FOLDER
RAW_FOLDER holds the full grabs named as in SHOTS.md; the results go to gitbook/.gitbook/assets/."""
import os, sys
from PIL import Image

STEP = (200, 0, 1080, 690)
CHAT = 664
CROPS = {
    # name: (raw grab, box)
    'setup-reminder.png': ('01-join', (0, 628, CHAT, 722)),
    'tour-default-mode.png': ('02-tour1', STEP),
    'tour-check-interval.png': ('03-tour2', STEP),
    'tour-hold.png': ('04-tour3', STEP),
    'tour-finish.png': ('06-finish', (200, 0, 1080, 800)),
    'tour-chat.png': ('07-chat-tour', (0, 498, CHAT, 722)),
    'update-notice.png': ('08-list', (0, 558, CHAT, 648)),
    'command-list.png': ('08-list', (0, 648, CHAT, 722)),
    'download-install-now.png': ('09-download', (0, 648, CHAT, 722)),
    'hot-reload-done.png': ('10-hot-reload', (0, 612, CHAT, 722)),
    'download-restart.png': ('11-download-restart', (0, 630, CHAT, 722)),
    'restore.png': ('12-restore', (0, 666, CHAT, 722)),
    'held-release.png': ('13-held', (0, 630, CHAT, 722)),
}

raw = sys.argv[1]
out = os.path.join(os.path.dirname(__file__), '..', '..', 'gitbook', '.gitbook', 'assets')
os.makedirs(out, exist_ok=True)
for name, (src, box) in CROPS.items():
    im = Image.open(os.path.join(raw, src + '.png')).convert('RGB')
    im.crop(box).save(os.path.join(out, name))
    print(name)
