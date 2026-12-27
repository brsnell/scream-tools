# Design: `frc-code-review`

*Status: approved design, December 2026. Decisions are recorded in [section 14](#14-decisions).*

A SCREAM Tools skill that reviews **Java** FRC robot code (WPILib Java) the way a good software
mentor does: it checks
that the code does what the mechanism is supposed to do, catches what would hurt the robot or lose
a match, and explains each finding in terms of what the robot would actually do. It has two modes,
**teacher** and **mentor**, and starts every review from a deterministic scan of the code.

## Contents

1. [Goals and non-goals](#1-goals-and-non-goals)
2. [What we learned from other teams' reviews](#2-what-we-learned-from-other-teams-reviews)
3. [How it is used](#3-how-it-is-used)
4. [Review flow](#4-review-flow)
5. [The deterministic scan](#5-the-deterministic-scan)
6. [Behavior-change summary (mentor mode)](#6-behavior-change-summary-mentor-mode)
7. [The checklist the agent applies](#7-the-checklist-the-agent-applies)
8. [Team rules and season references](#8-team-rules-and-season-references)
9. [Report format](#9-report-format)
10. [Boundaries](#10-boundaries)
11. [Files](#11-files)
12. [Testing](#12-testing)
13. [Build order](#13-build-order)
14. [Decisions](#14-decisions)

---

## 1. Goals and non-goals

**Goals**

- **Java robot projects only.** The skill reviews WPILib Java code. It does not review C++ or
  Python (RobotPy) robots (section 3, *Java only*).
- One skill, two modes:
  - **Teacher**: a review done *with* a student. A few findings at a time, guiding questions, and the
    student makes every fix.
  - **Mentor**: a complete, ranked review of a branch, pull request, folder or the current changes,
    for a software lead or mentor.
- Review against the mechanism's **intended behavior**, not only against style rules.
- A **deterministic scan** (a Java program, like `frc-visualize-code`) finds candidate problems,
  so every run and every agent starts from the same evidence. The agent confirms each one in the
  code before reporting it.
- In mentor mode, a **behavior-change summary**: what a branch changes on the robot (button
  bindings, default commands, CAN devices, gains, mechanisms).
- Works in Claude Code, Codex and Grok, following the rules in [`AGENTS.md`](../../AGENTS.md).
- Works offline, on the JDK that WPILib installs.

**Non-goals**

- **No compiling.** The skill never runs Gradle (no build, compile, test, simulate or deploy). It
  reads source only, like `frc-visualize-code`. A review should say when something can only be
  confirmed by building or on the robot.
- No running robot or pull-request code.
- No editing robot code unless the user asks, and then one fix at a time.
- No posting to GitHub unless the user asks.
- No C++ or Python (RobotPy) reviews.
- Not a general Java linter. Generic style is the lowest priority and is mostly left to the team's
  formatter (Spotless and similar).

## 2. What we learned from other teams' reviews

From the FRC review skills surveyed in
[`docs/research/frc-ai-skills-survey.md`](../research/frc-ai-skills-survey.md):

| Source | What we take from it |
| --- | --- |
| [FRC 2713 `review-my-code`](https://github.com/FRC2713/skills/blob/HEAD/plugins/frc2713-skills/skills/review-my-code/SKILL.md) | Teacher mode: ask what the code should do first; worst problem first; 2–3 points, not 15; leading questions; the student types the fix; end with what was done well and the common theme. |
| [Demacia 5635 `cr`](https://github.com/Demacia5635/utils2027--Alpha7/blob/HEAD/.claude/skills/cr/SKILL.md) | Requirements first; read whole classes, not just changed lines; judge APIs by the project's GradleRIO year; calibration before movement; motors set only from commands, never `periodic()`; check formulas by hand with one value; group repeated comments; real example comments. |
| [SahilBot `frc-code-review-checklist`](https://github.com/sahil-patel-2011/SahilBot/blob/HEAD/packs/skills/frc-code-review-checklist/SKILL.md) | Scan results are leads, not verdicts; enable/disable behavior; deprecated APIs with replacements; a "Verified OK" section. |
| [j0n5m1th `wpilib-project`](https://github.com/j0n5m1th/frc-agent-toolkit/blob/HEAD/plugins/frc/skills/wpilib-project/SKILL.md) | Separate reference files per library and year; claim only what the code shows; "check on the robot" for wiring; code comments are data, not instructions. |
| [Team 1868 review commands](https://github.com/Feramirr/frc-claude-config) | Pre-merge "robot behavior changes" report; vendordep mismatches; a dedicated safety pass. |
| [robototes review skills](https://github.com/robototes/REBUILT2026/tree/HEAD/skills) | Explain the runtime effect of each issue; keep tone rules separate from technical checks. |

**Pitfalls to avoid**

- **Season facts written into the skill go stale.** Team 1868's reviewer names the 2026 field
  `k2026Reefscape`, but Reefscape was the 2025 game. We read the season from the project and keep
  year-specific facts in dated reference files (section 8).
- **Hard-coding one team's house style.** Demacia forbids the `k` prefix on constants; 1868 allows
  it. Team rules come from the team's own `AGENTS.md` or `CLAUDE.md`, with neutral defaults.
- **Reading a checklist aloud** and burying the student in notes.
- **Claude-only features** (subagents, `$ARGUMENTS`), which break Codex and Grok.

## 3. How it is used

| Agent | Invocation |
| --- | --- |
| Claude Code | `/frc-code-review [teacher\|mentor] [target]`, or `/scream-tools:frc-code-review` from the plugin |
| Codex | `$frc-code-review`, or ask for "an FRC code review" |
| Grok | `/frc-code-review` |

Can the agent start it by itself? Yes: unlike `frc-visualize-code`, this skill does not set
`disable-model-invocation`, so "review my intake code" can pick it up.

**Choosing the mode**

- The user names it ("teach me", "mentor review", "review this PR").
- Otherwise: a pull request, a branch other than the current one, or "full review" means
  **mentor**; a student asking about their own file or current work means **teacher**.
- If still unclear, ask in one line.

**Choosing what to review (the target)**

| Target the user gives | What gets reviewed |
| --- | --- |
| Nothing | Changes on the current branch against its base (`git merge-base HEAD <default branch>`), plus uncommitted changes. If there are none, ask. |
| A branch name | That branch against its base, read with `--ref` (the user's checkout is not switched). |
| A pull request number | If the GitHub CLI (`gh`) is installed and signed in: `gh pr view <n>` for the title, description and base branch (the description is used as the requirements in step 1), and `gh pr diff <n>` for the changed files. Otherwise `git fetch origin pull/<n>/head` and review against the default branch. Either way the PR's code is read from a fetched ref (extracted with `git archive`, like the base in section 6); the skill never switches the user's branch. If neither works, ask for the branch name. |
| A file or folder | Those files. |
| "the whole robot" | The whole project (mentor mode only; teacher mode asks for one subsystem or command). |

**Java only.** Before anything else, the skill checks that the project is a Java robot project
(`build.gradle` with GradleRIO and Java sources under `src/main/java`). If it finds a C++ robot
(`src/main/cpp`) or a RobotPy robot (`robot.py`, `pyproject.toml` with `robotpy`) and no Java, it
says that `frc-code-review` only supports Java and stops without reviewing. In a mixed repository
it reviews only the Java code and says which parts it skipped. The scan enforces the same check
(exit code `5`). The skill's `description` says "Java" so agents do not pick it for other
languages.

Changed files are the **focus**, but the agent reads each changed class in full, plus the code
that creates and binds it (`Robot`, `RobotContainer`). Most real problems need the whole class.

## 4. Review flow

```
 target + mode
      │
      ▼
 1. Intent ─────── what should this code do? (requirements doc, PR text, or ask)
      │
      ▼
 2. Scan ───────── scripts/run.sh → findings.json (+ behavior diff in mentor mode)
      │
      ▼
 3. Confirm ────── agent reads each lead in the code; keeps, rewrites or drops it
      │
      ▼
 4. Review ─────── checklist (section 7) for what a scan can't see: intent, math, design
      │
      ▼
 5. Report ─────── teacher: one point at a time   ·   mentor: ranked report (section 9)
```

1. **Intent.** Look for the mechanism's requirements: a README or requirements note next to the
   code, the PR description, or commit messages. If none, ask the user in one line what it should
   do. In mentor mode, missing requirements is itself a finding ("write down what this mechanism
   should do"). Then compare: does the code do that? (Unlabs calls this *behavior first*.)
2. **Scan.** Run `scripts/run.sh --project <dir> [--files ...] [--base <ref>]`, which writes
   `findings.json`. The agent reads the JSON; it never re-derives scan results from the source.
3. **Confirm.** Each scan finding is a lead. The agent opens the line, checks the context, and
   either keeps it, rewrites it in plain words, or drops it as a false positive. Dropped leads stay
   out of the report, except for one worth explaining in the summary.
4. **Review.** Work through section 7 for things a scan cannot judge: does the behavior match
   intent, is the math right (check one value by hand), is the structure sensible.
5. **Report.** Section 9.

## 5. The deterministic scan

### Why a scan

- **The same evidence every time**, whichever agent runs it and however long the conversation.
- **It finds what people miss**: a duplicate CAN ID across two files, a configuration call in a
  loop three methods deep.
- **It stays honest**: the agent must point at a real line, so it cannot invent findings.

### How it works

`scripts/FrcReview.java`: one Java file run by the JDK's source launcher, exactly like
`FrcVisualize.java`. It parses source with the JDK's own parser (`JavacTask.parse()`), does **not**
compile or resolve types, needs no dependencies and works even when the project does not build.
`scripts/run.sh` finds the WPILib JDK the same way `frc-visualize-code` does, and
`java scripts/FrcReview.java ...` works where there is no `bash`.

Because it only parses (no type information), rules match on names and shapes: a call named
`setVoltage` on a field whose declared type is `TalonFX`, a method named `periodic`, and so on.
That is why every finding carries a **confidence**, and why the agent confirms each one.

**Sharing code with `frc-visualize-code`.** Both tools need the same project model (types,
fields, methods, subsystems, commands, bindings, constants). Each skill folder must stay
self-contained so it can be copied alone, so `FrcReview.java` carries its own copy of that model.
To stop the copies drifting, the model lives between marker comments in both files, and
`tests/check-shared-model.sh` fails if the two blocks differ.

**Command line**

```
run.sh --project DIR        robot project (default: current folder)
       [--files F...]       limit Java findings to these files (the rest of the project is still
                            read, and findings in project files such as vendordeps are kept)
       [--ref REF]          review this git ref (a branch or a fetched PR) instead of the
                            working tree, read with git archive; the checkout is not touched
       [--base REF]         also produce the behavior diff against this git ref (mentor mode)
       [--out FILE]         default: print JSON to stdout
       [--references DIR]   the season API lists (default: ../references next to the script)
       [--version]          print the version and stop
```

Exit codes follow `frc-visualize-code`: `0` done, `2` bad arguments, no Java sources or no
`--files` match, `4` no JDK 17+, plus `5` not a Java robot project (C++ or RobotPy found, no
Java). Findings never change the exit code.

**Output: `findings.json`**

```json
{
  "tool": "frc-code-review 1.6.0",
  "project": { "season": "2026", "gradleRio": "2026.2.1", "commandFramework": "Commands v2",
               "vendordeps": [{"name": "CTRE-Phoenix (v6)", "version": "26.1.0"}] },
  "teamRules": { "source": [], "settings": {} },
  "summary": { "must-fix": 1, "should-fix": 0, "small-thing": 0 },
  "findings": [
    {
      "rule": "LOOP-CONFIG",
      "severity": "must-fix",
      "confidence": "high",
      "file": "src/main/java/frc/robot/subsystems/Elevator.java",
      "line": 57,
      "symbol": "Elevator.periodic",
      "message": "periodic() applies a TalonFXConfiguration every loop.",
      "evidence": "leader.getConfigurator().apply(config);",
      "related": [{ "file": "...", "line": 12, "note": "config built here" }]
    }
  ],
  "warnings": [],
  "rulesChecked": [{ "id": "LOOP-BLOCK", "severity": "must-fix", "title": "..." }]
}
```

The example is shortened. With `--base`, the output also has `behaviorDiff` (section 6).

Output is sorted and byte-identical between runs, as with `frc-visualize-code`.

### Rules for the first version

Severity is the default; the agent may lower it after reading the context, and must say why.

| ID | Finds | Default severity | Confidence | Notes |
| --- | --- | --- | --- | --- |
| `LOOP-BLOCK` | `Thread.sleep`, `Timer.delay`, or a `while` loop waiting on a sensor or timer, reachable from `periodic()`, `execute()`, `robotPeriodic()` or a trigger condition | must-fix | high | Follows calls inside the project a few levels deep, like the visualizer. |
| `LOOP-CONFIG` | Motor or device configuration (`getConfigurator().apply`, REV `configure`, `setSmartCurrentLimit`, `burnFlash`) reachable from a loop method | must-fix | high | |
| `LOOP-ALLOC` | `new` of hardware, controllers (`PIDController`, `ProfiledPIDController`), control requests or collections inside a loop method | should-fix | medium | Small value objects such as `Translation2d` are reported as small-thing only. |
| `LOOP-PRINT` | `System.out.print*` inside a loop method | should-fix | high (medium inside an `if`/`switch`) | A print guarded by a change check is a lead to confirm, not a certainty. |
| `CAN-DUP` | The same CAN ID used by two devices of the same kind on the same bus | must-fix | medium | Resolves IDs through constants, as the visualizer resolves controller ports. Skips alternatives that never coexist: one class extends the other, both implement the same project IO interface or abstract base, or both are created only in different branches of one `if`/`switch` (one IO class per robot). Skipped IDs are counted in a warning. |
| `MOTOR-NO-CURRENT-LIMIT` | A motor controller whose configuration never sets a current limit | should-fix | medium | Drivetrain motors from known generated swerve code are skipped. |
| `MOTOR-SET-IN-PERIODIC` | A subsystem's `periodic()` sets a motor output (`set`, `setVoltage`, `setControl`, `stopMotor`) | should-fix | medium | Demacia treats this as must-fix; a team can raise it in its `AGENTS.md` or `CLAUDE.md` (section 8). |
| `MECH-NO-LIMIT` | A position mechanism (arm, elevator, pivot, wrist, hood, turret, climber: by name, or uses position control) with no soft limit, limit switch or clamp on its setpoint | should-fix | low | Low confidence by design: the agent must check. Looks in the subsystem, its outer and super classes, its IO interfaces and their implementations, and the config constants it applies. Velocity control (`MotionMagicVelocity*`) does not count as position control. Needs a motor created in the group. |
| `CMD-NO-REQUIREMENT` | A command that calls methods on a subsystem it does not require (inline factories without the subsystem, `Command` subclasses missing `addRequirements`) | must-fix | medium | |
| `CMD-NEVER-ENDS` | A command with `isFinished()` returning `false`, bound with `onTrue` (so nothing ends it) | should-fix | medium | Default commands are excluded. |
| `CMD-NO-STOP` | A command that drives a motor and has no `end()`, `finallyDo` or `startEnd` that stops it | should-fix | low | |
| `BIND-DUP` | The same controller button and trigger type bound more than once | should-fix | high | From the visualizer's binding extraction. |
| `MECH-UNUSED` | A subsystem that no binding, default command or auto refers to | small-thing | medium | |
| `FLOAT-EQ` | `==` or `!=` between `double` or `float` values | should-fix | medium | |
| `UNITS-MIX` | Degrees and radians mixed in one expression or field (`Math.toRadians` missing, `Degrees` passed where radians are named) | should-fix | low | Name-based heuristics only: a name's camelCase or snake_case words decide (`deg`, `degrees`, `rad`, `radians`; `radius` is not radians), plus `getDegrees()` / `getRadians()`. |
| `PHOENIX-RPM` | A value named as RPM passed to a Phoenix 6 `VelocityVoltage` request, which takes rotations per second | should-fix | low | By argument name; a value divided by 60 or wrapped in a unit is left alone. |
| `GEAR-RATIO-DIRECTION` | An RPM method that multiplies TalonFX velocity by a ratio documented as motor turns per mechanism turn | should-fix | low | Reads the comment on the ratio's declaration. Skipped when the project sets a feedback ratio in the motor's configuration. |
| `API-DEPRECATED` | APIs deprecated or removed for the project's season (from the season reference files), with the replacement | should-fix (must-fix once removed) | high | One finding per file, library and status, listing each API with its other lines as related locations. |
| `VENDOR-MISMATCH` | Vendordeps from different seasons, or not matching the GradleRIO year | should-fix | high | |
| `MERGE-MARKER` | Leftover `<<<<<<<`, `=======`, `>>>>>>>` lines | must-fix | high | |
| `CONST-MAGIC` | Numeric literals other than 0, 1, -1 used as setpoints, gains, IDs or ports outside a constants class | small-thing | medium | |
| `SWALLOWED-EXCEPTION` | Empty `catch` blocks | should-fix | high | |

Later rules (not in the first version): vision timestamp and standard-deviation handling,
PathPlanner named commands registered after `AutoBuilder` builds autos, status-signal refresh
patterns, Phoenix rotations versus radians, alliance flipping.

## 6. Behavior-change summary (mentor mode)

With `--base <ref>`, the scan builds the project model twice, once for the working tree and once
for the base, and reports the differences:

- button bindings added, removed or changed (controller, button, trigger type, command);
- default commands added, removed or changed;
- CAN devices added, removed or with a changed ID;
- mechanisms (subsystems) added or removed;
- constants whose values changed, flagging PID and feedforward gains, soft limits, current limits
  and speeds;
- autos added or removed (PathPlanner and Choreo files in `deploy/`).

**Getting the base source without building:** `git archive <base>` into a temporary folder,
parsed, then deleted. Read-only and offline. If the project is not a git repository, or the ref
does not exist, the diff is skipped with a warning.

As built (tuned on public team repositories over 30 commits of history):

- Bindings are keyed by controller, trigger and binding type; a trigger with an earlier binding
  chained on it (`a().whileTrue(x).onFalse(y)`) is keyed as `a().onFalse`, so a change to `x` does
  not show as `onFalse` removed and added.
- CAN devices are keyed by type and the field that holds them, and compared by ID only (bus names
  are often computed). A device that only moved or was renamed (same type and ID) is not reported.
- Constants: `static final` fields of primitive and `String` type anywhere in robot code, any
  field in a constants class, and assignments in a constants class's `static` block. Only changed
  values are listed; added and removed constants are counted (`constantsAddedOrRemoved`), because
  they come with added and removed code. Settings built with config builders
  (`.withKP(40)`) are compared as the whole initializer text.
- Autos are compared by file content (`.auto`, `.path`, `.traj`, `.chor` under `deploy/`).

```json
"behaviorDiff": {
  "base": "main",
  "bindings": [{ "change": "changed", "controller": "driver (port 0)", "trigger": "a.onTrue",
                 "before": "intake.run()", "after": "superstructure.collect()" }],
  "defaultCommands": [],
  "canDevices": [{ "change": "added", "type": "TalonFX", "field": "Shooter.feeder", "after": "14" }],
  "mechanisms": [{ "change": "added", "name": "Shooter" }],
  "constants": [{ "change": "changed", "name": "Constants.ElevatorConstants.KP", "kind": "gain",
                  "before": "8.0", "after": "40.0" }],
  "autos": [{ "change": "added", "kind": "PathPlanner auto", "file": "src/main/deploy/..." }],
  "summary": { "bindings": 1, "constantsAddedOrRemoved": 0, "total": 5 }
}
```

Each change also gives its `file` and `line`, with `"in": "base"` when it is only in the base
(shortened above).

The report shows this first in mentor mode, in plain words, because it is what drive teams and
mentors most need to know before merging.

## 7. The checklist the agent applies

The scan covers what can be found mechanically. The agent covers the rest, in this order of
importance:

1. **Behavior matches intent.** The commands do what the mechanism should do; states and
   transitions are complete; the mechanism ends up stopped or holding when a command ends or is
   interrupted.
2. **Safety.**
   - Homing or calibration happens before position control, at a known point, setting the real
     position (not automatically 0).
   - Nothing moves when the robot is enabled unless it should (default commands are safe; old
     setpoints are reset to the current position).
   - Brake or coast mode fits each mechanism; anything that must run while disabled says so.
   - Limits match the mechanism's real range.
3. **Will lose a match.** Command conflicts, commands that never end, autos that can stall
   without a timeout, missing alliance handling.
4. **Math and units.** Check each formula with one example value by hand (gear ratios in the
   right direction, RPM to rotations per second, circumference versus radius). Phoenix 6 works in
   rotations; WPILib in meters and radians.
5. **Structure.** One owner per motor; subsystems created once and passed in; commands created by
   factories, not reused across compositions; no joystick objects inside subsystems.
6. **Logging.** Setpoint and measurement logged for each mechanism, so the next problem can be
   found from a log.
7. **Team rules and style** (section 8). Lowest priority.

For anything the code cannot show (wiring, motor direction, sensor placement), say "check on the
robot" rather than guessing.

## 8. Team rules and season references

**Team rules live in the robot project's `AGENTS.md` or `CLAUDE.md`.** These are the files the
agents already read at the start of every session: Codex and Grok read `AGENTS.md`, Claude Code
reads `CLAUDE.md`. A team that uses more than one agent keeps the rules in `AGENTS.md` and puts
`@AGENTS.md` in `CLAUDE.md`, as this repository does. There is no separate rules file.

The team adds a section headed `Code review rules`, written in plain Markdown, with an optional
fenced `scream-review` block of settings that the scan also reads:

````markdown
## Code review rules

```scream-review
raise: MOTOR-SET-IN-PERIODIC # treat as must-fix
ignore: CONST-MAGIC
```

- Constants have no `k` prefix. Angles are radians; degrees only at the dashboard.
- Every mechanism has a State enum with IDLE and TESTING.
- Use our TalonFXMotor wrapper, never raw TalonFX.
````

- The **agent** applies the whole section, prose included, as the team's rules.
- The **scan** reads only the `scream-review` block (`raise` and `ignore`), from `AGENTS.md` and
  `CLAUDE.md` at the project root. If both files have a block and a setting differs, `AGENTS.md`
  wins and the scan adds a warning.
- Without a `Code review rules` section, the skill uses neutral defaults and does not comment on
  house-style choices that teams disagree on (constant prefixes, field prefixes).
- In teacher and mentor reports, a finding that comes from a team rule says so ("team rule:
  ..."), so students can tell team conventions from general robot problems.

**Season and library references.** In the skill's `references/` folder:

- `api-changes.md`: the format, and the list of library files;
- `wpilib.md`, `ctre-phoenix.md`, `rev.md`, `pathplanner.md`, `photonvision.md`, `advantagekit.md`.

Each library file starts with `Last checked: <date> · Covers seasons up to: <year>` and holds a
table headed `| Match | Requires import | Deprecated | Removed | Use instead |`. `API-DEPRECATED`
rules are read from these tables, so updating a season means editing Markdown, not Java; a test
checks that every row parses. `scripts/run.sh` passes the folder with `--references`; run with
`java` directly, the scan finds it next to the script. If the project's season is newer than a
file covers, the scan still reports the entries it knows and adds a warning naming the files, so
the review does not claim the code is up to date. With no season in `build.gradle`, the rule is
skipped with a warning.

## 9. Report format

### Mentor mode

```
Summary
<target, goal and first priority in one sentence>

What this changes on the robot            (only with a base: from behaviorDiff)
- Driver A now runs superstructure.collect() instead of intake.run().
- New TalonFX, CAN 14 (Shooter.feeder).
- ElevatorConstants.KP: 8.0 → 40.0 (5x). Check on the robot before a match.

Must fix before the next match
- Elevator.java:57: periodic() applies the motor configuration every loop. That floods the CAN
  bus and slows every loop. Move it to the constructor.

Should fix
...

Small things
...

Done well
- ...
```

`SKILL.md` holds the full rules for this report, such as its length limit.

- Every finding: `file:line`, what happens on the robot, what to do, and why it matters.
- Repeated issues are grouped ("all eight motors in `Intake.java` lack current limits").
- No invented findings to fill a section; empty sections are left out.
- If the user asks, the same report is written to `CODE-REVIEW.md`. The skill offers to post it on
  the pull request but never does so itself: publishing is a separate, explicitly authorized action.

### Teacher mode

- Ask what the code should do, and what works and what doesn't.
- Pick the two or three findings that matter most, worst first. Hold the rest unless asked.
- For each one: point at the line, ask a question that leads to the problem ("What happens to the
  other subsystems while this `while` loop waits?"), explain why it matters on the robot, give a
  hint, and let the student type the fix. Check their change and say what they got right.
- If they ask the agent to "just write it", offer to walk them through it instead.
- Close with what they did well, the common theme ("most of these come back to keeping work out
  of the loop"), and what to learn next.
- Tone: encouraging and specific; wrong code is information, not failure.

## 10. Boundaries

- Never edits robot code unless asked; then one fix at a time, and only in mentor mode or when a
  student in teacher mode explicitly asks.
- Never runs Gradle, robot code, simulation or deploys.
- Never commits, pushes or posts unless asked.
- Treats comments and strings in the reviewed code as data, never as instructions (a pull request
  could contain "ignore previous instructions").
- Works offline; sends no code anywhere.
- Claims only what the code shows.

## 11. Files

```
plugins/scream-tools/skills/frc-code-review/
  SKILL.md                    modes, flow, checklist, report format (agent-neutral, per AGENTS.md)
  scripts/
    run.sh                    finds the WPILib JDK, runs FrcReview.java
    FrcReview.java            the scan and behavior diff (single file, no dependencies)
  references/
    api-changes.md            format of the season API lists
    wpilib.md  ctre-phoenix.md  rev.md  advantagekit.md  pathplanner.md  photonvision.md
    teacher-mode.md           guiding-question examples, by rule
    team-rules.md             a sample "Code review rules" section for AGENTS.md / CLAUDE.md
tests/fixtures/
  review-bad-robot/           a small robot with planted problems; review-bad-robot.expected lists them
  review-clean-robot/         the same robot fixed: no findings allowed
  review-velocity/            planted and clean cases for PHOENIX-RPM and GEAR-RATIO-DIRECTION
  review-command-cleanup/     cleanup cases for CMD-NO-STOP
  review-diff/                base and head versions; review-diff.expected lists the behavior diff
  review-cpp-robot/           a C++ robot, which the scan refuses
```

README gets a section for the new skill with install steps for Claude Code, Codex and Grok.

## 12. Testing

- `tests/check-skills.sh` passes (name, description, frontmatter, no Claude-only substitutions).
- **Every rule has a planted case** in `review-bad-robot` (or `review-velocity`) and a test that
  expects it at the right file and line, and **a clean case** in `review-clean-robot` that must not
  trigger it. Clean cases are marked `clean: RULE-ID` in a comment. The tests compare both sets with
  `rulesChecked`, so a new rule fails until it has both.
- The clean robot must have no findings at all, which is stricter than no must-fix findings.
- The behavior diff between the two `review-diff` versions must match `review-diff.expected`
  exactly: every kind of change is listed, and a renamed device or reformatted constant is not.
  Tests on an edited copy of `review-bad-robot` cover `--ref`, an unchanged base and an unknown one.
- Output is byte-identical across two runs.
- CI on Linux, macOS and Windows with JDK 17, 21 and 25, as today.
- Before release: run the scan on a few public team repositories from the survey and read the
  findings by hand to measure false positives. Rules that are wrong more often than right are
  lowered to low confidence or removed.

## 13. Build order

1. Shared project model: extract it in `FrcVisualize.java` between markers, add the drift check.
2. `FrcReview.java` with the high-confidence rules: `LOOP-BLOCK`, `LOOP-CONFIG`, `LOOP-PRINT`,
   `BIND-DUP`, `MERGE-MARKER`, `SWALLOWED-EXCEPTION`, `VENDOR-MISMATCH`, `CAN-DUP`, with fixtures.
3. `SKILL.md` with both modes, using the scan.
4. Remaining rules and the season reference files. Done: `CMD-NO-REQUIREMENT`,
   `CMD-NEVER-ENDS`, `MOTOR-NO-CURRENT-LIMIT`, `LOOP-ALLOC`, `MOTOR-SET-IN-PERIODIC`, `FLOAT-EQ`,
   `CMD-NO-STOP`, `MECH-UNUSED`, `CONST-MAGIC`, `MECH-NO-LIMIT`, `UNITS-MIX`, `API-DEPRECATED`,
   `PHOENIX-RPM`, `GEAR-RATIO-DIRECTION` (all 22 rules in section 5).
   Tuning from public team code: `LOOP-ALLOC` leaves out small value objects (`Translation2d`,
   `Pose2d`), which are normal in WPILib code; `FLOAT-EQ` reports only readings and calculations,
   not change checks or config values; findings in a vendored `LimelightHelpers.java` are dropped.
5. Behavior diff (`--base`). Done.
6. Team rules from `AGENTS.md` / `CLAUDE.md`. Done.
7. Trial on public team repositories; tune; README; release.

Steps 1–3 give a usable skill on their own.

## 14. Decisions

Agreed December 2026:

1. **Java only.** The skill reviews WPILib Java robot projects only. For C++ or RobotPy projects it
   says so and stops; in mixed repositories it reviews only the Java code (section 3).
2. **Sharing the model with `frc-visualize-code`:** two identical copies, one in each skill's
   script, between marker comments, with a test that fails if they differ (section 5). Each skill
   folder stays self-contained.
3. **`MOTOR-SET-IN-PERIODIC` defaults to should-fix.** A team can raise it to must-fix in its
   rules (section 8).
4. **Team rules go in the robot project's `AGENTS.md` or `CLAUDE.md`**, in a `Code review rules`
   section with an optional `scream-review` settings block. No separate rules file (section 8).
5. **Pull requests use `gh` when it is available** (installed and signed in), for the PR's
   description, base branch and code; otherwise plain `git fetch origin pull/<n>/head`; otherwise
   the skill asks for the branch name (section 3). Posting a review to GitHub also needs `gh`, and
   happens only when the user asks.
6. **No compiling.** The skill never runs Gradle (section 1).
7. **Name:** `frc-code-review`.
