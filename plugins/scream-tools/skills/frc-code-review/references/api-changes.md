# API changes by season

Last checked: 2026-12-03 · Covers seasons up to: 2026

This file is read by the scan (`API-DEPRECATED`) and by the agent. Each library has its own file,
listed below; this one explains the format.

| File | Library |
| --- | --- |
| `references/wpilib.md` | WPILib and the command framework |
| `references/ctre-phoenix.md` | CTRE Phoenix 5 and Phoenix 6 |
| `references/rev.md` | REVLib |
| `references/pathplanner.md` | PathPlannerLib |
| `references/photonvision.md` | PhotonLib |
| `references/advantagekit.md` | AdvantageKit |

## Table format

Each library file has a `Covers seasons up to:` line and one table with these columns:

| Column | Meaning |
| --- | --- |
| Match | What to look for: `import <prefix>` (an import starting with it), `type <Name>` (a library class used as a type, created, or extended), `call <name>` (a method call), or `name <Name>` (any use of a field or constant with that name). |
| Requires import | Only match in files that import something starting with this (so `call burnFlash` matches REV code only). `—` for none. |
| Deprecated | First season it is deprecated (still builds, with a warning). `—` if it went straight to removed. |
| Removed | First season it no longer exists (will not build). `—` if not removed yet. |
| Use instead | The replacement, shown in the finding. |

A project's season comes from its GradleRIO version. An entry is reported only when the project's
season is at or after the entry's Deprecated (or Removed) season. A removed API is must-fix (the
code will not build); a deprecated one is should-fix.

To update for a new season, add rows and change `Last checked` and `Covers seasons up to`. If a
project's season is newer than a file covers, the scan says so in a warning instead of guessing.
Only add rows you have checked in the library's release notes or API docs.
