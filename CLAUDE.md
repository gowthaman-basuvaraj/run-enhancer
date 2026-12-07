# Working in this repo

Short list. The things that are easy to get wrong and expensive to notice late.

## The plan is data, and the data is hand-written

`plans/sub6-10k.plan.json` was written by a person following `docs/plan-method.md`. That is a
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

## No invented physiology

Test times, logged paces, run counts. No training-load score, no recovery percentage, no
VO2max estimate, no readiness. Everything shown must be something the user did, not something
the app guessed.

## A green JVM build proves nothing about portability

Same trap as workout-app: shared code compiled for the JVM or for Android can see `java.*`,
so a `java.time` import in `commonMain` compiles happily and then breaks iOS. Only a non-JVM
target catches it.

```bash
./gradlew :core:compileKotlinMingwX64     # linuxX64 elsewhere, iosArm64 on a Mac
```

`./gradlew build` runs it. There is deliberately **no wasmJs target on `:core`** — declaring
one adds a root-level `kotlinWasmNodeJsSetup` task whose dependencies Gradle resolves from
nodejs.org on every build, which `FAIL_ON_PROJECT_REPOS` refuses, so the build dies at
configuration time over a Node distribution nothing would run. `:ui` will need wasm for the
Compose guard; solve the repository question then. New `expect` declarations will need an
actual in `ui/src/wasmJsMain/` at that point — those stubs are empty on purpose.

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
./gradlew build          # 64 tests, the native canary, and the jar
```

Four of them are load-bearing and worth knowing by name before changing anything:

- **`PlanFixtureTest`** parses the real `plans/sub6-10k.plan.json` and asserts its gate times,
  phase count, theme order and week structure. The published plan is the fixture, so a schema
  change that breaks it fails the build.
- **`PaceCardTest`** holds the whole table from `docs/pace-card.md` as its expected output.
  Those rows were computed independently of the code and are printed on a page the user reads
  on their phone, so a disagreement means one of the two is wrong.
- **`FoldTest`** covers the awkward cases, which is all of them: a missed week, a session cut
  short, a skipped slot, a repeated week after an extension, a check-up marked invalid, a run
  logged with no slot. Read it before touching `PlanStates.of`.
- **`VocabularyTest`** scans string literals in `:core` and `:cli` for jargon. It is the
  product rule above, enforced.

Two bugs the smoke test caught that no unit test would have: a plain `log` consumed the
check-up slot in a test week (so the phase could never pass its gate), and slot *priority*
was being used as the running order, which put the check-up ahead of the easy run meant to
precede it. Drive the CLI against a scratch folder after changing the fold.

## Product

The plan is a queue, not a calendar. No streaks, no badges, no nagging, no "you're behind".
A missed week is a normal event. Two runs a week is a complete week; the third is a bonus,
and the app must never imply otherwise.
