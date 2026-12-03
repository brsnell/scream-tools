## Summary

PR #2 adds a practice shooter and automatic intake. Before the next spin-up, correct the shooter addressing and speed conversions and make the intake command safe to interrupt.

## What this changes on the robot

- A starts the shooter and automatic pickup, B stops the shooter, and holding X collects until the beam break sees a piece.
- The flywheel uses a saved setpoint when available and defaults to 3000 RPM. A SparkMax drives the intake on CAN ID 12.

## Must fix before the next match

- `Constants.java:15–16` gives both shooter controllers CAN ID 10, so the code cannot address the follower independently. Assign distinct IDs matching the two controllers.
- `Shooter.java:49,54` sends flywheel RPM as motor rotations per second and multiplies the measured speed by the reduction on readback. With 1.5 motor turns per flywheel turn, 3000 flywheel RPM should command 75 motor rps, and 75 motor rps should read back as 3000 RPM.
- `AutoIntake.java:24,34` blocks the scheduler for 250 ms each time it sees a seated piece because the command never finishes. Implement the seating delay with a nonblocking timer and finish when it expires.
- `AutoIntake.java:10–17` starts the roller without requiring the intake or stopping it on interruption, so X can compete for the motor and cancellation can leave it running. Add the requirement and stop the roller in `end()`.
- `Shooter.java:72,77` reapplies follower configuration every loop, adding CAN traffic and risking scheduler delays. Apply it once during initialization.
- `vendordeps/REVLib.json:4–5` selects REVLib 2025 for a GradleRIO 2026 project, risking an incompatible build. Install the matching 2026 vendordep.

## Should fix

- `Shooter.java:21–34` configures neither Kraken with a mechanism-specific current limit. Set limits for both motors appropriate to the flywheel and its wiring.
- `RobotContainer.java:19–21` binds two actions independently to A. Give pickup its own control if the driver needs it separately, or express the intended pair in one binding.
- `Shooter.java:58` requires an exact match to a noisy speed measurement. Compare the absolute error with the existing 100 RPM tolerance.
- `Shooter.java:63–67` silently falls back to the default when the tuning file is unreadable or malformed. Report the fallback once so the operator knows which target is active.
- `Shooter.java:78` prints speed every scheduler tick. Use rate-limited telemetry to keep the console readable.

## Small things

- `Shooter.java:31–32` embeds the two tuning gains in the constructor. Name them alongside the other shooter constants.

## Done well

- `Intake.java:26–29,49–52` configures the 35 A limit once and uses a subsystem command with guaranteed roller cleanup on the X binding.
- `Shooter.java:34,38` expresses the opposed follower directly in Phoenix and documents how the spin-up command chooses its target.
- The author describes a practice-bot pickup test, and the five commits separate dependency setup, mechanisms, command logic and driver integration.

I can write this to `CODE-REVIEW.md` or post it as a review on PR #2 if you want.
