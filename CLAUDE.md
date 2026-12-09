# Working in this repo

Short list. The things that are easy to get wrong and expensive to notice late.

## The plan creator is not on the phone

`:creator` is a JavaFX window run from a desk; `steady create` is the same thing on a
terminal; a web page may be the same thing again. The phone executes plans and does not
write them, and that is a decision rather than a backlog item: the only thing a creator on
the phone would buy is the ability to redesign six months of training on a bus.

Which is why the questions, the validation and the preview live in `Creator` in `:core` and
not in the window. `:creator` is a form, a preview pane and a file dialog — exactly the part
a web version would replace. If you find yourself putting a rule about training, or about
what a usable answer is, into the JavaFX file, it belongs one module down.

All three front ends render the preview with `Creator.describe`. A creator whose preview
disagrees with what it writes is worse than one with no preview, and that is not theoretical:
the preview priced its paces from the plan's fallback check-up, so on a plan six blocks old
it showed paces from the guess it started life with. `PaceCards.forAnchor` exists for this.

## The creator may only write plans a person could have

`PlanBuilder` is a transcription of `docs/plan-method.md`, not a coach. If it ever emits
something the method does not describe, or something the schema cannot express plainly, the
JSON has stopped being the contract and the creator has started being the product.

`PlanBuilderTest` holds it to the same bar as the hand-written plans: validates, resets in
week four, gates that promise no more than the table allows, and a simulator that can finish
it. Two bugs came out of writing it, both invisible to the Kotlin validator and both caught
by the published schema:

- a generated test id of `t5 km`, which has a space in it. The validator now enforces the
  schema's slug pattern, so the two cannot disagree about ids again.
- `"steps": []` on every leaf step, because the serializer wrote defaults. Kotlin read it
  back happily; the schema rejected 184 things about it. `encodeDefaults` is off, and
  `a rendered plan carries no empty step lists` is the guard.

The Kotlin validator still cannot see everything the schema can — an empty array that parses
back to an empty list is invisible to it. After changing anything that writes a plan file,
check one against the real schema:

```bash
pip install jsonschema
python -c "import json,io;from jsonschema import Draft202012Validator as V;print(list(V(json.load(io.open('schema/plan.schema.json',encoding='utf-8'))).iter_errors(json.load(io.open('plans/sub6-10k.steadyplan',encoding='utf-8')))) or 'valid')"
```

## A plan is a file type, and three places have to agree about it

`.steadyplan`, media type `application/vnd.steadyrun.plan+json`, contents unchanged JSON.
The strings live in `PlanFile` in `:core`; the Android manifest's intent filters and the
file picker's accepted types have to match them, and the manifest cannot import Kotlin.
`PlanFileTest` reads the manifest and fails when they drift. Without it the failure is
silent and remote: an extension edited in one place, every build still green, and a plan
that stops opening on somebody's phone months later.

Four things about matching a file by name on Android, every one of them learnt by watching
an intent resolve nothing on a device:

- `pathAdvancedPattern` looks modern and is a trap. Its `*` is greedy and never gives
  anything back, so a leading `.*` swallows the path and matches nothing, silently.
- `pathPattern`'s `.*` stops at the first occurrence of the character after it. One pattern
  reaches one dot, hence the ladder. `pathSuffix` says what is meant and needs API 31.
- The backslashes are doubled because aapt2 reads escape sequences before the matcher does.
- **`--` inside an XML comment stops the manifest parsing**, and the merger says only "Error
  parsing". Every build after that installs the previous APK, so correct code tests as
  broken. This is the second time it has happened in this repo.

Opening a plan asks rather than acts, and *Just add it* must stay: adding a plan and running
one are different decisions.

## The plan is data, and the data is hand-written

`plans/sub6-10k.steadyplan` was written by a person following `docs/plan-method.md`. That is a
constraint on the schema, not an accident: if a change to `schema/plan.schema.json` makes the
format awkward to write by hand, the change is wrong. The phase-B plan creator is a
transcription tool for the paper method — the moment it can emit a plan a person couldn't
have written, the JSON has stopped being the contract.

Four documents have to agree, and nothing but a test will keep them agreeing:

- `docs/pace-card.md`'s table is the expected output of `PaceCard`.
- `docs/plan-sub6-10k.md`'s gate times are the `maxSec` values in the plan file.
- `docs/plan-method.md` §3's session ladders are what `steady create` reads.
- `docs/field-card.html` is the published, phone-readable subset of the first two — it
  duplicates the gate times, the week grids and the pace table, and it is the one most likely
  to drift because nothing imports it. Republish it when the plan changes.

Change one, change all four, and run the validator.

## State is computed, never stored

`state = fold(plan, log, decisions)`. There is no "current week" field anywhere. Before adding
one — and you will want to, the first time the fold is slow or awkward — read
`docs/app-design.md` §1: the absence of that field is what makes a missed month, a second
device and an edited history all work without a sync protocol.

The only things written besides runs are *decisions* (`run-event-*.csv`), because a gate
outcome is a choice rather than a derivation. Never extend a phase silently.

## No jargon in user-visible strings

The whole vocabulary is walk, easy, steady, fast, all out, and pickup. "Interval", "tempo",
"threshold", "fartlek", "VO2max", "zone 2", "LT1" and friends never reach the screen. This is
the product, not a style preference — the user left a couch-to-10K app and should not need a
running forum to read this one.

`VocabularyTest` enforces it. If you need a new word, argue for it there first.

Five words only works if the plan defines them, so every zone carries a `breathTest`
and a `purpose`, and Settings and `steady paces --why` render both. The definitions
live in the plan file rather than the app because a plan is allowed to use a word
slightly differently — and because a sentence compiled into the app could not be
corrected by whoever wrote the plan. `VocabularyTest` fails a published plan with a
zone that does not explain itself, and `PlanBuilderTest` holds the creator to it too.

## No invented physiology

Test times, logged paces, run counts. No training-load score, no recovery percentage, no
VO2max estimate, no readiness. Everything shown must be something the user did, not something
the app guessed.

## A green JVM build proves nothing about portability

Same trap as workout-app: shared code compiled for the JVM or for Android can see `java.*`,
and `:ui` compiled for Android can see `android.*` as well. A `java.time` import in
`commonMain` or a `Toast` in a shared screen compiles happily and then breaks iOS. Only the
non-JVM targets catch it.

```bash
./gradlew :core:compileKotlinMingwX64 :ui:compileKotlinWasmJs
```

`./gradlew build` runs both; CI runs `linuxX64` instead of `mingwX64` because the native
target follows the host. New `expect` declarations need an actual in `ui/src/wasmJsMain/`
too — those stubs are empty on purpose, and the canary will not link without them.

Both wasm targets are declared as bare `wasmJs()`, with no `browser()` or `nodejs()`. Adding
either creates test tasks that want a Node distribution, Yarn and a headless browser, none
of which exist on these agents and none of which would run a single test; `./gradlew build`
then dies at configuration time over a download nothing needs. `settings.gradle.kts` still
declares the nodejs.org repository, because the plugin resolves a toolchain regardless and
`PREFER_SETTINGS` means its own declaration is ignored.

## The folder is shared with Uncomplicated

Runs live in that app's `cardio-YYYY-MM.csv`, with its header. Steady's own files are
`run-*`-prefixed. Two apps appending to one file means the `appendAligned` discipline from
`workout-app/core/.../CsvFormat.kt` is mandatory, not optional — without it a column added by
one app shifts every value written by the other, and nothing complains because columns are
addressed by name on the way in.

Never rewrite a `cardio-*` month from here. Append link rows; leave the cardio rows alone.

## Platform code implements a port; it does not own logic

The ports are listed in `docs/app-design.md` §2. If you are about to put a rule in `SafStore`
or the CLI's file store, it belongs in the shared CSV layer in `:core` instead.

## The tests are the specification

```bash
./gradlew build          # 79 tests, both canaries, the APK and the jar
```

Five of them are load-bearing and worth knowing by name before changing anything:

- **`PlanFixtureTest`** parses the real `plans/sub6-10k.steadyplan` and asserts its gate times,
  phase count, theme order and week structure. The published plan is the fixture, so a schema
  change that breaks it fails the build.
- **`PaceCardTest`** holds the whole table from `docs/pace-card.md` as its expected output.
  Those rows were computed independently of the code and are printed on a page the user reads
  on their phone, so a disagreement means one of the two is wrong.
- **`FoldTest`** covers the awkward cases, which is all of them: a missed week, a session cut
  short, a skipped slot, a repeated week after an extension, a check-up marked invalid, a run
  logged with no slot. Read it before touching `PlanStates.of`.
- **`DemoTest`** simulates every published plan to completion at three effort levels. The
  simulation drives the real engine day by day, so a plan whose gates cannot be met fails the
  build instead of failing a person six months in. It is the strongest test here.
- **`VocabularyTest`** scans string literals in `:core`, `:ui` and `:cli` for jargon. It is
  the product rule above, enforced.

**Drive it after changing the fold.** Unit tests did not catch any of these:

| Found by | Bug |
|---|---|
| CLI smoke test | a plain `log` consumed the check-up slot, so the phase could never pass its own gate |
| CLI smoke test | slot *priority* used as the running order, putting the check-up before the easy run meant to precede it |
| emulator | the navigation bar came out pink — Material 3 derives the surface-container roles from a purple seed unless you set them |
| emulator | thirteen seconds to first screen: one SAF directory query per file read |
| emulator | the run screen drew under the status bar; it sits outside the `Scaffold`, so it needs its own insets |
| emulator | the time field's placeholder said `52:30` on a numeric keypad that has no colon |
| emulator | phase 0 showed "started" forever — it has no gate, so it never gets an advance event |
| lint | `:ui` used the vibrator and the GPS without declaring either permission. A library declares what its own code needs. |
| re-reading | `override val state get() = state` in the tracker resolves to the object's own property and recurses forever. It compiles. |

```bash
./gradlew :cli:jar && java -jar cli/build/libs/steady.jar --dir /tmp/x demo --weeks 22
./gradlew :app:assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## The screenshots are part of the UI change

`docs/screenshots/` holds one picture per screen, committed, and `tools/snapshots.sh`
regenerates them. **Refresh them in the same commit as the UI change that moved them.** A
diff on a picture is the only review a layout ever gets here; left stale, the folder becomes
a gallery of how the app used to look, which is worse than having none.

The capture is deterministic — screen size, density, navigation mode, settings and the
device clock all pinned, the status bar cropped off, and the history generated by
`steady demo --ending`, which fixes its last day. Two consecutive runs produce byte-identical
files; that was measured, and it is what makes a diff mean something.

Three things it depends on, in order of how confusing they are when they break:

- **An API 35 x86_64 `default` AVD.** Not a Play image: pinning the clock needs `adb root`,
  which a Play image refuses. A different image changes the status bar height and rewrites
  all eight files without a pixel of the app moving.
- **Scrolled screens are only ever scrolled to an end of the list.** A fling rests a few
  pixels differently depending on its velocity, so "drag about this far" is not reproducible.
  That is why the vocabulary card sits at the foot of Settings.
- **The run screen is paused before its first tick**, with Start and Pause sent in one adb
  invocation. Pausing it afterwards freezes whatever second the tap landed in.

## Archive is reversible; delete is not

Three verbs on a plan, and the difference between them is the whole of `PlansScreen`:

- **use** — make it the current one. Writes an install event.
- **archive** — put it aside. Writes a retire event. The file, the runs, the check-ups and
  the decisions all stay, and `plan use` brings it back.
- **delete** — remove the plan file and every row Steady recorded about it, and *keep the
  runs*. The runs happened; the plan did not. Irreversible, asked twice, and the dialog
  offers archiving instead because that is almost always what somebody wants.

A plan's standing is the last thing said about it — install or retire, latest wins. That one
rule covers archiving, restoring and switching, which is why there is no "active" column
anywhere and no fourth event kind.

## Demo data is real data, generated honestly

`Demo.history` does not fabricate rows. It folds, asks the engine what is next, logs that,
and decides at each gate by the plan's own rules. Keep it that way: the moment it starts
writing plausible-looking rows directly, it stops being a test of anything and starts being
a way to put wrong data in front of yourself.

It refuses to run over a folder that already has real sessions logged, because invented
history mixed into a real one cannot be told apart afterwards.

## GPS claims only what it measured

`Track` in `:core` decides which fixes to believe; the Android layer only subscribes and
hands them over. Keep it that way — none of that judgement is Android, and all of it is
testable without a device.

Three rules, and each is there because of a specific way GPS lies: drop a fix worse than
25 m, drop a step implying over 7 m/s, and average live pace over the last 200 m rather than
the last fix. Loosen any of them and the app starts inventing distance, which is the one
thing a training log must never do.

Off until pressed, stopped when the screen goes. No foreground service, no notification, and
no `INTERNET` permission for a fix to leave by.

## The rest day is not a setting

One clear day between runs on a plan asking for three a week or fewer, and 48 hours between
hard efforts. Both come from the plans' own notes and both stay.

Nobody will ask for this to be loosened on a day they feel tired. The request will come on a
day they feel strong, which is the state that makes the judgement least reliable and exactly
the state the rule exists for. Adaptation happens on the rest day; a skipped one buys a
single session and can cost a season.

Keep it advice rather than a lock -- the session underneath stays startable, and the app
says its piece once and stops talking. But do not add a toggle, do not make it depend on how
the last run felt, and do not let a plan file override it downwards.

## Nothing counts the days

`Advisor` answers "is today a running day", and the hard rule is that its answer must not
change because time passed. A session due on Tuesday reads identically on the Tuesday a
month later: same headline, same detail, no countdown, no tally.

`AdvisorTest` enforces both halves — the advice must be byte-identical at day 2 and day 30,
and the words "behind", "overdue", "missed", "late", "streak" and "days since" must appear
nowhere in it. Before adding anything to that string, read those two tests.

Rest is inferred, never logged. The only thing anyone tells this app is that they ran. If
you ever find yourself adding a "log a rest day" action, the design has gone wrong.

## Shared text carries no advertisement

`Share` builds text somebody else reads. It must contain no app name, no link and no
footer. The day one appears, somebody's message to a friend has quietly become a
referral, and whoever added it will have thought it was harmless.

`ShareTest` bans URLs, store phrases, and a last line that is the app's name and nothing
else. It cannot ban the word "Steady" outright — that is also an effort and a phase
name — so the test checks the shape of a signature rather than the word. The same
test also holds the tone: no adjective, no grade, nothing counting days.

## Product

The plan is a queue, not a calendar. No streaks, no badges, no nagging, no "you're behind".
A missed week is a normal event. Two runs a week is a complete week; the third is a bonus,
and the app must never imply otherwise.
