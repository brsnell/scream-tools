# Team rules for frc-code-review

A team keeps its review rules in its **robot project's** `AGENTS.md` or `CLAUDE.md`. These are the
files coding agents already read: Codex and Grok read `AGENTS.md`, Claude Code reads `CLAUDE.md`. A
team that uses several agents keeps the rules in `AGENTS.md` and puts the line `@AGENTS.md` in
`CLAUDE.md`.

Add a section headed `Code review rules`. Everything in it is applied by the reviewer as the team's
rules. An optional `scream-review` block holds settings the scan also reads.

## Example

````markdown
## Code review rules

```scream-review
raise: CAN-DUP, SWALLOWED-EXCEPTION   # treat these as must-fix
ignore: LOOP-PRINT                    # we print on purpose in test mode
```

- Constants are UPPER_SNAKE_CASE with no `k` prefix.
- Angles are radians in code; degrees only on the dashboard.
- Every mechanism has a `State` enum with `IDLE` and `TESTING`, and one main command that switches
  on the state.
- Motors are set only from commands, never from a subsystem's `periodic()`.
- Hardware goes through our wrappers (`TalonFXMotor`, `LimitSwitch`), not raw vendor classes.
````

## Settings the scan reads

| Setting | Meaning |
| --- | --- |
| `raise: RULE, RULE` | Report these rules as must-fix. |
| `ignore: RULE, RULE` | Do not report these rules. |

Rule IDs are listed in `rulesChecked` in the scan's output. If both `AGENTS.md` and `CLAUDE.md`
have a `scream-review` block and set the same setting differently, `AGENTS.md` wins and the scan
adds a warning.

## How rules show up in a review

Findings that come only from a team rule are labelled ("team rule: constants have no `k`
prefix"), so students can tell team conventions from problems that would affect the robot. Without
team rules, the reviewer does not comment on style choices that teams disagree on.
