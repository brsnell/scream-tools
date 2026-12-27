# SCREAM Tools

Free, open-source AI coding skills for FRC robot programming teams. Use them, fork them, change
them — they are MIT licensed.

Each tool is an [Agent Skill](https://agentskills.io) that works in **Claude Code**, **OpenAI
Codex** and **xAI Grok**, and also runs **without any AI** as a plain program — see
[Use with Claude Code](#use-with-claude-code), [Use with Codex](#use-with-codex),
[Use with Grok](#use-with-grok) and [Use without AI](#use-without-ai).

| Tool | Slash command | What it does |
| --- | --- | --- |
| **frc-visualize-code** | `/frc-visualize-code` | Maps a WPILib Java robot project, starting from `Robot.java`, into an interactive HTML page and SVG diagrams: classes, mechanisms, commands, libraries, controller bindings and default commands. |
| **frc-code-review** | `/frc-code-review` | Reviews WPILib Java robot code like a team mentor. **Teacher** mode reviews a student's code with them and lets them make the fixes; **mentor** mode gives a full ranked review of a branch, pull request or folder. Starts from a deterministic scan for problems such as blocking calls in the robot loop and duplicate CAN IDs. |

---

## frc-visualize-code

![Structure view: the class diagram with a mechanism selected](docs/images/structure.png)

![Controls view: every button binding, grouped by controller](docs/images/controls.png)

*Screenshots are of the small example robot in `tests/fixtures/v2-command-robot`.*

Run it in your robot project, with or without an AI agent, and it writes `docs/projVisu/`:

| File | Contents |
| --- | --- |
| `index.html` | Interactive page. **Structure**: class diagram; click a class for its fields, command factories, links, and the buttons that reach it. **Controls**: every trigger binding and default command, grouped by controller, with the mechanisms each command refers to. **About**: project facts and warnings. |
| `structure.svg` | Architecture diagram (constants and minor references hidden). |
| `structure-full.svg` | Every class reachable from `Robot`, including constants and library code. |
| `structure.json` | The extracted graph, if you want to build on it. |

The page is one self-contained file. It loads nothing from the internet, so it works offline in the
pits, and it follows light/dark mode.

### What it understands

- **Commands v2 and Commands v3**, including both on one robot.
- **2026 and earlier** (`edu.wpi.first.*`) and **2027** (`org.wpilib.*`) package names.
- Subsystems: anything that extends `SubsystemBase` or implements `Subsystem` (v2) or
  `Mechanism` (v3), directly or through a base class whose source is in the repository (for
  example a vendored library like SCREAMLib's `TalonFXSubsystem`).
- Bindings: `onTrue`, `whileTrue`, `toggleOnTrue`, `onFalse`, `whileFalse`, `onChange` (and the
  pre-2023 names) on `Command*Controller` / `CommandGamepad` / `CommandJoystick` buttons,
  `JoystickButton`, `POVButton`, `new Trigger(...)`, and combinations with `.and()`, `.or()`,
  `.negate()`. Controller ports are resolved through constants.
- Default commands: every `setDefaultCommand(...)`.
- For each bound command, the **mechanisms it refers to**, following method calls a few levels deep
  (e.g. `superstructure.shoot()` → the flywheel, indexer and drive it uses).

### How it works, and its limits

It is a single Java file (`plugins/scream-tools/skills/frc-visualize-code/scripts/FrcVisualize.java`)
that reads your source with the JDK's own Java parser. **No downloads, no dependencies, no build**:
it runs on the JDK the WPILib installer already put on your laptop, and it works even when the
project does not compile. The same code always produces the same map, so a committed map only
changes when the code does.

It reads source text only. It never compiles or runs robot code. So:

- The "mechanisms" for each binding are an **estimate** from the source — not the command's
  declared requirements. Check the command before relying on it.
- Anything decided at runtime (auto choosers, reflection, generated code) is not visible.
- Libraries you pull in as jars (WPILib, vendor libraries) are not drawn; libraries whose source is
  in your repository are.

## frc-code-review

Reviews **Java** robot code (WPILib) the way a good software mentor does: it checks the code does
what the mechanism should do, catches what would hurt the robot or lose a match, and explains each
point in terms of what the robot would actually do. C++ and RobotPy robots are not supported.

```
/frc-code-review                      # teacher or mentor, chosen from what you ask
/frc-code-review teacher src/main/java/frc/robot/subsystems/Intake.java
/frc-code-review mentor my-feature-branch
/frc-code-review mentor 42            # pull request 42 (uses gh when it is installed)
```

For a one-shot teacher review, add `--non-interactive`. The review states its assumptions and
returns guiding questions and hints without waiting for replies or giving fix code.

```bash
claude -p "/frc-code-review teacher --non-interactive src/main/java/frc/robot/subsystems/Intake.java"
```

| Mode | For | What you get |
| --- | --- | --- |
| **Teacher** | A student, on their own code | It asks what the code should do, picks the two or three most important problems, asks a question that leads to each one, and lets the student make the fix. Ends with what they did well. |
| **Mentor** | A mentor or software lead | A written review with a short summary, then what the change does on the robot, then must-fix, should-fix, small things, what was done well, and scan leads it checked and dropped. |

### The scan

Every review starts from a plain Java program (`scripts/FrcReview.java`) that reads the source,
without compiling it, and lists likely problems. The same code always gives the same list, whichever
AI runs the review. The AI then confirms each one in the code before reporting it.

| Rule | Finds |
| --- | --- |
| `LOOP-BLOCK` | `Thread.sleep`, `Timer.delay` or a loop that waits on a sensor, on the robot's main thread, including through calls into other methods |
| `LOOP-CONFIG` | Motor configuration (`getConfigurator().apply`, `configure`, `setSmartCurrentLimit`, ...) applied every loop |
| `LOOP-PRINT` | `System.out.println` and friends every loop (medium confidence when inside an `if`, which may only print on a change) |
| `CAN-DUP` | Two devices of the same kind with the same CAN ID on the same bus. Alternatives that never exist together are skipped: implementations of the same IO interface (real and sim), or classes created in different branches of a `switch` on the robot type |
| `BIND-DUP` | The same button bound the same way twice |
| `CMD-NO-REQUIREMENT` | A command that drives a subsystem without requiring it: `Commands.run(...)` or `new RunCommand(...)` without the subsystem, or a `Command` class missing `addRequirements` |
| `CMD-NEVER-ENDS` | A command bound with `onTrue` that never ends (`run(...)`, no `isFinished()`, `isFinished()` returning `false`), followed through the methods that build it |
| `LOOP-ALLOC` | Hardware or stateful objects (`PIDController`, filters, profiles, `Timer`) created every loop. Phoenix 6 control requests and collections created every loop are a small thing, one finding per method |
| `MOTOR-SET-IN-PERIODIC` | A subsystem's `periodic()` sets a motor output, directly or through its own methods and IO layer. State-machine subsystems can turn this off in their team rules |
| `FLOAT-EQ` | A sensor reading or calculation compared with `==` or `!=` (comparisons with exactly zero are low confidence; deliberate change checks on tuning values are not reported) |
| `CMD-NO-STOP` | A `run(...)` command or `Command` class that sets a motor speed and never stops it when it ends, for a subsystem with no default command (low confidence; position and state setpoints, `runEnd`, `finallyDo` and later steps of a sequence count as stopping it) |
| `MECH-UNUSED` | A subsystem that is never created, or created but never used, and whose `periodic()` does nothing (small thing) |
| `CONST-MAGIC` | Bare numbers used as IDs, ports, gains or setpoints outside a constants class, one finding per class (small thing; generated and simulation code is skipped) |
| `MOTOR-NO-CURRENT-LIMIT` | A class whose motor controllers get no current limit, there or in the config and constants it applies. Generated swerve code and simulation classes are skipped |
| `MECH-NO-LIMIT` | A position mechanism (arm, elevator, pivot, wrist, hood, climber, ... by name, or one that uses position control) with no soft limit, limit switch or setpoint clamp in it, its IO classes or the configs they use (low confidence) |
| `UNITS-MIX` | A value named in degrees passed where radians are needed (`Math.sin`, `new Rotation2d(...)`, `Radians.of(...)`), or degrees and radians added, compared or assigned together (low confidence; judged from names) |
| `PHOENIX-RPM` | A value named in RPM passed directly to a Phoenix 6 `VelocityVoltage` request. Check whether the value is numeric and needs converting to rotations per second (low confidence). |
| `GEAR-RATIO-DIRECTION` | A TalonFX velocity multiplied by 60 and by a ratio documented as motor turns per mechanism turn. Verify the feedback configuration and which shaft the result describes (low confidence). |
| `API-DEPRECATED` | APIs deprecated or removed for the project's season (old REVLib `CANSparkMax`, Phoenix 5, v1 commands, `PIDCommand`, ...), with the replacement. The list is plain Markdown in the skill's `references/` folder (`api-changes.md` explains it), so a new season is a Markdown edit |
| `SWALLOWED-EXCEPTION` | Empty `catch` blocks |
| `MERGE-MARKER` | Leftover `<<<<<<<` merge-conflict markers, including in PathPlanner files |
| `VENDOR-MISMATCH` | Vendordeps from a different season than GradleRIO |

With `--base <ref>` (used automatically when reviewing a branch or pull request in mentor mode), the
scan also lists what changes on the robot: button bindings, default commands, CAN devices,
subsystems, changed constants (gains, current limits, soft limits and speeds first) and autos.
The mentor report groups these changes immediately after the summary.

**2027.** The scan reads `org.wpilib` and Commands v3 projects, including Java 25 module imports, and
knows which command loops yield. The WPILib, Phoenix 6, REVLib and AdvantageKit
lists cover their 2027 betas. PathPlannerLib and PhotonLib have no release for the WPILib beta yet, so
their lists are partial and the scan says so. Command endings, cleanup
and requirements in Commands v3 are left to the reviewing agent.

Findings in vendor helper files copied into a project unchanged (`LimelightHelpers.java`) are left
out, with a warning.

It never builds, deploys or changes your code, and never switches your branch: to review another
branch or a pull request it reads that version with `git archive`.

**Team rules.** Put your team's conventions in a `Code review rules` section of your robot
project's `AGENTS.md` or `CLAUDE.md`, where every agent already reads them. See
[`references/team-rules.md`](plugins/scream-tools/skills/frc-code-review/references/team-rules.md).

Run the scan on its own:

```bash
path/to/scream-tools/plugins/scream-tools/skills/frc-code-review/scripts/run.sh --project . --out findings.json
```

Use `--version` to print the release from the installed plugin manifest. When you copy the skill
folder by itself, the scanner labels it `frc-code-review (standalone)`.

`--ref <branch>` reviews a branch without checking it out. `--files` scopes Java findings to the selected
project-relative paths and related Java locations. Project-file findings (including vendordep season
mismatches) are always reported. Build files and vendordep JSON are accepted paths. Pass separate arguments (`--files a.java b.java`) or a
comma-separated list (`--files a.java,b.java`). Unmatched paths appear on stderr and in the JSON
warnings. If no paths match, the scanner writes a JSON error and exits with code `2`.

Exit codes are `0` for done, `2` for bad arguments, no Java sources or unknown ref, `4` for no JDK
17+, and `5` for a non-Java robot project.

## Requirements (both ways)

- A **JDK 17 or newer**. The WPILib installer already gives you one. The launcher script looks for
  the WPILib JDK first (`~/wpilib/<year>/jdk`, `~/.local/share/wpilib/<year>/jdk`,
  `C:\Users\Public\wpilib\<year>\jdk`), then `JAVA_HOME`, then `java` on your `PATH`. Set
  `FRC_VISUALIZE_JAVA` (or `FRC_REVIEW_JAVA` for frc-code-review) to force a specific `java`.
- The JDK must be at least as new as the Java your robot code uses. WPILib's own JDK always is.
- On Windows, run the launcher through Git Bash (Claude Code on Windows already uses it), or call
  `java` directly as shown below.

---

## Use with Claude Code

The slash command runs the same program, then reads the result and reports on it: framework and
counts, any warnings, and things worth a look, such as the same button bound twice, a binding whose
mechanisms it could not identify, or a mechanism no button or default command reaches. It does
not edit robot code and does not commit unless you ask.

A mentor review of a PR ends with an offer to post the report, with no automatic GitHub comments
or reviews. Publishing requires a separate, explicitly authorized action.

For Claude Code, add `Bash(/absolute/path/to/frc-code-review/scripts/run.sh *)` to
`permissions.allow` in your settings, using the actual installed path to the launcher. The skill
invokes it directly in one command, with Git operations and output reads in separate calls. If
the scan fails or permission is denied, the report opens with the reason and labels any manual
review as such.

### Install as a plugin (recommended)

In Claude Code:

```
/plugin marketplace add brsnell/scream-tools
/plugin install scream-tools@scream-tools
```

Then, in your robot project:

```
/scream-tools:frc-visualize-code
/scream-tools:frc-code-review
```

Plugin skills are namespaced by the plugin name. Claude Code may also accept the short forms
`/frc-visualize-code` and `/frc-code-review` when nothing else has those names.

### Or copy the skills into one project

Copy the folders you want from `plugins/scream-tools/skills/` into your robot project under
`.claude/skills/` (for example `.claude/skills/frc-code-review/`). They then run as
`/frc-visualize-code` and `/frc-code-review`.

---

## Use with Codex

Copy the skill folders into your robot project under `.agents/skills/` (or into
`~/.agents/skills/` to have them in every project). From your robot project:

```bash
mkdir -p .agents/skills
cp -r path/to/scream-tools/plugins/scream-tools/skills/frc-visualize-code .agents/skills/
cp -r path/to/scream-tools/plugins/scream-tools/skills/frc-code-review .agents/skills/
```

Restart Codex, then ask for a skill by name with `$frc-visualize-code` or `$frc-code-review`, or
pick it from `/skills`.

## Use with Grok

Grok reads skills from `.grok/skills/`, and also from `.claude/skills/` and `.agents/skills/`, so a
copy made for Claude Code or Codex works as is. Otherwise copy the folders to `.grok/skills/` in
your robot project (for example `.grok/skills/frc-code-review/`), then run `/frc-visualize-code` or
`/frc-code-review`.

Grok can also install plugins from Claude Code plugin marketplaces. This has not been tested with
this repository yet:

```bash
grok plugin marketplace add brsnell/scream-tools
grok plugin install scream-tools --trust
```

Use one install method per agent, or the skill may be listed twice.

---

## Use without AI

The tool itself does not use AI. It is a plain Java program, so you can run it on any laptop or
CI machine with no account, no API key and no internet connection.

### On your laptop

Clone or download this repository once, then from your robot project folder:

```bash
# macOS, Linux, or Git Bash on Windows (finds the WPILib JDK for you)
path/to/scream-tools/plugins/scream-tools/skills/frc-visualize-code/scripts/run.sh

# or anywhere, with any JDK 17+ on your PATH (works in Windows PowerShell too)
java path/to/scream-tools/plugins/scream-tools/skills/frc-visualize-code/scripts/FrcVisualize.java
```

Then open `docs/projVisu/index.html` in a browser.

| Option | Default |
| --- | --- |
| `--project DIR` | the current folder |
| `--out DIR` | `<project>/docs/projVisu` |
| `--root CLASS` | the class extending `TimedRobot` (or named `Robot`) |

Exit codes: `0` done · `2` bad arguments or no Java sources · `3` no robot entry class found
(pass `--root`) · `4` no JDK 17+ found.

### Automatically, with GitHub Actions

[`examples/github-actions/frc-visualize-code.yml`](examples/github-actions/frc-visualize-code.yml)
keeps the map in your robot repository up to date. Copy it into your robot project as
`.github/workflows/frc-visualize-code.yml`. On every push to `main` that changes robot code, it
regenerates `docs/projVisu/` and commits the result. It uses no AI and needs no secrets.

- The output is deterministic, so a push that does not change the map commits nothing.
- If `main` is protected so that only pull requests can change it, the bot's push will be
  rejected. Either allow GitHub Actions to push, or change the last step to upload
  `docs/projVisu` as a build artifact instead.
- The example uses the latest tool from `main`. To make sure the map only changes when your code
  does, pin `ref:` to a commit SHA from this repository.

**Publish it for your drive team.** With the map committed, turn on GitHub Pages in your robot
repository (Settings → Pages → Deploy from a branch → `main`, folder `/docs`). The page is then at
`https://<owner>.github.io/<repo>/projVisu/`, readable on a phone in the pits. GitHub Pages on a
private repository needs a paid GitHub plan.

---

## Develop

```bash
tests/run-tests.sh
```

This first runs `tests/check-skills.sh`, which checks that every skill follows the shared rules
that keep it working in Claude Code, Codex and Grok (see [`AGENTS.md`](AGENTS.md)), and
`tests/check-shared-model.sh`, which checks that both tools carry an identical copy of the code that
reads a robot project (the block between the `SHARED ROBOT MODEL` markers; edit both copies
together).

It then runs frc-visualize-code on the two fixture robots in `tests/fixtures/` (a Commands v2 robot
on 2026 package names and a Commands v3 robot on 2027 package names) and checks what it extracts,
that output is identical across runs, and that the page loads nothing from the network.

For frc-code-review it scans `tests/fixtures/review-bad-robot`, which has one planted problem per
rule next to look-alike code that must not be flagged, and compares the result with
`tests/fixtures/review-bad-robot.expected` exactly. `tests/fixtures/review-v3-robot` does the same
for 2027 and Commands v3 code. `tests/fixtures/review-clean-robot` is the bad robot with every
problem fixed, and must give no findings. The two versions in `tests/fixtures/review-diff` must give
exactly the behavior changes in `review-diff.expected`. The tests also cover `--files`, `--ref`,
team rules and the Java-only check. CI runs the same tests
on Linux, macOS and Windows with JDK 17, 21 and 25.

Contributions are welcome. If the tool misreads your team's code, a pull request that adds a small
fixture reproducing it is the most useful thing you can send.

## Fork it

The license is MIT: fork it and make it yours. To publish your fork as its own plugin marketplace,
change `name` and `owner` in `.claude-plugin/marketplace.json`. Teams then install it with
`/plugin marketplace add <your-org>/<your-repo>`.

## License

[MIT](LICENSE)
