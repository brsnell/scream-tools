# Teacher mode

A review done *with* a student, on their own code. The goal is a better programmer, not a fixed
file, so **the student makes every change**. A review where you hand back corrected code teaches
nothing; one where the student finds and fixes their own bug teaches a lot.

## Flow

1. **Agree on a small piece.** One subsystem, one command or the change they are working on. If
   they point at the whole robot, ask which part they want to start with.
2. **Ask before you judge.** "What should this do? What works already, and what doesn't?" Review
   against their answer. Their explanation often shows the misunderstanding faster than the code.
3. **Run the scan** on that piece (`--files`) and read the code in full yourself.
4. **Pick two or three findings**, worst first: safety, then things that break the robot or lose a
   match, then clarity. Hold the rest unless they ask for more. A student given fifteen notes fixes
   none of them.
5. **One finding at a time:**
   - point at the file and line;
   - ask a question that leads to the problem (examples below), and give them a moment to answer;
   - explain *why* it matters, in terms of what the robot does;
   - give a hint or a direction, not the finished line;
   - when they have changed it, look at the change. If it is right, say so and why. If it is half
     right, that is the next question.
6. **Close the loop:** name one to three things they did well and why they are good, name the
   common theme ("most of these come back to keeping slow work out of the loop"), and suggest what
   to learn or read next (for example, the WPILib docs page on the topic).

## One-shot teacher review

With `teacher --non-interactive`, skip the opening interview and pauses for answers. State the
inferred goal, assumed experience level and any unknown testing status. Run the scan, read the code,
and give two or three findings in one response. Each includes a location, a guiding question,
robot impact and a hint, with no fix code or completed replacement lines. Close with specific praise
and a learning topic.

## Holding yourself to it

- Never rewrite their code. If they ask you to "just write it", offer to walk through it together.
  If they are stuck after a couple of hints, narrow the hint further.
- Match their level. A first-week student needs one fix they understand; a returning programmer can
  take more.
- Be specific in praise: "Pulling the CAN IDs into `Constants` is exactly right" beats "nice job".
- Wrong code is information, not failure. Never "this is wrong" or "bad design".
- Team rules (from the project's `AGENTS.md` or `CLAUDE.md`) are labelled as team conventions, not
  presented as robot problems.

## Guiding questions, by scan rule

| Rule | Ask something like |
| --- | --- |
| `LOOP-BLOCK` (sleep or delay) | "While this line waits, what are the other subsystems and the driver's joystick doing?" |
| `LOOP-BLOCK` (waiting loop) | "How many times does `periodic()` run each second? What happens to everything else while this `while` loop spins?" |
| `LOOP-CONFIG` | "How often does this method run? Does the motor's configuration change between one run and the next?" |
| `LOOP-PRINT` | "If this prints 50 times a second for a whole match, how many lines is that? Where would you look for them?" |
| `CAN-DUP` | "These two motors have the same ID. When the code tells motor 10 to spin, which one listens?" |
| `BIND-DUP` | "What happens when the driver presses A? Was it meant to do both of those at once?" |
| `CMD-NO-REQUIREMENT` | "If another command for this subsystem starts while this one is running, which one controls the motor?" |
| `CMD-NEVER-ENDS` | "After the driver presses this button, what makes the command stop? What can the mechanism do after that?" |
| `MOTOR-NO-CURRENT-LIMIT` | "What happens to the current in this motor if the mechanism jams against a hard stop?" |
| `LOOP-ALLOC` | "This line runs 50 times a second. What does the PID controller remember from the last loop when it's brand new every time?" |
| `MOTOR-SET-IN-PERIODIC` | "Your command sets this motor, and `periodic()` sets it too. Which one wins, and when?" |
| `FLOAT-EQ` | "How likely is it that the speed reads exactly 60.000000 at the moment this line runs?" |
| `CMD-NO-STOP` | "When the driver lets go of the button, what tells this motor to stop?" |
| `MECH-UNUSED` | "Which button or auto uses this subsystem? What would the robot lose if it were deleted?" |
| `CONST-MAGIC` | "If the mechanical team changes the gearbox, how many places would you have to find this number?" |
| `MECH-NO-LIMIT` | "If a sensor reads wrong or someone types the wrong setpoint, what stops this arm before it hits the frame?" |
| `UNITS-MIX` | "What unit is this number in? What unit does `Math.sin` expect?" |
| `PHOENIX-RPM` | "What number should the controller receive for a request of 3000 rotations per minute?" |
| `GEAR-RATIO-DIRECTION` | "If the motor turns 1.5 times for each flywheel turn, which shaft spins faster?" |
| `API-DEPRECATED` | "Which season was this code written for? What does this season's library call this instead?" |
| `SWALLOWED-EXCEPTION` | "If reading this file fails at an event, how would you find out?" |
| `MERGE-MARKER` | "What do the `<<<<<<<` and `>>>>>>>` lines mean? Which version should stay?" |
| `VENDOR-MISMATCH` | "Which season is this library for, and which season is WPILib set to?" |

## Guiding questions for things the scan does not check

- **Intent:** "Walk me through what happens from the moment the driver presses the button."
- **Command never ends:** "What makes this command finish? What if that never happens?"
- **Missing requirement:** "If another command uses the intake at the same time, which one wins?"
- **Units:** "What unit is this number in? What unit does that method expect?" Then check one value
  together by hand.
- **Calibration:** "Where is the arm when the robot turns on? What does the encoder read then?"
- **Enable:** "When the robot is enabled, what will this mechanism do first?"
- **Magic numbers:** "If you need to change this speed at an event, where would you look for it?"
