# run-enhancer

Going from 8:25/km to under 6:00/km, and an app to run the plan.

Three things live here, in the order they're meant to be used.

## 1. The plan

**[docs/plan-sub6-10k.md](docs/plan-sub6-10k.md)** — seven phases, each nominally six weeks,
each ending in a test that decides whether you advance or repeat. Two runs a week required,
a third as a bonus, alongside 8–12 gym sessions a month. Every phase states what passing it
means before you start it.

**[docs/pace-card.md](docs/pace-card.md)** — the four training paces, derived from one test
result rather than guessed. Everything else reads from here.

**[docs/field-card.html](docs/field-card.html)** — the phone-readable version of both:
phases, gates, week grids, and a pace card that recalculates from whatever your latest
check-up was. Published at
[claude.ai/code/artifact/017249f1](https://claude.ai/code/artifact/017249f1-ee57-47ca-ab0a-2fbcac9ec748)
(private); republish the file to update it.

The headline, stated plainly because the timeline is the part most likely to disappoint:
sub-6:00/km for **5 km** lands at month 6–8. Sub-6:00/km for the full **10 km** lands at
month 8.5 on the fast path and month 10–11 realistically. At 8–12 runs a month the limiter
is weeks of consistent aerobic work, and the single biggest lever is running twelve times a
month instead of eight.

## 2. The method

**[docs/plan-method.md](docs/plan-method.md)** — how to write the next block yourself, with a
pen, in twenty minutes: the theme ladder, the session ladders, the long-run growth rule, how
much improvement to expect, and a worksheet with a worked example.

It exists for two reasons. You'll be re-planning at every gate for years, and it is also the
specification the phase-B plan creator implements — if a plan can't be written on paper, it
doesn't belong in the app.

## 3. The app

Working name **Steady**. Android first, Kotlin Multiplatform underneath, plain CSV in a folder
you choose, no account and no network — the same architecture as
[workout-app](../workout-app) (Uncomplicated), and the same folder, so a run is one row in
one place.

**[docs/app-design.md](docs/app-design.md)** — modules, ports, storage, screens, the CLI, the
phase A/B split and the build order.

**[schema/plan.schema.json](schema/plan.schema.json)** — the plan format. A goal, a pace
anchor, a session library, and phases of weeks with gates on the end. No dates and no
progress in it: a plan says what to do, the log says what happened, and where you are is
computed by folding one over the other.

**[plans/](plans/)** — five plans, all hand-written against the schema, which is the point:
it has to be writable by a person before a plan creator is allowed to exist.

| Plan | Goal | Shape |
|---|---|---|
| `sub6-10k` | 10 km under 60:00 | the plan above: 7 phases, 38 weeks, 48 sessions |
| `couch-5k` | run 5 km without stopping | walk/run intervals, three outings a week, gates on capability rather than time |
| `sub30-5k` | 5 km under 30:00 | shorter and sharper; the long run only reaches 70 minutes |
| `sub55-10k` | 10 km under 55:00 | the continuation of sub6-10k, and where two runs a week stops being enough |
| `hm-sub2` | half marathon under 2:00 | long-run driven: the gates are distances held, not times run |

Every one of them is simulated to completion at three effort levels by `DemoTest`, which
drives the real engine day by day. A plan whose gates cannot be met fails the build rather
than failing a person six months in.

### Status

**Built and running.** The engine, the Android app, the desktop jar and the CI pipeline.

```bash
./gradlew build          # 79 tests, both canaries, the debug APK and steady.jar
```

| | |
|---|---|
| `:core` | The plan model and parser, the pace card, the session timeline, the fold, the gate, the stats, and the simulator. KMP; no `java.*`, enforced by a native target. |
| `:ui` | Compose Multiplatform screens: Today, Plan, Progress, Settings, Plans, and the guided run. Six platform seams, enforced by a wasm target. |
| `:app` | The Android host: SAF folder, splash, one ViewModel. 32 MB debug APK. |
| `:cli` | `steady.jar` — the whole command surface for a laptop. |

Validated on an emulator, which found six things no unit test would have: a pink navigation
bar from Material 3's default seed, a thirteen-second first load from one SAF lookup per
file, the run screen under the status bar, a phase 0 that said "started" forever, a log
dialog that contradicted its own explanation, and a time field whose placeholder said
`52:30` on a numeric keypad that has no colon on it.

### The app

Install the debug APK (`app/build/outputs/apk/debug/app-debug.apk`), pick a folder — the
same one Uncomplicated uses, if you use it — and import a plan. Five screens:

- **Today** — whether today is a running day, and which session. Rest days are inferred
  from what you ran, never logged: run this morning and it says *Rest today — the long run
  is next*, with no countdown and nothing counting the days. *Start* walks you through the
  session with a tone and a buzz at every step change; *Just log it* records it with the
  distance already filled in.
- **Plan** — every phase with what passing it is supposed to mean, expandable to the weeks.
- **Progress** — how far through, runs against your 8–12 band, check-up times against your
  goal pace, easy pace by month, and the rate of improvement with the arithmetic shown.
- **Settings → Plans** — import, switch, archive, delete.
- **The guided run** — big current step, countdown, next step, pause and skip. Press **GPS**
  and a measured rep counts itself down, live pace shows against the target and turns red
  when it drifts, and the log is pre-filled with the distance that was measured rather than
  estimated. Off until you press it; it stops when you leave the screen; there is no
  background service and no internet permission for a fix to leave by.

### The laptop

```bash
alias steady='java -jar cli/build/libs/steady.jar'

steady init ~/training                        # remember the data folder
steady plan add plans/sub6-10k.plan.json      # validate and install
steady today                                  # is today a running day, and which one
steady next                                   # what to run, with the paces worked out
steady log 7.2km 52:30 --felt 3               # log it against the next session
steady test t5k 42:10                         # a check-up re-prices all 48 sessions
steady gate                                   # judge the phase; --decide advance|extend
steady dashboard                              # the whole picture in a screen of lines
steady share --last                           # one run, or the whole plan, as plain text
steady plan use|archive|delete <id>           # switch, put aside, or remove
steady create                                 # write a new plan, one block at a time
steady create --add-block                     # write the next block, from your last check-up
steady demo --weeks 22 --effort good          # invent a history, for trying it out
steady undo                                   # remove what the last command wrote
```

`steady help log`, `steady help test`, `steady help gate` and `steady help demo` carry the
longer versions.

### Trying it without six months of training

```bash
steady init /tmp/steady-demo
steady plan add plans/sub6-10k.plan.json
steady demo --weeks 22 --effort good
steady dashboard
```

`demo` is not random data: it folds the log it has built so far, asks the engine what is
next, logs that, and decides at each gate the way the rules say to. It is the quickest way
to see what a plan looks like in flight — and the quickest way to find out whether a plan
you have just written can be finished at all.

Everything is written into the folder as plain text: the plan as `run-plan-<id>.json`, runs
as Uncomplicated's own `cardio-YYYY-MM.csv`, and Steady's own `run-slot-*`, `run-test-*` and
`run-event-*` files. Point both apps at one folder and each reads what the other wrote.

### Checking the plan file against the schema

`steady validate plans/sub6-10k.plan.json` does this, and also checks the referential rules a
JSON Schema can't express — that every slot's session exists, that a gate's test is reachable
from a session the phase actually schedules, that exactly one test anchors the pace card. For
the pure schema check without building anything:

```bash
pip install jsonschema
python -c "
import json, io
from jsonschema import Draft202012Validator
s = json.load(io.open('schema/plan.schema.json', encoding='utf-8'))
p = json.load(io.open('plans/sub6-10k.plan.json', encoding='utf-8'))
errs = list(Draft202012Validator(s).iter_errors(p))
print(errs or 'valid')
"
```

### Rolling weeks, and what today is for

There is no calendar in the engine and never has been. A week completes when its required
slots are logged, whenever that happens, and the next one starts immediately — a fortnight
away does not push anything out of a week, because weeks have no dates to be pushed out of.

On top of that, `steady today` and the optional notification answer the only question worth
asking in the morning:

```
Rest today
  You have run today. Two 8-minute steady blocks is next.
  Phase 2 of 6, week 1
  due from 2027-03-14
```

Rest is inferred — you ran today, or you ran yesterday on a plan asking for three a week, or
the next one is hard and the last hard one was inside 48 hours — so the only thing you ever
tell this app is that you ran. If an easy run is still owed in the week, that is offered
instead of a rest day.

And a session that is due stays due. Away for a fortnight, unwell for a week: the same
words, the same session, and nothing anywhere counting the days. There is a test asserting
the advice is identical at day 2 and day 30, and another asserting the words "behind",
"overdue", "missed" and "streak" never appear in it.

On the phone the same answer can sit in the notification shade: ongoing, silent, no
timestamp, updated when the app closes and once a day at about four in the morning — the
only time it can go stale by itself.

### The five words

Everything any of these plans asks for is one of **walk, easy, steady, fast** or **all out**,
plus a **pickup** — twenty seconds quick and relaxed. There is no other vocabulary anywhere
in the app, and Settings has the whole table: what each effort feels like, what it is for,
and your own pace beside it, worked out from your last check-up.

```
Easy  10:09-10:54 /km
  Full sentences, comfortably. If you cannot talk, you are not running easy.
  Four runs in five. This is the engine, and running it too fast is the commonest
  reason a runner stops improving.
```

It comes out of the plan file rather than being compiled into the app, so a plan that uses a
word slightly differently says so itself. On the laptop it is `steady paces --why`.

### Telling somebody

Text, not a picture — it pastes into a message, stays readable at any size, and can be
searched a year later. A completed session on **Today** has a *Share* button; **Progress**
has *Share progress*; on the laptop it is `steady share`, printed, so the shell can take it
anywhere.

```
Long easy run, 70 minutes
7 Dec 2026 - 8.6 km in 1:03:40, 7:24/km

Phase 4 of 6 - Make 6:00 per kilometre normal, week 4
Run 10 km in under 60:00 - an average of 6:00 per kilometre.
```

The whole plan is the same, longer: the shape of it, every check-up with what it took off
the last, and what your easy pace has done at the same effort — which is the number that
moves first and the one worth showing somebody who asks whether any of this is working.

There is no app name in any of it and no link. Somebody sharing a run is telling a friend
what they did, not forwarding an advertisement, and there is a test that keeps it that way.

### Writing your own plan

`steady create` is [the paper method](docs/plan-method.md) with the arithmetic done for you.
Six questions, then it shows you the whole block — every week, the gate, and the paces that
fall out of your check-up — and asks once before writing anything.

```bash
steady create --id sub30-5k --name "Five under thirty"     --goal-distance 5k --goal-pace 6:00 --test 35:00 --runs 3 --long-run 45
```

A block, not a plan: it writes the measuring phase and the first six weeks, and
`steady create --add-block` is what you run at a gate, priced from the check-up you have
just logged. It takes the next theme off the ladder automatically, because the order *is*
the plan.

Generated plans are held to the same standard as hand-written ones: `PlanBuilderTest` checks
that each one validates, that its reset weeks are in the right place, that no gate promises
more than the method allows, and — the test with teeth — that the simulator can finish it at
every effort level. A generated 10K plan comes out at 7 phases, 38 weeks and 46 sessions:
the same shape as the one written by hand.

### Continuous integration

[`Jenkinsfile`](Jenkinsfile) — the same self-provisioning pipeline as workout-tracking, so
the two share an agent tool cache. It runs the tests, both portability canaries, the debug
APK and the jar, and then validates every published plan *with the jar it just built*, which
is the only step that would catch a packaging mistake such as a serializer R8 could not see.

Job: [steady-android-app](https://jenkins.e-waybill.in/job/steady-android-app/).

### What's next

- **B.2 — the plan creator as a screen.** The CLI version has proved which questions are the
  right ones; the phone version is the same six, one per screen.

See [the build order](docs/app-design.md#8-build-order).
