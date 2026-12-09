# Reference screenshots

Regenerated, not taken by hand. Two commands, because there are two apps:

```bash
./tools/snapshots.sh          # 01-09, the phone, off an emulator
./gradlew :creator:snapshots  # 10-11, the plan creator, drawing itself
```

| | |
|---|---|
| `01-today.png` | The next session, its steps and resolved paces, and the rest of the week |
| `02-run.png` | The guided session, paused on its first step |
| `03-log.png` | Logging a session, distance already filled in |
| `04-plan.png` | The whole plan as phases, done and ahead |
| `05-progress.png` | Check-ups, easy pace at the same effort, runs per month |
| `06-settings.png` | The folder, the plans, the shade line |
| `07-words.png` | The foot of Settings: the vocabulary, with your own paces |
| `08-plans.png` | Running, archived, and what each verb does |
| `09-open.png` | A plan file opened from outside the app |
| `10-creator-new.png` | The plan creator: a new plan |
| `11-creator-block.png` | The plan creator: the block after a check-up |

They are committed so that a UI change shows up as a diff. That only works
because the capture is deterministic — the screen size, density and navigation
mode are pinned, the status bar is cropped off, the settings are pinned, the
device clock is pinned, and the history is generated with `steady demo
--ending`, which fixes its last day. Two runs then produce byte-identical files,
which was measured rather than assumed, so a changed image means the UI actually
changed.

**Refresh them in the same commit as the UI change that caused them to move.**

A few things are worth knowing before believing a diff.

**The device is part of the pinning and cannot be pinned by the script.** These
came off an API 35 x86_64 **default** AVD — not a Google Play image, which
refuses `adb root` and so cannot have its clock set. A different system image
has a different status bar height and rewrites every file without a pixel of the
app moving. When all eight turn up modified, suspect the device before the code.

**The PNG encoding is whatever the local ffmpeg does**, so a different ffmpeg
also rewrites all eight. Check the pixels before believing the diff:

```bash
ffmpeg -i old.png -f rawvideo -pix_fmt rgb24 - | md5sum
```

Identical hashes mean nothing moved, and the diff should be thrown away rather
than committed.

**`09-open.png` is not reached by tapping anything.** It only exists when the system hands
the app a file, so the script fires the intent itself. The URI is built against the folder
the app already holds a grant for, because adb shell cannot hand out a permission it does
not itself have: the obvious `--grant-read-uri-permission` fails with a SecurityException
from the shell's own uid. Through the granted tree the app reads it on its own authority,
which is what happens when a file manager passes one over.

**The creator takes its own pictures,** which is easier and better: a JavaFX scene can
render itself into an image without being shown to anybody, so those two files do not depend
on a window manager, a screen size, a mouse pointer, or which window was in front. The stage
is shown, because an unshown scene has no layout and snapshots as an empty rectangle, but it
is pushed off the edge of the display first so that running this does not take over the
screen you are working on.

**The script wipes the device's data folder** and seeds a generated history into
it. That is fine on the emulator it is meant for and would not be on a phone
somebody trains with.

**`02-run.png` is a paused screen, deliberately.** The run screen has a
countdown and an elapsed line, both of which start moving the moment it opens,
so pausing it afterwards freezes whatever second the tap landed in and the
picture differs on every refresh. The script sends the pause *before* the first
tick — Start and Pause go out in one adb invocation — and then checks that both
values are still at their starting state.
