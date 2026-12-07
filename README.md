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

**[plans/sub6-10k.plan.json](plans/sub6-10k.plan.json)** — the plan above, encoded. 48
sessions, 7 phases, 38 weeks, hand-written, which is the point: the schema has to be
writable by a person before a plan creator is allowed to exist.

### Status

**Phase A.1 is built**: `:core` (the plan model, parser, pace card, session timeline, the
fold, the gate, the stats) and `:cli` (the whole command surface). 64 tests, the native
portability canary, and two-way interop with Uncomplicated's folder, all green. No Android
app yet — that's A.2.

```bash
./gradlew build                 # tests, the canary, and cli/build/libs/steady.jar
```

### Using it

```bash
alias steady='java -jar cli/build/libs/steady.jar'

steady init ~/training                        # remember the data folder
steady plan add plans/sub6-10k.plan.json      # validate and install
steady next                                   # what to run, with the paces worked out
steady log 7.2km 52:30 --felt 3               # log it against the next session
steady test t5k 42:10                         # a check-up re-prices all 48 sessions
steady gate                                   # judge the phase; --decide advance|extend
steady status                                 # where you are, in six lines
steady summary                                # runs by month, test history, easy-pace trend
steady undo                                   # remove what the last command wrote
```

`steady help log`, `steady help test` and `steady help gate` carry the longer versions.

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

### What's next

A.2 is the Android app: `:ui` in Compose Multiplatform and `:app` over the SAF, starting with
the Next, Log and Plan screens. See [the build order](docs/app-design.md#8-build-order).
