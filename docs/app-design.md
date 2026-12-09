# The app

Working name: **Steady** — one word, it's the effort the whole plan is built around, and it's
the honest description of the product. (The repo stays `run-enhancer`; the name is cheap to
change while there's no icon and no listing.)

Android first, Kotlin Multiplatform underneath, so that an iOS app later is a UI job rather
than a rewrite. Same architecture as Uncomplicated: a shared `:core` that platforms are not
allowed to leak into, a Compose Multiplatform `:ui`, a thin `:app`, and a fat-jar `:cli` for
the laptop.

## What it does, and what it refuses to do

**Does:** takes a plan file, tells you what to run next, talks you through the session,
records what you did, and tells you at the end of each phase whether you passed the gate.

**Refuses:**

- No accounts, no network permission, no cloud. The data is files in a folder you choose.
- No plan-creator UI on the phone, in any phase. Plans arrive as files.
- No streaks, no badges, no "you're falling behind". The plan is a queue, not a calendar;
  missing a week is a normal event, not a failure state.
- No made-up physiology. No VO2max estimate, no "training load" score, no recovery
  percentage. Three numbers are honest — your test times, your logged paces, your run count
  — and they're the three it shows.
- **No jargon in the interface.** The five words from the plan (walk, easy, steady, fast, all
  out) plus "pickup" are the entire vocabulary. "Interval", "tempo", "threshold", "fartlek",
  "VO2max", "zone 2" never appear in a string the user can see. This is enforced by a test
  (see §8), because product rules that aren't tests don't survive six months.

## 1. The one design decision everything follows from

> **A plan says what to do. The log says what happened. Where you are is computed, never
> stored.**

`state = fold(plan, log, decisions)`

The app holds no "current week" pointer. It walks the plan's week queue, consumes logged
runs against it, and arrives at where you are. This is not architectural purity for its own
sake — it buys four things that each would otherwise be a bug report:

- **A missed month doesn't corrupt anything.** There's no cursor to be stale. Come back after
  six weeks and you're still on the week you hadn't finished.
- **Two devices can't disagree.** The fold is deterministic over an append-only log, so the
  phone and the laptop reach the same answer from the same folder without a sync protocol.
- **Editing history just works.** Fix a wrong distance from three weeks ago and everything
  downstream — the pace card, the gate verdict, the position in the plan — recomputes.
- **The plan file stays clean.** It's a document, not a database. You can hand someone your
  plan without handing them your training diary.

The one thing the fold can't derive is a *decision*: "the gate said you missed by 1.8%, do
you advance or repeat?" Those are appended to the log as events (§3), which keeps the fold
pure and keeps the decision visible rather than silent.

## 2. Modules

```
:core   KMP. Models, the plan parser, the pace card, the session timeline, the fold, the
        gate, the stats, the dashboard, the simulator, the CSV format, and AppModel.
        No android.*, no androidx.*, no java.*. Targets: jvm, wasmJs, and one native
        canary (mingwX64, linuxX64 or iosArm64 by host).
:ui     Compose Multiplatform screens. Six platform seams in Platform.kt as expect/actual.
        Targets: android, wasmJs.
:app    Android host: MainActivity, AppViewModel, SafStore, SharedPrefsStore, the icon.
:cli    JVM fat jar: steady.jar. Depends on :core only — never on :ui.
```

Dependencies in `:core`: `kotlinx-datetime`, `kotlinx-coroutines-core`,
`kotlinx-serialization-json`. The last one is new relative to Uncomplicated and is the
reason `:core` can parse a plan on every platform without a second parser.

**The canary is not optional.** `:core:compileKotlinMingwX64` (or `linuxX64`, or `iosArm64`
on a Mac) is what stops a `java.time` import compiling happily on the JVM and breaking iOS.
`./gradlew build` runs it. This is the lesson Uncomplicated already paid for — eight platform
leaks that `assembleDebug` was perfectly happy with.

Both wasm targets are bare `wasmJs()`. Adding `browser()` or `nodejs()` creates test tasks
that want a Node distribution, Yarn and a headless browser — none of which exist on these
agents, none of which would run a single test, and all of which make `./gradlew build` fail
at configuration time over a download nothing needs. `settings.gradle.kts` still declares
the nodejs.org repository under `PREFER_SETTINGS`, because the Kotlin plugin resolves a
toolchain regardless and its own declaration is ignored under that mode.

**Platform code implements a port; it does not own logic.** The ports are:

| Port | In | Android | CLI / wasm |
|---|---|---|---|
| `DocumentStore` | `:core` | SAF tree | `java.io.File` |
| `KeyValueStore` | `:core` | SharedPreferences | a dotfile in `$HOME` |
| `rememberToaster` | `:ui` | `Toast` | no-op |
| `rememberSharer` | `:ui` | `ACTION_SEND` | no-op |
| `rememberFolderPicker` | `:ui` | `OpenDocumentTree` | no-op |
| `rememberPlanPicker` | `:ui` | `OpenDocument`, read as text | no-op |
| `rememberCues` | `:ui` | tone + vibrator | no-op, and says so |
| `KeepAwake` / `BackHandler` | `:ui` | window flag, `BackHandler` | no-op |
| `rememberTracker` | `:ui` | `LocationManager`, GPS provider | no-op, `available = false` |

`Cues` is deliberately a tone and a buzz rather than speech. Text-to-speech means an engine
that may not be installed, a language that may not match, a two-second initialisation and a
voice talking over a podcast — for information a double beep already carries.

If you're about to add a rule to `SafStore`, it belongs in the shared CSV layer instead.

## 3. The folder

One folder, plain text, syncable, and **deliberately the same folder Uncomplicated uses** —
your runs are already cardio rows there, and duplicating them into a second store would mean
two sources of truth for the same run.

| File | What |
|---|---|
| `run-plan-<id>.json` | The installed plan, exactly as authored. Never written back to. |
| `cardio-YYYY-MM.csv` | **Uncomplicated's existing file and header.** Runs live here. |
| `run-slot-YYYY-MM.csv` | The link table: which cardio row satisfied which slot of which week. |
| `run-test-YYYY-MM.csv` | Check-up and benchmark results. |
| `run-event-YYYY-MM.csv` | Plan decisions: install, advance, extend, skip, step-back, retire. |
| `run-settings.csv` | A one-way copy of the app's settings, so the CLI agrees about units. |

Headers:

```
cardio      id, date, activity, duration_sec, distance, dist_unit, notes, logged_at
run-slot    id, date, cardio_id, plan_id, phase_id, week_id, session_id, status, felt, notes, logged_at
run-test    id, date, plan_id, test_id, distance_m, duration_sec, valid, notes, logged_at
run-event   id, date, plan_id, phase_id, kind, detail, logged_at
```

`status` is `done`, `partial` or `skipped` — a gate criterion of type `session-completed`
only accepts `done`, which is what makes "20 minutes unbroken at Steady" a real test rather
than a checkbox, and a `skipped` row completes a week without counting as a run, which is
what the volume criterion catches. `felt` is 1–5. `valid` on a test lets you record a
check-up you know was compromised (ill, 34°C, wrong route) without it re-anchoring your
whole pace card.

**A plan's standing is the last thing said about it.** `install` or `retire`, latest wins.
Archiving writes a retire; restoring writes an install; making an older plan current again
writes an install too, which is exactly what re-installing means. One rule covers all three,
so there is no "active" column and no fourth event kind — see `Plans.kt`.

**Deleting is the one irreversible operation, and it keeps the runs.** It removes the plan
file, its slot links, its check-up results and its decisions, and leaves every `cardio-*` row
exactly where it is. The runs happened; the plan did not. Archiving keeps everything and is
what the dialog offers first.

Two consequences of sharing the folder, both wanted:

- **A run logged in Uncomplicated shows up here unattached.** Steady offers "attach to this
  week's long run" and writes only the link row. Nothing is duplicated and nothing is
  rewritten.
- **The link table depends on cardio row ids being stable.** They are — `id` is column one of
  that format and survives a month rewrite — but it's a real coupling, so the CSV layer in
  `:core` must use the same `appendAligned` discipline Uncomplicated already has, or a column
  added by one app shifts every value written by the other.

## 4. From plan file to "what do I run today"

Four steps, all in `:core`, all pure functions, all unit-testable without a device.

**1. Parse and validate** — `PlanJson.parse(text): Parsed<Plan>`. Returns either a plan or a
list of human-readable problems, because the CLI needs exactly that for `steady validate` and
the app needs it to refuse a bad file politely. The validation beyond the schema is the
referential part: every `slots[].session` resolves, every gate's test is reachable from a
session actually scheduled in that phase, exactly one test has `anchors: true`, no duplicate
ids, every week has a priority-1 slot.

**2. Build the pace card** — `PaceCard.of(plan, tests)`. Takes the most recent *valid*
anchoring test; falls back to `anchor.fallbackTestSec` when there isn't one. Each zone becomes
a concrete range; `absoluteSecPerKm` zones ignore the anchor entirely, which is what makes
goal pace stay put while everything else moves. One function, and it's why logging a check-up
re-prices 48 sessions at once.

**3. Fold the log over the plan** — `PlanState.of(plan, runs, links, tests, events)`:

```
queue   = phases in order, weeks in order, plus weeks re-inserted by extend events
for each week in queue:
    satisfied = links pointing at this week with status in (done, partial)
    complete  = every non-optional slot satisfied
    if not complete -> this is the current week; stop
    if last week of phase -> apply the gate decision event; if none, stop and ask
```

Runs with no link row are **extras**: they count toward your monthly total and your easy-pace
trend, and they advance nothing. That is the correct treatment of a run with a friend.

**4. Flatten the session** — `SessionTimeline.of(session, paceCard)` expands `repeat` steps
into a flat list with cumulative start times, resolved pace text and cues. The guided-run
screen walks this list; `expectedMin` is computed from it rather than trusted from the file.

### The gate

`Gate.evaluate(phase, state, tests): Verdict` returns one of:

| Verdict | When |
|---|---|
| `Pass` | Every criterion met. |
| `PassWithinTolerance` | A time criterion missed by less than `tolerancePct`. Shown as "that's weather, not fitness." |
| `Miss(byPct, failed)` | Which criteria failed and by how much. Offers extend. |
| `NotReady(missing)` | The gate's test hasn't been run yet, or `min-sessions` isn't met. |

`NotReady` matters more than it looks: it's what implements the early-pass rule. Hit the time
in week 4 and the verdict is `NotReady(min-sessions)` until you've actually done the phase's
volume — because passing a test on nine runs means you tested fresh, not that you built
anything.

A `Miss` offers the extension from `gate.onMiss`: re-queue `repeatWeeks`, up to
`maxExtensions`, and when those are spent show `onExhausted.message` instead of offering a
third. The app never silently extends — the decision is one tap and it writes an event.

## 4a. GPS, and what it is allowed to claim

Off until you press it, on a button on the session screen. The app works from a watch and a
clock, so tracking is something you opt into for a session rather than a thing that happens
to you.

**The judgement is in `:core`, not in the Android layer.** `Track` decides which fixes to
believe and what they mean; `rememberTracker` asks for a permission, subscribes, and hands
over `Fix`es. Three rules, each from a specific way GPS lies:

| Rule | Because |
|---|---|
| A fix worse than 25 m accuracy is dropped | under trees a phone reports a position it is 40 m unsure of, and believing two in a row invents 80 m of running |
| A step implying over 7 m/s is a jump, not a sprint | providers teleport, especially before the first lock |
| Live pace averages the last 200 m, never the last fix | instantaneous pace swings by a minute per km while you run in a straight line, and anybody pacing off it will chase it |

`LocationManager` with the GPS provider, not the fused provider from Play Services: this app
has no other Google dependency and is not about to take one for a single API, and fused will
happily answer from wifi and cell towers — fine for finding a restaurant, useless for
measuring a 400 m rep.

**No background service and no notification.** The subscription lives exactly as long as the
session screen is composed. An app that quietly keeps a GPS fix after you have left it is a
thing people are right to resent, and with no `INTERNET` permission a fix cannot leave the
phone even in principle.

What it changes on screen: a measured rep counts down the metres it has actually seen rather
than the metres it hopes you have run; live pace shows under the target and turns red with
"33 seconds a kilometre slow" when it drifts; and the log dialog is pre-filled with the
measured distance instead of the estimate, saying which it is.

## 4b. What today is for

The fold answers *what is the next unfinished slot*. That is a fact about the plan, and it
is the right answer to a question nobody asks at seven in the morning: log the long run and
it immediately says the hard session is next, which is true and useless.

`Advisor` answers the question actually being asked — **is today a running day, and if so
which one** — by adding the only thing the plan knows that the queue does not: recovery.

| Today | Because |
|---|---|
| Rest | You have already run today |
| Rest | You ran yesterday, on a plan asking for three runs a week or fewer |
| Rest | The next session is hard and the last hard one was inside 48 hours |
| The easy run instead | Same, but the week still owes you an easy one |
| Run it | None of the above |

A session is hard if it is steady, fast, goal-pace or a check-up — or a long run past 100
minutes, which the half-marathon plan says outright and is true below that too.

**The rest day is not a setting.** Nobody asks for it to be loosened on a day they feel
tired; the request comes on a day they feel strong, which is the state that makes the
judgement least reliable and precisely the state the rule is for. Adaptation happens on the
rest day. It stays advice rather than a lock — the session underneath is still startable —
but there is no toggle, and a plan file cannot override it downwards.

**Rest is never logged and never has to be.** It is inferred from what was run, so the only
thing anyone ever tells this app is that they ran. That is the difference between a plan you
keep up with and one you stop opening.

**Rolling weeks, not calendar weeks** — and that has been true since the first commit. There
is no calendar anywhere in the engine: a week completes when its required slots are logged,
whenever that happens, and the next one starts immediately. A fortnight away does not push
anything out of a week, because weeks have no dates to be pushed out of.

**Nothing ever counts the days.** A session that is due stays due: same words, same session,
whether it has been waiting a day or a month. `AdvisorTest` asserts this twice — once that
the advice is byte-identical at day 2 and day 30, and once that the words "behind",
"overdue", "missed", "late", "streak" and "days since" appear nowhere in it. Being unable to
train is a normal part of training, and an app that tallies it is one people stop opening.

### The standing line in the shade

Optional, off by default, and not a reminder in the usual sense: there is no time it fires
at and nothing it asks you to do by a deadline. It is one line that is simply *there* when
the phone is unlocked, saying whether today is a running day and what is waiting if it is
not.

- **Ongoing, silent, `IMPORTANCE_LOW`, `CATEGORY_STATUS`, no timestamp.** It never makes a
  sound and never interrupts. Raising it is the user's business, in system settings.
- **Updated when the app stops** — by then the folder has been re-read and anything logged
  is in the answer — and **once a day at about 04:10** by a single inexact alarm, which is
  the only time it can go stale on its own: a rest day becoming a running day.
- Inexact on purpose: there is no moment this has to happen at, and asking for the exact
  alarm permission would be asking for something that does not matter.
- `Nudge.compute` reads the folder through the same `Repo`, `PlanStates` and `Advisor` the
  screen uses, so the shade and the app can never disagree.
- The receiver does its work inside `goAsync` on a thread: reading a SAF folder is a
  content-provider query per file, far too slow for a receiver's main thread.

## 4c. Telling somebody

Text, not a picture. It pastes into a message, it stays readable at any size, it can be
searched a year later, and nothing about it needs this app to open it — which is also why
the same builder serves the phone's share sheet and `steady share` on stdout. Two things
somebody might want to send: one session, or the whole plan so far.

```
Long easy run, 70 minutes
7 Dec 2026 - 8.6 km in 1:03:40, 7:24/km

Phase 4 of 6 - Make 6:00 per kilometre normal, week 4
Run 10 km in under 60:00 - an average of 6:00 per kilometre.
```

A run with no slot behind it — a parkrun, a run with a friend — keeps the first two lines
and drops the rest, because that is the whole of what there is to say about it. The week is
the one the *plan* numbers: a reader does not need to know that week four came round twice.

`Share` lives in `:core` for the usual reason — so the phone and the laptop say the same
thing — and for one more: the wording is somewhere it can be read in one piece and argued
with, rather than scattered through two front ends.

Two rules about tone, and `ShareTest` enforces both.

- **Nothing is embellished.** The numbers are the ones in the log and there is no adjective
  anywhere. No "great", no "smashed", and — the same rule as everywhere else in this app —
  nothing counting days or grading a streak.
- **Nothing is advertised.** No app name, no link, no footer. The day one appears, somebody's
  message to a friend has quietly become a referral. The test cannot simply ban the word
  "Steady" — it is also an effort and a phase name, which is what naming an app after its
  own vocabulary costs — so it bans URLs, store phrases, and a last line that is the name
  and nothing else.

## 5. Screens (phase A)

**Next** — the home screen, and 90% of the app's use. One card: the session's title, its
one-sentence intent, the resolved paces, and two buttons — *Start* and *Just log it*.
Underneath, small: phase name, week *n* of 6, what the gate needs, runs logged this month
against the 8–12 band. Nothing else. If a hard session is due and you logged one less than 48
hours ago, the card says so and offers the easy run instead.

**Run** — the guided session. Big current step, its pace range and cue, a countdown (or
distance remaining), the next step previewed below, and a step list you can scroll. Audio and
haptic cue at every transition, because you're not looking at the screen. Pause, skip-step,
and *end early* — which logs `partial` honestly rather than pretending.

**Log** — date, distance, time, felt 1–5, notes. Pace computed, not entered. Pre-attached to
the slot it was launched from; detachable to "extra".

**Plan** — the whole plan as phases: done / current / ahead. Each phase shows its intent, its
`outcome.headline` and markers, and its gate. Expand for the six weeks and their slots. This
is the screen that answers "why am I running this slowly" at week three of phase 1, which is
the moment the plan is most likely to be abandoned.

**Check-up** — the test's rules *before* you run it, the guided protocol, then the result and
the one thing worth seeing: your pace card before and after. "Your easy runs just got 24
seconds a kilometre faster."

**Progress** — four honest charts and nothing invented: check-up times over the plan, logged
easy pace at a given effort over time (the real measure of base fitness), runs per month
against 8–12, and longest run. Monthly, rolling windows, same as Uncomplicated's dashboard.

**Settings** — and one thing that is not a setting: **the words**. Every effort the plan
uses, with the breath test that defines it, the sentence saying what it is for, and the
reader's own pace beside it. It is the table the written plan opens with, which is the page
people go back to, and it is rendered out of `anchor.zones[]` rather than compiled in — a
plan that uses a word slightly differently gets to say so itself. `steady paces --why`
prints the same thing. Then: folder, units, cues on/off, reminder ("nudge me if I haven't run in N days" —
not "run on Tuesday", since the plan has no weekdays in it).

### Reference screenshots

`docs/screenshots/` holds one picture of each screen, committed, regenerated by
`tools/snapshots.sh`. A layout has no unit test and never will have a useful one, so the
diff on a picture is the review: a card that moved, a bar that drew over something, an inset
that went missing, all show up there and nowhere else.

The only way that works is if the capture is deterministic, which took more doing than the
capture itself: the screen size, density and navigation mode are pinned, the status bar is
cropped off, the settings are pinned, the device clock is pinned, and the training history
is generated by `steady demo --ending` — the flag exists for this — which fixes its last
day. Two consecutive runs then produce byte-identical files.

Two consequences worth knowing, because both shaped something:

- **Scrolled screens are scrolled to an end of the list, never to a measured offset.** A
  fling carries on after the finger lifts by an amount that depends on its exact velocity,
  so a fixed-distance drag rests differently each time — measured, on two runs that differed
  only there. The vocabulary card is at the foot of Settings partly for that reason and
  partly because it is the one thing on that screen that is read rather than changed.
- **The run screen is frozen before its first tick**, with the Start and Pause taps sent in
  one adb invocation, and both the countdown and the elapsed line checked afterwards.

### A plan is a file type

A plan is JSON and always will be — the schema is the contract. But a file called
`something.json`, tapped in a file manager, goes to a text viewer, and what somebody sees is
nine hundred lines of braces. So the plan has a type of its own:

| | |
|---|---|
| Extension | `.steadyplan` |
| Media type | `application/vnd.steadyrun.plan+json` |
| Contents | unchanged: JSON, validated by `schema/plan.schema.json` |

Both strings live in `PlanFile` in `:core`, because three places have to agree about them D
that object, the Android manifest's intent filters, and the file picker's list of acceptable
types — and the manifest cannot import Kotlin. `PlanFileTest` reads the manifest and fails
when they drift. It is a strange-looking test and it is the only thing between here and a
file type that silently stops opening.

`.plan.json`, the extension plans were published under before the type had a name, is still
matched. People keep files.

**Opening one is a question, not an action.** `MainActivity` reads the URI the system handed
over — there and not in `:core`, because the permission to read it is granted to that one
activity for that one intent, and a `content://` held onto and read later is a
`SecurityException` waiting to happen — and passes the text to `AppModel.offerPlan`, which
parses it and waits. Three answers: *Add and run it*, *Just add it*, *Cancel*. The middle
one exists because adding a plan and running a plan are different decisions, and somebody
halfway through a phase who taps a plan a friend sent must not come back to find their own
one swapped out.

A file that is not a plan gets the validator's own reasons rather than "could not open it".
They are the only thing that tells whoever wrote the file what to fix.

#### What the manifest costs

Matching a file by name on Android is worse than it looks, and all three of these were
established by watching an intent resolve nothing on a device:

- **`pathAdvancedPattern` is a trap.** Its `*` is greedy and never gives anything back, so a
  leading `.*` swallows the whole path and leaves nothing for the rest of the pattern.
  `.*\.steadyplan` matches nothing at all, silently, while looking exactly right.
- **`pathPattern`'s `.*` stops at the first occurrence of the character after it**, which is
  a dot. One pattern therefore only reaches a name with one dot in it, which is why the same
  pattern appears four times with a dot added each time. `pathSuffix` says what is actually
  meant and needs API 31; this app runs from 28, so the ladder stays.
- **The backslashes are doubled** because a manifest is a resource file: aapt2 reads escape
  sequences before the string reaches the matcher, so a single `\.` arrives as a bare dot.

And one that cost an hour: **`--` inside an XML comment stops the manifest parsing**, and
the merger says only "Error parsing". Every build after that quietly installed the previous
APK, so a filter that was already correct went on testing as broken.

The file type is also why `launchMode` is `singleTask`: a plan opened while Steady is
running arrives in the session that is already there, through `onNewIntent`, rather than
starting a second copy of the app on top of the first.

On iOS the same thing is a UTI — `com.steadyrun.plan`, conforming to `public.json`, with
`steadyplan` as its filename extension — declared in the app's Info.plist. Nothing in
`:core` changes.

## 6. The CLI

Same shape as `unc`: a fat jar, no classpath to assemble, `:core` only.

```
steady init <folder>                      remember the data folder in ~/.steady
steady validate <file.json>               schema + reference checks; exit 1 with problems
steady plan add <file.json>               validate, then install into the folder
steady plan ls | plan show [id]
steady next [--week]                      what is next, with resolved paces
steady paces [--why]                      the pace card; --why, what each effort is for
steady log <dist> <time> [--felt n] [--slot <week/session>] [--date d] [--notes ...]
steady test <test-id> <time> [--date d] [--invalid] [--notes ...]
steady skip <session> [--why ...]
steady gate [--decide advance|extend]     print the verdict; optionally record the decision
steady status                             phase, week, gate countdown, runs this month
steady summary [--month | --quarter | --plan]
steady share [--last | --run <id>]        progress, or one run, as plain text
steady edit <id> [--duration ..] [--distance ..] [--felt n]
steady undo
steady export md [--plan id]              the plan as a markdown document
```

`steady log 7.2km 52:30 --felt 3` is the whole point: editing training history from a laptop
keyboard, which is far faster than a phone, and the same operation the app performs.

Phase B adds one command: `steady create`, which walks the paper method and writes a plan
file (§7).

## 7. Phase B

**`steady create`** — an interactive walk of
[the six steps](plan-method.md#1-the-six-steps). Target, latest test, runs per week, theme,
then it fills the grid from the session ladders and prints the JSON. The ladders in
`docs/plan-method.md` §3 are the data it works from, so there is nothing for it to invent;
it's a transcription tool, which is exactly what a plan creator should be.

**`:creator`** — the same six questions as a window, run on the machine you write plans on.
Fields on the left, the block that falls out of them on the right, a button that writes a
`.steadyplan` file. The file is the whole output: no account, no folder to configure, nothing
to install on the phone. Send it over however you send files, tap it, and Steady offers to
add it.

**Not on the phone, and this is a decision rather than a backlog item.** The phone is where a
plan is executed: one session, this morning, in the rain, with the screen in a pocket.
Writing a plan is six decisions about the next six months taken sitting down with the method
open beside you. They are different jobs on different days, and the only thing putting both
in the same app would buy is the ability to redesign your training on a bus.

The module is thin on purpose. Everything that decides anything is in `:core`: `Creator`
holds the questions, what is wrong with each answer, and the preview; `PlanBuilder` writes
the plan. `:creator` is a form, a preview pane and a file dialog — which is exactly the part
a web version would replace, and the reason the questions are in `:core` rather than in the
window.

All three front ends render the preview with `Creator.describe`, so what you are shown before
saving is what gets written. That had a bug worth keeping in mind: the preview priced its
paces from the plan's *fallback* check-up, which on a plan six blocks old is the guess it
started life with, so the window cheerfully showed paces from half a year ago.
`PaceCards.forAnchor` prices from the check-up just typed instead.

From the app's point of view a plan the creator wrote is indistinguishable from one you
hand-wrote. That constraint is worth protecting: the moment the creator can produce a plan
the hand-written path can't express, the JSON stops being the contract.

**A new target is a new plan**, not an eighth phase: a different goal pace needs a different
`goal` and a re-anchored card. The schema's `supersedes` field links them, and the app shows
plans in order with the retired ones collapsed. The method says plan one block at a time; the
data model says the same thing.

## 8. Build order

Each step is independently useful, and each one ends with something you can run.

| | What | State |
|---|---|---|
| **A.1** | `:core` models, parser, pace card, timeline, fold, gate, stats, dashboard, simulator + `:cli`, the whole command surface | **built** |
| **A.2** | `:app` + `:ui`: Today, Plan, Progress, Settings, SAF folder picking | **built** |
| **A.3** | Run screen: timeline, countdown, tone and haptic cues, keep-awake | **built** |
| **A.4** | Check-up flow, the dashboard, plan import / switch / archive / delete | **built** |
| **CI** | Self-provisioning Jenkins pipeline, same shape as workout-tracking | **built** |
| **A.5** | GPS: live pace against target, measured reps that count themselves down, a measured distance in the log | **built** |
| **A.6** | A standing line in the shade: today's session, or the rest day and what follows it | **built** |
| **B.1** | `steady create` in the CLI | Cheapest possible plan creator: no UI, immediate. |
| **B.2** | `:creator`, the plan creator as a desktop window | **built**. Deliberately off the phone; see §7. |
| **B.3** | The same form as a web page | The questions live in `:core`, so this replaces the window and nothing else. |

**Driving it is what found the bugs.** Not one of the following would have been caught by a
unit test written from the same misunderstanding that produced it:

From the CLI, against a scratch folder — a plain `log` consumed the check-up slot in a test
week, so the phase could never pass its own gate; and slot *priority* was being used as the
running order, putting the check-up ahead of the easy run meant to precede it. Priority is
the drop order for a short week; the array order is the week as written.

From an emulator — a pink navigation bar, because Material 3 derives the surface-container
roles from a purple seed unless you set them; thirteen seconds to first paint, from one SAF
directory query per file read; the run screen under the status bar, because it sits outside
the `Scaffold` and needs its own insets; a phase 0 that read "started" forever, because a
gateless phase never gets an advance event; a log dialog whose text said the box was ticked
when it was not; and a time field whose placeholder said `52:30` on a numeric keypad that
has no colon on it.

The tests, in the spirit of Uncomplicated's canary and snapshot guards:

- **`PlanFixtureTest`** — the real `plans/sub6-10k.steadyplan` parses, validates, and every
  gate's test is reachable from a scheduled session. The plan file is the fixture; a schema
  change that breaks it fails the build.
- **`FoldTest`** — a scripted log (missed week, partial session, extra run, a `--invalid`
  test, an extension) folds to the expected week. This is where the bugs will be.
- **`PaceCardTest`** — the table in `docs/pace-card.md` is the expected output. If the doc and
  the code disagree, one of them is wrong and the build should say so.
- **`DemoTest`** — simulates every published plan to completion at three effort levels, by
  driving the real engine day by day. A plan whose gates cannot be met fails the build.
- **`PlansTest`** — archive, restore, switch, and the one irreversible operation: delete
  takes the plan and its records and leaves every run where it was.
- **`TrackTest`** — a bad fix, a teleport, an out-of-order fix, and a pace that must stay
  steady on a steady run. The arithmetic is the easy part; the lying is the hard part.
- **`PlanFileTest`** — the file type, held together across the places that have to
  agree about it: the manifest matches the extension this app publishes, still matches the
  one it used to, declares the media type, and uses the matcher that can actually express
  "ends with".
- **`CreatorTest`** — the creator's form: a half-filled draft offers nothing to write,
  each answer is judged on its own, and what the form writes is byte-for-byte what the
  method writes. Including the slow one: a plan grown block by block through the form can be
  completed at every effort level, which is the same bar the published plans are held to.
- **`ShareTest`** — what is in the text, and what must never be: no link, no
  app signature, no adjective, no tally.
- **`AdvisorTest`** — ran today, ran yesterday, hard session inside 48 hours, away for a
  month. Including the two that encode the product rule: the advice must be identical at day
  2 and day 30, and must never contain a word that counts the days.
- **`PlanBuilderTest`** — the creator held to the same bar as the hand-written plans,
  including that the simulator can finish what it writes.
- **`VocabularyTest`** — scans every string literal in `:core`, `:ui` and `:cli` for the
  banned words, and checks the plan files too. The product rule from the top of this
  document, enforced.

## 9. Still to decide

Nothing here blocks A.1; all of it can be answered while the engine is being built.

1. **Name.** "Steady" is in the code, the icon and the Play application id
   (`life.steadyrun`). The id is the one thing that cannot change after a first upload.
2. **Signing.** The release stage uses workout-tracking's four credentials
   (`android-release-keystore` and friends), so both apps ship under one key. Nothing to set
   up, and the trade is a shared fate: one compromised key is two compromised apps, and one
   app cannot later be handed to someone else by handing over the key. See
   `workout-app/docs/release-keys.md` for what Jenkins is holding.
3. **Same folder as Uncomplicated, or its own?** Sharing is the better design (one truth per
   run, the gym context is right there) and the slightly riskier one (two apps, one header).
   Recommendation: share, and put the `appendAligned` discipline in from day one.
4. **Uncomplicated's exercise catalog.** That app keeps `exercises.csv` with a use count per
   activity, and it drives the ordering of its own log screen. Steady appends cardio rows
   without touching it, so the count drifts low. Harmless today, and a dozen lines to fix
   properly (upsert "Run" with `last_used` and `uses`) whenever it starts to annoy.
5. **Does the gym need to be visible in Steady?** It could read `strength-*.csv` and warn
   "heavy legs yesterday — this is a hard session" on the Next card. Cheap, read-only, and it
   enforces the one scheduling rule that matters. Tempting; also the first feature that isn't
   strictly about running.
6. **Watch?** Not now. A Wear app is a second UI surface for a plan that works fine from a
   pocket, and the guided-run screen with audio cues covers the actual need.
