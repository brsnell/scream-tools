#!/usr/bin/env bash
# Runs frc-visualize-code on the fixture robots and checks what it extracts.
# Usage: tests/run-tests.sh            (needs a JDK 17+; uses the same JDK search as the skill)
set -euo pipefail

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
run="$repo/plugins/scream-tools/skills/frc-visualize-code/scripts/run.sh"
fixtures="$repo/tests/fixtures"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# Every skill must stay usable in Claude Code, Codex and Grok (rules in AGENTS.md).
"$repo/tests/check-skills.sh"
# Both tools must read robot projects the same way.
"$repo/tests/check-shared-model.sh"

pass=0
fail=0
check() { # description, file, fixed string expected in it
  if grep -qF -- "$3" "$2"; then pass=$((pass + 1)); else
    fail=$((fail + 1)); echo "FAIL: $1"; echo "      expected to find: $3"; fi
}
check_not() {
  if grep -qE -- "$3" "$2"; then
    fail=$((fail + 1)); echo "FAIL: $1"; echo "      did not expect: $3"; else pass=$((pass + 1)); fi
}

for fx in v2-command-robot v3-mechanism-robot; do
  "$run" --project "$fixtures/$fx" --out "$work/$fx" > "$work/$fx.log" 2>&1 || {
    echo "FAIL: tool exited non-zero on $fx"; cat "$work/$fx.log"; exit 1; }
  for f in index.html structure.svg structure-full.svg structure.json; do
    [ -s "$work/$fx/$f" ] && pass=$((pass + 1)) || { fail=$((fail + 1)); echo "FAIL: $fx missing $f"; }
  done
  # Offline: the page must not load anything from the network.
  check_not "$fx page loads no external scripts" "$work/$fx/index.html" '<script[^>]+src=|<link[^>]+href="https?:'
  # Deterministic: a second run gives byte-identical output.
  "$run" --project "$fixtures/$fx" --out "$work/$fx-again" > /dev/null 2>&1
  if diff -r "$work/$fx" "$work/$fx-again" > /dev/null; then pass=$((pass + 1)); else
    fail=$((fail + 1)); echo "FAIL: $fx output differs between two runs"; fi
done

j="$work/v2-command-robot/structure.json"
check "v2 framework detected" "$j" '"commandFramework": "Commands v2"'
check "v2 namespace detected" "$j" '"wpilibNamespace": "edu.wpi.first (2026 and earlier)"'
check "v2 WPILib version read" "$j" '"wpilibVersion": "2026.1.1"'
check "v2 team number read" "$j" '"teamNumber": "9999"'
check "v2 root is Robot" "$j" '"root": "frc.robot.Robot"'
check "v2 SubsystemBase subclass is a subsystem" "$j" '"category": "subsystem"'
check "v2 Command subclass is a command" "$j" '"id": "frc.robot.commands.ScoreCommand"'
check "v2 Xbox port resolved through a constant" "$j" '"port": "0"'
check "v2 Joystick port resolved" "$j" '"port": "1"'
check "v2 composed trigger" "$j" '"trigger": "b + leftBumper"'
check "v2 toggle binding" "$j" '"binding": "toggleOnTrue"'
check "v2 JoystickButton binding" "$j" '"trigger": "button 3"'
check "v2 custom Trigger binding" "$j" '"trigger": "custom: intake::hasPiece"'
check "v2 static factory followed to its subsystems" "$j" '"Autos.scoreAndBackUp"'
check "v2 default command found" "$j" '"mechanismField": "drivetrain"'
check "v2 nested IO class is a mechanism part" "$j" '"category": "subsystem-part"'

j="$work/v3-mechanism-robot/structure.json"
check "v3 framework detected" "$j" '"commandFramework": "Commands v3"'
check "v3 namespace detected" "$j" '"wpilibNamespace": "org.wpilib (2027+)"'
check "v3 Mechanism implementer is a subsystem" "$j" '"id": "org.example.robot.mechanisms.Elevator"'
check "v3 negated trigger" "$j" '"trigger": "start + not back"'
check "v3 face button hint" "$j" '"triggerHint": "faceDown = south face button (A on Xbox)"'
check "v3 port from same-class constant" "$j" '"port": "0"'
check "v3 superstructure command reaches both mechanisms" "$j" '"Superstructure.scoreHigh"'
check "v3 default command set inside the mechanism" "$j" '"mechanism": "org.example.robot.mechanisms.Shooter"'

# ---------------------------------------------------------------------------------------------
# frc-code-review scan
# ---------------------------------------------------------------------------------------------
review="$repo/plugins/scream-tools/skills/frc-code-review/scripts/run.sh"

skill="$repo/plugins/scream-tools/skills/frc-code-review"
check "review workflow: narrow scan permission is documented" "$repo/README.md" \
  'Bash(/absolute/path/to/frc-code-review/scripts/run.sh *)'
check "review workflow: scan failure is explicit" "$skill/SKILL.md" 'Scan did not run: <reason>'
scan_command=$(awk '/^"\/absolute\/path\/to\/frc-code-review\/scripts\/run.sh"/ { print }' "$skill/SKILL.md")
if [ -n "$scan_command" ] && [[ ! "$scan_command" =~ [\;\|\&\$\`\\] ]]; then
  pass=$((pass + 1))
else
  fail=$((fail + 1)); echo "FAIL: review workflow needs a single literal scan command"
fi

check "review workflow: batch teacher invocation is documented" "$repo/README.md" \
  'claude -p "/frc-code-review teacher --non-interactive'
check "review workflow: teacher continues without waiting" "$skill/SKILL.md" \
  'state the assumptions and continue in the same response'
check "review workflow: batch teacher gives questions and hints without fixes" \
  "$skill/references/teacher-mode.md" 'no fix code or completed replacement lines'

check "review workflow: PR praise reads description and history" "$skill/SKILL.md" \
  'gh pr view <n> --json title,body,baseRefName,baseRefOid,commits'
check "review workflow: mentor checks hardware and API documentation for praise" \
  "$skill/SKILL.md" 'Follower control requests and Javadoc on changed public methods'
check "review workflow: praise covers authored PR description and commit scope" \
  "$skill/SKILL.md" 'Check whether the commits separate coherent changes'

check "review workflow: mentor has a two-block fix-code limit" "$skill/SKILL.md" \
  'at most two fenced fix code blocks in the entire report'
check "review workflow: mentor report has a line budget" "$skill/SKILL.md" '60 lines or fewer'
mentor_fixture="$fixtures/mentor-pr-report.md"
expected_headings='Summary
What this changes on the robot
Must fix before the next match
Should fix
Small things
Done well'
# Check the written template and example, independently of any live model output.
tr -d '\r' < "$skill/SKILL.md" | awk '
  /^### Mentor mode$/ { mentor = 1; next }
  mentor && /^```$/ { if (template) exit; template = 1; next }
  template && NF && !/^(- )?</ { print }
' > "$work/template-headings"
tr -d '\r' < "$mentor_fixture" | awk '
  /^ *```/ { code = !code; next }
  !code && /^ *#+[[:space:]]/ { sub(/^ *#+[[:space:]]+/, ""); print; next }
  !code && /^ *\*\*/ { sub(/^ *\*\*/, ""); sub(/\*\*.*/, ""); print }
' > "$work/fixture-headings"
for headings in "$work/template-headings" "$work/fixture-headings"; do
  if [[ "$(cat "$headings")" == "$expected_headings" ]]; then
    pass=$((pass + 1))
  else
    fail=$((fail + 1)); echo "FAIL: unexpected mentor sections or order in ${headings##*/}"
  fi
done
# Join wrapped prose so splitting a forbidden instruction across lines cannot hide it.
for report in "$skill/SKILL.md" "$mentor_fixture"; do
  normalized="$work/$(basename "$report").txt"
  awk '{ printf "%s ", tolower($0) }' "$report" | tr -s '[:space:]' ' ' > "$normalized"
  check_not "mentor guidance and fixture omit the dropped-leads label" "$normalized" 'checked and fine'
done
check_not "mentor fixture avoids speculative deployment checks" "$work/mentor-pr-report.md.txt" \
  'check (that )?the deployed code (matches|was) this branch'
check "mentor guidance requires code evidence for a deployment check" "$work/SKILL.md.txt" \
  'do not say "check that the deployed code matches this branch" unless the reviewed code itself shows a reason'
check "mentor guidance drops items built on uncertainty" "$work/SKILL.md.txt" \
  'do not add an item the reviewed code does not raise, or one built on uncertainty'
check "mentor guidance keeps API uncertainty inside a finding" "$work/SKILL.md.txt" \
  'never add a separate item just to say you are unsure'
check_not "mentor fixture has no speculative follow-ups" "$work/mentor-pr-report.md.txt" \
  "(i'm|i am) not (certain|sure)|look into whether"
check "mentor guidance forbids lead counts in the report" "$work/SKILL.md.txt" \
  'do not count leads or say they were all checked, kept or confirmed'
check_not "mentor fixture has no lead accounting" "$work/mentor-pr-report.md.txt" \
  '[0-9]+ leads|all (of the )?leads|all [0-9]+ (stand|were kept|are confirmed)'
check "mentor guidance limits the report to the template sections" "$work/SKILL.md.txt" \
  'do not add headings beyond the six above'
check "mentor guidance names the interruption effect" "$work/SKILL.md.txt" \
  'name what keeps running if the command is interrupted'
check "mentor fixture explains missing cleanup and its effect" "$work/mentor-pr-report.md.txt" \
  'has no `end()` cleanup, so interrupting it leaves the intake roller running'
if awk 'END { exit !(NR > 0 && NR <= 60) }' "$mentor_fixture"; then
  pass=$((pass + 1))
else
  fail=$((fail + 1)); echo "FAIL: mentor fixture must fit in 60 lines including blank lines"
fi

check "review workflow: closing line offers an optional PR review" "$skill/SKILL.md" \
  'post it as a review on PR #<number> if you want.'
check "review workflow: publishing requires separate authorization" "$repo/README.md" \
  'Publishing requires a separate, explicitly authorized action.'
check_not "review workflow: the skill has no GitHub publishing command" "$skill/SKILL.md" \
  'gh pr (review|comment)'

# Prints "RULE file:line" for each finding in a findings JSON (not the related locations).
finding_list() {
  tr -d '\r' < "$1" | awk '
    /"rule": "/ { r = $0; sub(/.*"rule": "/, "", r); sub(/".*/, "", r); want = 1; next }
    want && /"file": "/ { f = $0; sub(/.*"file": "/, "", f); sub(/".*/, "", f); next }
    want && /"line": / { l = $0; sub(/.*"line": /, "", l); sub(/[^0-9].*/, "", l); print r " " f ":" l; want = 0 }
  ' | LC_ALL=C sort
}
expect() { # description, expected file, actual file (line endings ignored: Windows checks out CRLF)
  tr -d '\r' < "$2" > "$work/want.txt"; tr -d '\r' < "$3" > "$work/got.txt"
  if diff "$work/want.txt" "$work/got.txt" > "$work/diff.txt"; then pass=$((pass + 1)); else
    fail=$((fail + 1)); echo "FAIL: $1"; sed 's/^/      /' "$work/diff.txt"; fi
}
expect_code() { # description, expected exit code, command...
  local want="$2"; shift 2
  set +e; "$@" > "$work/out.txt" 2>&1; local got=$?; set -e
  if [ "$got" -eq "$want" ]; then pass=$((pass + 1)); else
    fail=$((fail + 1)); echo "FAIL: $1 (exit $got, expected $want)"; sed 's/^/      /' "$work/out.txt"; fi
}

bad="$fixtures/review-bad-robot"
"$review" --project "$bad" --out "$work/bad.json" 2> "$work/bad.log" || {
  echo "FAIL: review scan exited non-zero"; cat "$work/bad.log"; exit 1; }
manifest="$repo/plugins/scream-tools/.claude-plugin/plugin.json"
version=$(sed -n 's/^  "version": "\([^"]*\)",$/\1/p' "$manifest")
check "review: scan banner uses the plugin version" "$work/bad.log" "frc-code-review $version:"
check "review: JSON uses the plugin version" "$work/bad.json" "\"tool\": \"frc-code-review $version\""
"$review" --version > "$work/version.txt"
check "review: --version uses the plugin version" "$work/version.txt" "frc-code-review $version"
finding_list "$work/bad.json" > "$work/bad.txt"
expect "review: every planted problem found, nothing else" "$fixtures/review-bad-robot.expected" "$work/bad.txt"
"$review" --project "$bad" --out "$work/bad2.json" 2> /dev/null
if cmp -s "$work/bad.json" "$work/bad2.json"; then pass=$((pass + 1)); else
  fail=$((fail + 1)); echo "FAIL: review output differs between two runs"; fi
"$review" --project "$fixtures/review-velocity" --out "$work/velocity.json" 2> /dev/null
finding_list "$work/velocity.json" | awk '/^(GEAR-RATIO-DIRECTION|PHOENIX-RPM) /' > "$work/velocity.txt"
expect "review: RPM and ratio leads, with correct conversions left alone" \
  "$fixtures/review-velocity.expected" "$work/velocity.txt"
check "review: season read" "$work/bad.json" '"season": "2026"'
check "review: related location for a call chain" "$work/bad.json" '"note": "called from Shooter.periodic"'
check "review: an endless command that requires nothing is high confidence" "$work/bad.json" \
  'It requires no subsystem, so no other command can interrupt it'
check "review: inline commands missing a requirement are grouped per method" "$work/bad.json" \
  '2 inline commands here drive Shooter'
check "review: garbage made every loop is a small thing, grouped per method" "$work/bad.json" \
  'also creates a new ArrayList every loop'
check "review: a motor set from periodic() points at where the motor is set" "$work/bad.json" \
  'sets the motor: motor.setVoltage'
check "review: findings in a vendored LimelightHelpers.java are left out" "$work/bad.json" \
  'Findings in LimelightHelpers.java were left out'
check "review: bare numbers are one small finding per class" "$work/bad.json" \
  '5 bare numbers are used as an ID, port, gain or setpoint in Intake'
check "review: run(...) commands without a stop are grouped per class" "$work/bad.json" \
  '3 run(...) commands in RobotContainer'
"$review" --project "$fixtures/review-command-cleanup" --out "$work/cleanup.json" 2> /dev/null
finding_list "$work/cleanup.json" | awk '/^CMD-NO-STOP /' > "$work/cleanup.txt"
printf 'CMD-NO-STOP src/main/java/frc/robot/Roller.java:15\n' > "$work/cleanup.expected"
expect "review: inline cleanup is recognized, separately composed cleanup remains a lead" \
  "$work/cleanup.expected" "$work/cleanup.txt"
check "review: no-stop lead explains composition limits" "$work/cleanup.json" \
  'Check finallyDo or end() on the composed command'
check "review: removed APIs from one library are one must-fix finding" "$work/bad.json" \
  '5 APIs used here were removed, so this code will not build for season 2026'
check "review: a removed API names its replacement" "$work/bad.json" \
  'LoggedDashboardNumber was removed in 2026, so this code will not build for season 2026. Use instead: LoggedNetworkNumber'
check "review: a deprecated API names its removal year when known" "$work/bad.json" \
  'PIDCommand is deprecated since 2025 and is removed in 2027'
check "review: degrees passed where radians are needed" "$work/bad.json" \
  'tan(launchAngleDegrees) needs radians'
check "review: degrees and radians combined" "$work/bad.json" \
  'combines a value named in degrees with one named in radians'

# 2027: org.wpilib, Commands v3 and the renamed 2027 APIs.
"$review" --project "$fixtures/v3-mechanism-robot" --out "$work/v3.json" 2> /dev/null
finding_list "$work/v3.json" > "$work/v3.txt"
: > "$work/empty.expected"
expect "review: a clean Commands v3 robot has no findings" "$work/empty.expected" "$work/v3.txt"
check "review: an alpha WPILib release is warned about" "$work/v3.json" 'an alpha release'
v3="$fixtures/review-v3-robot"
"$review" --project "$v3" --out "$work/review-v3.json" 2> /dev/null
finding_list "$work/review-v3.json" > "$work/review-v3.txt"
expect "review: 2027 planted problems found, correct coroutines left alone" \
  "$fixtures/review-v3-robot.expected" "$work/review-v3.txt"
check "review: module imports count as Commands v3" "$work/review-v3.json" '"commandFramework": "Commands v3"'
check_not "review: module imports parse on every JDK" "$work/review-v3.json" 'Parse errors'
check "review: Commands v3 limits are stated" "$work/review-v3.json" 'do not check Commands v3 code'
check_not "review: a beta WPILib release gets no alpha warning" "$work/review-v3.json" 'an alpha release'
check "review: a loop that never yields names the coroutine fix" "$work/review-v3.json" \
  'Call coroutine.yield() in the loop'
check "review: 2027 vendordep season read" "$work/review-v3.json" '"wpilibYear": "2026"'
# 2027 beta vendordeps name the season wpilibVersion.
cp -R "$fixtures/review-clean-robot" "$work/beta-vendor"
printf '{\n  "fileName": "REVLib.json",\n  "name": "REVLib",\n  "version": "2027.0.0-beta-1",\n  "wpilibVersion": "2027.1-1"\n}\n' \
  > "$work/beta-vendor/vendordeps/REVLib.json"
"$review" --project "$work/beta-vendor" --out "$work/beta-vendor.json" 2> /dev/null
finding_list "$work/beta-vendor.json" > "$work/beta-vendor.txt"
printf 'VENDOR-MISMATCH vendordeps/REVLib.json:1\n' > "$work/beta-vendor.expected"
expect "review: a 2027 beta vendordep in a 2026 project is found" "$work/beta-vendor.expected" "$work/beta-vendor.txt"
check "review: 2027 beta vendordep season read" "$work/beta-vendor.json" \
  'REVLib 2027.0.0-beta-1 is for the 2027 season'
cp -R "$fixtures/v3-mechanism-robot" "$work/beta-match"
mkdir -p "$work/beta-match/vendordeps"
cp "$work/beta-vendor/vendordeps/REVLib.json" "$work/beta-match/vendordeps/"
"$review" --project "$work/beta-match" --out "$work/beta-match.json" 2> /dev/null
finding_list "$work/beta-match.json" > "$work/beta-match.txt"
expect "review: a 2027 beta vendordep in a 2027 project is fine" "$work/empty.expected" "$work/beta-match.txt"
check "review: renamed motor call names its replacement" "$work/review-v3.json" 'motor set(...) was removed in 2027, so this code will not build for season 2027. Use instead: setThrottle(...)'
check "review: renamed robot method names its replacement" "$work/review-v3.json" \
  'autonomousInit() was removed in 2027, so WPILib never calls it (and with @Override this code will not build) for season 2027. Use instead: autonomousStart()'
check "review: SPARKs on different 2027 buses do not clash" "$work/review-v3.json" \
  '2 REV motor controllers use CAN ID 5 on CAN bus \"CANPort.CAN_S0\"'
check_not "review: a vendor library still in alpha is not called covered" "$work/review-v3.json" 'wpilib\.md \(up to'
check "review: vendor references are listed as not covering 2027" "$work/review-v3.json" \
  'pathplanner.md (up to 2026), photonvision.md (up to 2026)'
check_not "review: vendor references checked against a 2027 beta are not listed" "$work/review-v3.json" \
  '(ctre-phoenix|rev|advantagekit)\.md \(up to'
check "review: 2027 AdvantageKit removals name WPILib tunables" "$work/review-v3.json" \
  'LoggedNetworkNumber (removed 2027; use WPILib'
check "review: 2027 Phoenix 6 renames are found" "$work/review-v3.json" \
  'getPigeon2(...) was removed in 2027, so this code will not build for season 2027. Use instead: getPigeon()'
check "review: 2027 REVLib removals are found" "$work/review-v3.json" \
  'Presets (removed 2027; use the MotorPreset'
check "review: disable() on a motor is gone in 2027" "$work/review-v3.json" 'motor disable(...) was removed in 2027'
check "review: a mechanism without limits" "$work/bad.json" \
  'ClimberPracticeBot looks like a position mechanism'
check_not "review: a soft limit set in a constants config counts" "$work/bad.json" \
  'ClimberCompBot looks like a position mechanism'
check_not "review: wheelRadius is not radians" "$work/bad.json" 'wheelRadius'
# Java 17 on Windows reads a script as Cp1252, so a non-ASCII character in code (such as "\u2014"
# written as the character itself) is garbled there, or fails to match UTF-8 reference files.
# Code in both scripts must be ASCII; use \u escapes. Comments may use any character.
nonascii=$(for f in "$repo/plugins/scream-tools/skills/frc-code-review/scripts/FrcReview.java" \
    "$repo/plugins/scream-tools/skills/frc-visualize-code/scripts/FrcVisualize.java"; do
  awk -v f="$(basename "$f")" '!/^[ \t]*(\/\/|\*|\/\*)/ { print f ":" FNR ": " $0 }' "$f"; done \
  | LC_ALL=C grep '[^ -~	]' || true)
if [ -z "$nonascii" ]; then pass=$((pass + 1)); else
  fail=$((fail + 1)); echo "FAIL: non-ASCII character in script code (use a \\u escape)"; echo "$nonascii" | sed 's/^/      /'; fi
# Every row of every API table in references/ must have a known match kind and 4-digit years.
refs="$repo/plugins/scream-tools/skills/frc-code-review/references"
bad_rows=$(for f in "$refs"/*.md; do tr -d '\r' < "$f" | awk -v f="$(basename "$f")" '
  /^\| Match \| Requires import \|/ { t = 1; next }
  !/^\|/ { t = 0; next }
  t && !/^\| ---/ {
    n = split($0, c, "|")
    m = c[2]; gsub(/[` ]/, " ", m); sub(/^ +/, "", m)
    d = c[4]; r = c[5]; gsub(/[ `]/, "", d); gsub(/[ `]/, "", r)
    ok = (n == 7) && m ~ /^(import|type|call|name|motor|override) [A-Za-z0-9_.]+ *$/ \
      && (d == "—" || d ~ /^[0-9][0-9][0-9][0-9]$/) && (r == "—" || r ~ /^[0-9][0-9][0-9][0-9]$/) && !(d == "—" && r == "—")
    if (!ok) print f ": " $0
  }'; done)
rows=$(cat "$refs"/*.md | tr -d '\r' | grep -c '^| `' || true)
if [ -z "$bad_rows" ] && [ "$rows" -gt 30 ]; then pass=$((pass + 1)); else
  fail=$((fail + 1)); echo "FAIL: API reference rows malformed (or too few: $rows)"; echo "$bad_rows" | sed 's/^/      /'; fi
check "review: alternative IO classes sharing a CAN ID are not reported" "$work/bad.json" \
  'shared only by alternative implementations'
# A print inside an if (printed only on a change) is a medium-confidence lead, not a high one.
if python3 - "$work/bad.json" <<'PY' 2>/dev/null || jq -e '[.findings[] | select(.rule == "LOOP-PRINT")
    | {(.line|tostring): .confidence}] | add | .["55"] == "medium" and .["52"] == "high"' "$work/bad.json" > /dev/null 2>&1
import json, sys
c = {f["line"]: f["confidence"] for f in json.load(open(sys.argv[1]))["findings"] if f["rule"] == "LOOP-PRINT"}
sys.exit(0 if c.get(55) == "medium" and c.get(52) == "high" else 1)
PY
then pass=$((pass + 1)); else fail=$((fail + 1)); echo "FAIL: review: guarded print should be medium confidence"; fi

for fx in v2-command-robot v3-mechanism-robot; do
  "$review" --project "$fixtures/$fx" --out "$work/clean-$fx.json" 2> /dev/null
  finding_list "$work/clean-$fx.json" > "$work/clean-$fx.txt"
  expect "review: clean fixture $fx has no findings" /dev/null "$work/clean-$fx.txt"
done

# The bad robot with every planted problem fixed: a finding here is a false alarm.
clean="$fixtures/review-clean-robot"
"$review" --project "$clean" --out "$work/clean.json" 2> /dev/null
finding_list "$work/clean.json" > "$work/clean.txt"
expect "review: the clean robot has no findings" /dev/null "$work/clean.txt"
check "review: the clean robot's CAN IDs were read" "$work/clean.json" 'shared only by alternative implementations'
# Every rule needs a planted case (an expected finding) and a "clean: RULE" case in the clean robot.
tr -d '\r' < "$work/clean.json" | sed -n 's/^ *"id": "\([A-Z-]*\)",*$/\1/p' | LC_ALL=C sort > "$work/rules.txt"
cat "$fixtures/review-bad-robot.expected" "$fixtures/review-velocity.expected" \
  | tr -d '\r' | cut -d' ' -f1 | LC_ALL=C sort -u > "$work/planted-rules.txt"
grep -rhoE 'clean: [A-Z-]+(, [A-Z-]+)*' "$clean" | sed 's/^clean: //' | tr -d ' ' | tr ',' '\n' \
  | LC_ALL=C sort -u > "$work/clean-rules.txt"
expect "review: every rule has a planted case" "$work/rules.txt" "$work/planted-rules.txt"
expect "review: every rule has a clean case" "$work/rules.txt" "$work/clean-rules.txt"

# --files scopes Java findings while retaining project-file findings.
"$review" --project "$bad" --files src/main/java/frc/robot/subsystems/Shooter.java \
  --out "$work/files.json" 2> /dev/null
finding_list "$work/files.json" > "$work/files.txt"
grep -E 'Shooter\.java|^(VENDOR-MISMATCH|MERGE-MARKER) ' "$fixtures/review-bad-robot.expected" > "$work/files.expected"
expect "review: --files limits findings" "$work/files.expected" "$work/files.txt"

shooter=src/main/java/frc/robot/subsystems/Shooter.java
intake=src/main/java/frc/robot/subsystems/Intake.java
robot=src/main/java/frc/robot/Robot.java
typo=src/main/java/frc/robot/subsystems/Shootr.java
"$review" --project "$bad" --files "$shooter" "$intake" "$robot" \
  --out "$work/files-separate.json" 2> /dev/null
finding_list "$work/files-separate.json" > "$work/files-separate.txt"
check "review: separate paths include the second file" "$work/files-separate.txt" "LOOP-BLOCK $intake:47"
"$review" --project "$bad" --files "./$shooter , $intake" "$robot" \
  --out "$work/files-comma.json" 2> /dev/null
finding_list "$work/files-comma.json" > "$work/files-comma.txt"
expect "review: comma-separated and mixed paths match separate arguments" \
  "$work/files-separate.txt" "$work/files-comma.txt"

"$review" --project "$bad" --files "$typo" --files "$shooter" \
  --out "$work/files-partial.json" 2> "$work/files-partial.log"
finding_list "$work/files-partial.json" > "$work/files-partial.txt"
expect "review: partial matches keep findings" "$work/files.expected" "$work/files-partial.txt"
warning="--files path does not match a reviewed project file: $typo"
check "review: partial match names the typo on stderr" "$work/files-partial.log" "$warning"
check "review: partial match includes the JSON warning" "$work/files-partial.json" "\"$warning\""

status=0
"$review" --project "$bad" --files "$typo" \
  --out "$work/files-typo.json" 2> "$work/files-typo.log" || status=$?
if [[ "$status" -eq 2 ]]; then pass=$((pass + 1)); else
  fail=$((fail + 1)); echo "FAIL: review: unmatched --files exited $status instead of 2"
fi
check "review: no match names the typo on stderr" "$work/files-typo.log" "$warning"
check "review: no match includes the JSON warning" "$work/files-typo.json" "\"$warning\""
check_not "review: no match writes an error instead of a findings summary" "$work/files-typo.json" '"summary"|"findings"'

"$review" --project "$bad" --files src/main/java/frc/robot/Main.java \
  --out "$work/files-clean.json" 2> /dev/null
finding_list "$work/files-clean.json" > "$work/files-clean.txt"
project_expected="$fixtures/review-project-files.expected"
expect "review: Java-only scope retains project rules" "$project_expected" "$work/files-clean.txt"
check "review: scope explains omitted Java findings" "$work/files-clean.json" 'outside --files:'
for path in build.gradle vendordeps/REVLib.json; do
  "$review" --project "$bad" --files "$path" --out "$work/project-only.json" 2> "$work/project-only.log"
  finding_list "$work/project-only.json" > "$work/project-only.txt"
  expect "review: $path alone retains project rules" "$project_expected" "$work/project-only.txt"
  check_not "review: $path is accepted" "$work/project-only.log" 'does not match'
done

# Team rules from AGENTS.md / CLAUDE.md; AGENTS.md wins on a conflict.
cp -R "$bad" "$work/team"
printf '# Team\n\n## Code review rules\n\n```scream-review\nignore: LOOP-PRINT\nraise: SWALLOWED-EXCEPTION\n```\n' > "$work/team/AGENTS.md"
printf '# Team\n\n```scream-review\nignore: BIND-DUP\n```\n' > "$work/team/CLAUDE.md"
"$review" --project "$work/team" --out "$work/team.json" 2> /dev/null
finding_list "$work/team.json" > "$work/team.txt"
grep -v '^LOOP-PRINT ' "$fixtures/review-bad-robot.expected" > "$work/team.expected"
expect "review: team rules ignore a rule (AGENTS.md wins over CLAUDE.md)" "$work/team.expected" "$work/team.txt"
check "review: team rules raise a rule" "$work/team.json" 'Raised to must-fix by the team'
check "review: conflicting team rules warned" "$work/team.json" "using AGENTS.md"

# Java only.
expect_code "review: C++ robot is refused" 5 "$review" --project "$fixtures/review-cpp-robot"

# --ref reads a git ref without touching the working tree.
if command -v git > /dev/null 2>&1; then
  cp -R "$bad" "$work/repo"
  ( cd "$work/repo" && git init -q && git add -A \
    && git -c user.name=test -c user.email=test@example.com commit -q -m base )
  sed -i.bak '/planted: LOOP-BLOCK on the main thread/d' "$work/repo/src/main/java/frc/robot/Robot.java"
  rm -f "$work/repo/src/main/java/frc/robot/Robot.java.bak"
  "$review" --project "$work/repo" --out "$work/wt.json" 2> /dev/null
  "$review" --project "$work/repo" --ref HEAD --out "$work/ref.json" 2> /dev/null
  check_not "review: working tree sees the edit" "$work/wt.json" 'Robot.java'
  check "review: --ref HEAD reads the committed code" "$work/ref.json" '"file": "src/main/java/frc/robot/Robot.java"'
  check "review: --ref recorded" "$work/ref.json" '"ref": "HEAD"'
  check "review: --ref left the edit in place" "$work/repo/src/main/java/frc/robot/Robot.java" 'robotPeriodic'
  expect_code "review: unknown ref is an error" 2 "$review" --project "$work/repo" --ref no-such-branch

  # --base: what the robot does differently from a base ref.
  cp -R "$bad" "$work/diff"
  ( cd "$work/diff" && git init -q && git add -A \
    && git -c user.name=test -c user.email=test@example.com commit -q -m base )
  robot="$work/diff/src/main/java/frc/robot"
  sed -i.bak 's/driver.x().onTrue(intake.pulse());/driver.x().onTrue(intake.collect());/' "$robot/RobotContainer.java"
  sed -i.bak 's/StatorCurrentLimit = 60;/StatorCurrentLimit = 120;/; s/int ARM = 12;/int ARM = 15;/' "$robot/Constants.java"
  sed -i.bak 's/TARGET_RPS = 60.0;/TARGET_RPS = 75.0;/' "$robot/subsystems/Shooter.java"
  rm -f "$robot"/*.bak "$robot"/subsystems/*.bak "$robot/subsystems/Vision.java"
  sed -i.bak '/subsystems.Vision vision/d' "$robot/Robot.java" && rm -f "$robot/Robot.java.bak"
  echo '{}' > "$work/diff/src/main/deploy/pathplanner/autos/TwoPiece.auto"
  "$review" --project "$work/diff" --base HEAD --out "$work/diff.json" 2> /dev/null
  check "review: --base changed binding" "$work/diff.json" '"before": "intake.pulse()"'
  check "review: --base changed binding (after)" "$work/diff.json" '"after": "intake.collect()"'
  check "review: --base changed CAN ID" "$work/diff.json" '"field": "ArmIOReal.motor"'
  check "review: --base changed current limit" "$work/diff.json" '"name": "Constants.Motors.CLIMBER.CurrentLimits.StatorCurrentLimit"'
  check "review: --base constant kind" "$work/diff.json" '"kind": "current limit"'
  check "review: --base changed speed" "$work/diff.json" '"after": "75.0"'
  check "review: --base removed subsystem" "$work/diff.json" '"name": "Vision"'
  check "review: --base added auto" "$work/diff.json" '"file": "src/main/deploy/pathplanner/autos/TwoPiece.auto"'
  check_not "review: --base leaves out what did not change" "$work/diff.json" '"trigger": "a.onTrue"'
  ( cd "$work/diff" && git add -A && git -c user.name=test -c user.email=test@example.com commit -q -m change )
  "$review" --project "$work/diff" --ref HEAD --base HEAD~1 --out "$work/diff2.json" 2> /dev/null
  check "review: --ref with --base" "$work/diff2.json" '"after": "intake.collect()"'
  "$review" --project "$work/diff" --base HEAD --out "$work/diff3.json" 2> /dev/null
  check "review: --base with no changes" "$work/diff3.json" '"total": 0'
  expect_code "review: unknown --base is a warning, not an error" 0 "$review" --project "$work/diff" --base no-such-branch
  "$review" --project "$work/diff" --base no-such-branch --out "$work/diff4.json" 2> /dev/null
  check "review: unknown --base warns" "$work/diff4.json" 'No behavior diff'

  # The whole behavior diff between two versions of one robot: every kind of change, nothing else.
  # Prints one line per change, in the order reported: "kind: change | field=value | ...".
  behavior_list() {
    tr -d '\r' < "$1" | awk '
      /^  "behaviorDiff": / { on = 1; next }
      on && /^  [^ ]/ { exit }
      !on { next }
      /^    "[A-Za-z]+": [[{]/ { kind = $1; gsub(/[":]/, "", kind); next }
      /^      [{]/ { row = ""; next }
      /^      [}]/ { print kind ": " row; next }
      /^        "/ || (kind == "summary" && /^      "/) {
        k = $1; gsub(/[":]/, "", k)
        v = $0; sub(/^ *"[A-Za-z]+": /, "", v); sub(/,$/, "", v)
        if (kind == "summary") print "summary: " k "=" v
        else if (k == "change") { gsub(/"/, "", v); row = v }
        else row = row " | " k "=" v
      }'
  }
  cp -R "$fixtures/review-diff/base" "$work/versions"
  ( cd "$work/versions" && git init -q && git add -A \
    && git -c user.name=test -c user.email=test@example.com commit -q -m base )
  rm -rf "$work/versions/src"
  cp -R "$fixtures/review-diff/head/." "$work/versions"
  "$review" --project "$work/versions" --base HEAD --out "$work/versions.json" 2> /dev/null
  behavior_list "$work/versions.json" > "$work/versions.txt"
  expect "review: behavior diff lists every change between the two versions, nothing else" \
    "$fixtures/review-diff.expected" "$work/versions.txt"
else
  echo "note: git not found; skipped the --ref and --base tests"
fi

echo "$pass passed, $fail failed"
[ "$fail" -eq 0 ]
