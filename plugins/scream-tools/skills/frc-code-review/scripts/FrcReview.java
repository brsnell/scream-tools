// SCREAM Tools — frc-code-review
// SPDX-License-Identifier: MIT
//
// The deterministic scan behind the frc-code-review skill. It reads an FRC (WPILib) Java robot
// project and reports likely problems as JSON: blocking calls and configuration inside the robot
// loop, prints every loop, duplicate CAN IDs, duplicate button bindings, empty catch blocks,
// leftover merge-conflict markers and vendordeps from the wrong season.
//
// Every finding is a lead for a reviewer to confirm in the code, not a verdict.
//
// Zero dependencies: it uses the JDK's own Java parser, so it runs offline on the JDK that the WPILib
// installer ships. It parses source only. It never compiles, builds or runs robot code.
//
//   java FrcReview.java [--project DIR] [--ref REF] [--files F...] [--out FILE]
//
// Java robot projects only: for a C++ or RobotPy robot it stops with exit code 5.

import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.lang.model.element.Modifier;
import javax.tools.*;

public class FrcReview extends RobotModel {

  static String toolLabel = "frc-code-review (standalone)";

  static String toolLabel(Path bundledReferences) throws IOException {
    if (bundledReferences == null) return toolLabel;
    Path skills = bundledReferences.getParent().getParent();
    Path plugin = skills == null ? null : skills.getParent();
    if (plugin == null) return toolLabel;
    Path manifest = plugin.resolve(".claude-plugin/plugin.json");
    if (!Files.exists(manifest)) return toolLabel;
    Matcher version = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"")
        .matcher(Files.readString(manifest));
    if (!version.find()) throw new IOException("Missing version in " + manifest);
    return "frc-code-review " + version.group(1);
  }

  // ---------------------------------------------------------------------------------------------
  // Rules
  // ---------------------------------------------------------------------------------------------

  record Rule(String id, String severity, String title) {}

  static final Map<String, Rule> RULES = new LinkedHashMap<>();
  static {
    for (Rule r : List.of(
        new Rule("LOOP-BLOCK", "must-fix",
            "Blocking call or waiting loop on the robot's main thread"),
        new Rule("LOOP-CONFIG", "must-fix", "Device configuration applied every loop"),
        new Rule("LOOP-PRINT", "should-fix", "Printing every loop"),
        new Rule("CAN-DUP", "must-fix", "Two devices of the same kind share a CAN ID"),
        new Rule("BIND-DUP", "should-fix", "The same button is bound the same way twice"),
        new Rule("CMD-NO-REQUIREMENT", "must-fix", "Command drives a subsystem it does not require"),
        new Rule("CMD-NEVER-ENDS", "should-fix", "Command started by a button never ends"),
        new Rule("MOTOR-NO-CURRENT-LIMIT", "should-fix", "Motor controller without a current limit"),
        new Rule("LOOP-ALLOC", "should-fix", "Hardware, controllers or objects created every loop"),
        new Rule("MOTOR-SET-IN-PERIODIC", "should-fix", "A subsystem's periodic() sets a motor output"),
        new Rule("FLOAT-EQ", "should-fix", "Decimal numbers compared with == or !="),
        new Rule("CMD-NO-STOP", "should-fix", "Command sets a motor speed and never stops it"),
        new Rule("MECH-UNUSED", "small-thing", "Subsystem that nothing uses"),
        new Rule("CONST-MAGIC", "small-thing", "Bare numbers used as IDs, ports, gains or setpoints"),
        new Rule("MECH-NO-LIMIT", "should-fix", "Position mechanism without a soft limit, limit switch or clamp"),
        new Rule("PHOENIX-RPM", "should-fix", "RPM passed to a Phoenix 6 velocity request"),
        new Rule("GEAR-RATIO-DIRECTION", "should-fix", "Possible inverted motor-to-mechanism conversion"),
        new Rule("UNITS-MIX", "should-fix", "Degrees and radians mixed"),
        new Rule("API-DEPRECATED", "should-fix", "API deprecated or removed for the project's season"),
        new Rule("SWALLOWED-EXCEPTION", "should-fix", "Empty catch block"),
        new Rule("MERGE-MARKER", "must-fix", "Leftover merge-conflict marker"),
        new Rule("VENDOR-MISMATCH", "should-fix", "Vendordep from a different season")))
      RULES.put(r.id(), r);
  }

  static final List<String> SEVERITY_ORDER = List.of("must-fix", "should-fix", "small-thing");

  static final class Finding {
    String rule, severity, confidence, file, symbol, message, evidence;
    int line;
    List<Map<String, Object>> related = new ArrayList<>();

    Map<String, Object> json() {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("rule", rule);
      m.put("severity", severity);
      m.put("confidence", confidence);
      m.put("file", file);
      m.put("line", line);
      if (symbol != null) m.put("symbol", symbol);
      m.put("message", message);
      if (evidence != null) m.put("evidence", evidence);
      if (!related.isEmpty()) m.put("related", related);
      return m;
    }
  }

  final List<Finding> findings = new ArrayList<>();
  final Set<String> findingKeys = new HashSet<>();

  Finding add(String rule, String confidence, String file, int line, String symbol, String message,
      String evidence) {
    if (!findingKeys.add(rule + "|" + file + "|" + line)) return null;
    Finding f = new Finding();
    f.rule = rule;
    f.severity = RULES.get(rule).severity();
    f.confidence = confidence;
    f.file = file;
    f.line = line;
    f.symbol = symbol;
    f.message = message;
    f.evidence = evidence;
    findings.add(f);
    return f;
  }

  static Map<String, Object> related(String file, int line, String note) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("file", file);
    m.put("line", line);
    m.put("note", note);
    return m;
  }

  // ---------------------------------------------------------------------------------------------
  // Entry point
  // ---------------------------------------------------------------------------------------------

  FrcReview(Path projectDir) {
    super(projectDir);
  }

  public static void main(String[] args) throws Exception {
    Path bundledReferences = defaultReferences();
    Path project = Paths.get(".");
    Path out = null;
    String ref = null;
    String base = null;
    boolean versionOnly = false;
    List<String> only = new ArrayList<>();
    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--project" -> project = Paths.get(args[++i]);
        case "--out" -> out = Paths.get(args[++i]);
        case "--ref" -> ref = args[++i];
        case "--base" -> base = args[++i];
        case "--references" -> referencesDir = Paths.get(args[++i]).toAbsolutePath().normalize();
        case "--files" -> {
          int before = only.size();
          while (i + 1 < args.length && !args[i + 1].startsWith("--")) {
            String token = args[++i];
            if (token.contains(",")) {
              for (String path : token.split(",")) {
                if (!path.isBlank()) only.add(path.strip());
              }
            } else if (!token.isBlank()) {
              only.add(token);
            }
          }
          if (only.size() == before) {
            System.err.println("--files requires at least one project file path.");
            System.exit(2);
          }
        }
        case "--version" -> versionOnly = true;
        case "-h", "--help" -> {
          System.out.println(
              "usage: java FrcReview.java [--project DIR] [--ref REF] [--base REF] [--files F...] [--out FILE]\n"
                  + "  --project  robot project folder (default: current folder)\n"
                  + "  --ref      review this git ref (branch, tag, commit or fetched pull request)\n"
                  + "             instead of the working tree; the checkout is not changed\n"
                  + "  --base     also report what the robot does differently from this ref\n"
                  + "             (bindings, default commands, CAN IDs, subsystems, constants,\n"
                  + "             autos), as behaviorDiff in the JSON\n"
                  + "  --files    scope Java findings to these files (paths relative to the\n"
                  + "             project, as separate arguments or a comma-separated list)\n"
                  + "             project-file findings are always included; no matches exits with code 2\n"
                  + "  --out      write the JSON here (default: print it)\n"
                  + "  --references  the skill's references folder, for the season API rules\n"
                  + "             (default: ../references next to this script)\n"
                  + "exit codes: 0 done, 2 bad arguments or no Java sources, 4 no JDK,\n"
                  + "            5 not a Java robot project (C++ or RobotPy)");
          return;
        }
        default -> {
          System.err.println("Unknown argument: " + args[i] + " (try --help)");
          System.exit(2);
        }
      }
    }
    if (referencesDir == null) referencesDir = bundledReferences;
    toolLabel = toolLabel(bundledReferences != null ? bundledReferences : referencesDir);
    if (versionOnly) {
      System.out.println(toolLabel);
      return;
    }
    project = project.toAbsolutePath().normalize();
    if (!Files.isDirectory(project)) {
      System.err.println("Not a folder: " + project);
      System.exit(2);
    }
    Path scanDir = project;
    Path temp = null;
    if (ref != null) {
      temp = Files.createTempDirectory("frc-code-review-");
      String err = extractRef(project, ref, temp);
      if (err != null) {
        deleteTree(temp);
        System.err.println(err);
        System.exit(2);
      }
      scanDir = temp;
    }
    int code;
    try {
      FrcReview r = new FrcReview(scanDir);
      code = r.run(project, ref, base, only, out);
    } finally {
      if (temp != null) deleteTree(temp);
    }
    System.exit(code);
  }

  int run(Path originalProject, String ref, String base, List<String> only, Path out) throws IOException {
    // Java only.
    List<String> otherLanguages = otherLanguages();
    List<Path> files = findSources();
    List<Path> markerFiles = mergeMarkerFiles();
    Set<String> selected = selectFiles(files, markerFiles, only);
    if (!only.isEmpty() && selected.isEmpty()) {
      String error = "--files did not match any reviewed project files.";
      System.err.println(error);
      Map<String, Object> json = new LinkedHashMap<>();
      json.put("error", error);
      json.put("warnings", warnings);
      writeJson(json, out);
      return 2;
    }
    if (files.isEmpty()) {
      if (!otherLanguages.isEmpty()) {
        System.err.println("frc-code-review supports Java robot projects only. This project looks like "
            + String.join(" and ", otherLanguages) + ".");
        return 5;
      }
      System.err.println("No .java files found under " + originalProject
          + (ref == null ? "" : " at " + ref));
      return 2;
    }
    if (!otherLanguages.isEmpty())
      warnings.add("This repository also has " + String.join(" and ", otherLanguages)
          + " code. frc-code-review reviews only the Java code.");
    if (ToolProvider.getSystemJavaCompiler() == null) {
      parse(files); // prints why
      return 2;
    }
    TypeInfo root = prepare(files);
    if (root == null)
      warnings.add("No robot class (extending TimedRobot or RobotBase) was found; every class under"
          + " src/main/java is treated as robot code.");

    Map<String, Object> settings = teamSettings();

    if (types.values().stream().anyMatch(t -> t.project && usesCommandsV3(t)))
      warnings.add("This project uses Commands v3. CMD-NO-REQUIREMENT, CMD-NEVER-ENDS, CMD-NO-STOP and"
          + " MOTOR-SET-IN-PERIODIC do not check Commands v3 code: review its command endings,"
          + " cancellation and requirements by hand.");
    checkLoops();
    checkCanIds();
    checkBindings();
    checkRequirements();
    checkNeverEnds();
    checkCurrentLimits();
    checkMotorSetInPeriodic();
    checkFloatEquality();
    checkUnusedSubsystems();
    checkMagicNumbers();
    checkNoStop();
    checkMechanismLimits();
    checkUnits();
    checkPhoenixVelocity();
    checkApis();
    checkEmptyCatch();
    checkMergeMarkers(markerFiles);
    checkVendordeps();

    dropVendored();
    applySettings(settings);
    Map<String, Object> diff = base == null ? null : behaviorDiff(originalProject, base);
    List<Finding> shown = filter(selected);
    shown.sort(Comparator.comparingInt((Finding f) -> SEVERITY_ORDER.indexOf(f.severity))
        .thenComparing(f -> f.file).thenComparingInt(f -> f.line).thenComparing(f -> f.rule));

    Map<String, Object> json = new LinkedHashMap<>();
    json.put("tool", toolLabel);
    json.put("project", meta(originalProject, ref, root));
    json.put("teamRules", settings);
    if (diff != null) json.put("behaviorDiff", diff);
    Map<String, Object> summary = new LinkedHashMap<>();
    for (String s : SEVERITY_ORDER)
      summary.put(s, shown.stream().filter(f -> f.severity.equals(s)).count());
    json.put("summary", summary);
    json.put("findings", shown.stream().map(Finding::json).toList());
    json.put("warnings", warnings);
    json.put("rulesChecked", RULES.values().stream().map(r -> {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", r.id());
      m.put("severity", r.severity());
      m.put("title", r.title());
      return m;
    }).toList());
    writeJson(json, out);
    System.err.println(toolLabel + ": " + shown.size() + " finding(s) ("
        + summary.get("must-fix") + " must-fix, " + summary.get("should-fix") + " should-fix), "
        + warnings.size() + " warning(s)"
        + (diff != null ? "; " + ((Map<?, ?>) diff.get("summary")).get("total") + " behavior change(s) since " + base : "")
        + (out != null ? "; wrote " + out : ""));
    return 0;
  }

  static void writeJson(Map<String, Object> json, Path out) throws IOException {
    String text = Json.write(json) + "\n";
    if (out != null) {
      Path parent = out.toAbsolutePath().getParent();
      if (parent != null) Files.createDirectories(parent);
      Files.writeString(out, text, StandardCharsets.UTF_8);
    } else {
      System.out.print(text);
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Project facts
  // ---------------------------------------------------------------------------------------------

  List<String> otherLanguages() throws IOException {
    List<String> out = new ArrayList<>();
    Path main = projectDir.resolve("src").resolve("main");
    if (Files.isDirectory(main.resolve("cpp")) || Files.isDirectory(main.resolve("include")))
      out.add("a C++ robot (src/main/cpp)");
    Path pyproject = projectDir.resolve("pyproject.toml");
    boolean robotpy = Files.isRegularFile(projectDir.resolve("robot.py"))
        || (Files.isRegularFile(pyproject) && Files.readString(pyproject).toLowerCase(Locale.ROOT)
            .contains("robotpy"));
    if (robotpy) out.add("a RobotPy (Python) robot");
    return out;
  }

  String gradleRioVersion() {
    for (String f : List.of("build.gradle", "build.gradle.kts")) {
      Path p = projectDir.resolve(f);
      if (!Files.isRegularFile(p)) continue;
      try {
        Matcher m = Pattern.compile("GradleRIO\"?\\)?\\s*version\\s*\\(?\\s*\"([^\"]+)\"")
            .matcher(Files.readString(p));
        if (m.find()) return m.group(1);
      } catch (IOException ignored) {
      }
    }
    return null;
  }

  static String yearOf(String version) {
    if (version == null) return null;
    Matcher m = Pattern.compile("^(\\d{4})").matcher(version.trim());
    return m.find() ? m.group(1) : null;
  }

  Map<String, Object> meta(Path originalProject, String ref, TypeInfo root) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("name", originalProject.getFileName() == null ? "" : originalProject.getFileName().toString());
    m.put("ref", ref == null ? "working tree" : ref);
    String gr = gradleRioVersion();
    m.put("gradleRio", gr == null ? "unknown" : gr);
    m.put("season", Objects.requireNonNullElse(yearOf(gr), "unknown"));
    Set<String> kinds = frameworkImports.keySet().stream()
        .map(k -> k.substring(0, k.indexOf(' '))).collect(Collectors.toCollection(TreeSet::new));
    m.put("commandFramework", kinds.isEmpty() ? "none detected"
        : String.join(" + ", kinds.stream().map(k -> "Commands " + k).toList()));
    long edu = types.values().stream().filter(t -> t.project)
        .flatMap(t -> t.singleImports.stream()).filter(i -> i.startsWith("edu.wpi.first")).count();
    long org = types.values().stream().filter(t -> t.project)
        .flatMap(t -> t.singleImports.stream()).filter(i -> i.startsWith("org.wpilib")).count();
    m.put("wpilibNamespace", org > 0 && edu == 0 ? "org.wpilib (2027+)"
        : edu > 0 && org == 0 ? "edu.wpi.first (2026 and earlier)"
        : org > 0 ? "mixed: org.wpilib and edu.wpi.first" : "unknown");
    m.put("robotClass", root == null ? "" : root.fqn);
    m.put("javaFiles", types.values().stream().filter(t -> t.project).map(t -> t.file).distinct().count());
    List<Object> vds = new ArrayList<>();
    for (Map<String, String> v : vendordeps()) vds.add(new LinkedHashMap<>(v));
    m.put("vendordeps", vds);
    m.put("javaVersionUsed", Runtime.version().toString());
    return m;
  }

  /**
   * The keys that name a vendordep's season: frcYear up to 2026 ("2026"), wpilibYear in the 2027
   * alphas ("2027_alpha7") and wpilibVersion from the 2027 beta on ("2027.1-1").
   */
  static final List<String> SEASON_KEYS = List.of("frcYear", "wpilibYear", "wpilibVersion");

  List<Map<String, String>> vendordeps() {
    List<Map<String, String>> out = new ArrayList<>();
    Path dir = projectDir.resolve("vendordeps");
    if (!Files.isDirectory(dir)) return out;
    try (Stream<Path> s = Files.list(dir)) {
      for (Path p : s.filter(x -> x.toString().endsWith(".json")).sorted().toList()) {
        String text = Files.readString(p);
        Map<String, String> v = new LinkedHashMap<>();
        v.put("file", "vendordeps/" + p.getFileName());
        v.put("name", jsonString(text, "name"));
        v.put("version", jsonString(text, "version"));
        String key = SEASON_KEYS.stream().filter(k -> !jsonString(text, k).isEmpty())
            .findFirst().orElse("frcYear");
        v.put(key, jsonString(text, key));
        out.add(v);
      }
    } catch (IOException ignored) {
    }
    return out;
  }

  static String seasonKey(Map<String, String> vendordep) {
    return SEASON_KEYS.stream().filter(vendordep::containsKey).findFirst().orElseThrow();
  }

  static String vendorYear(Map<String, String> vendordep) {
    return vendordep.get(seasonKey(vendordep));
  }

  /** The first top-level-looking "key": "value" (or number) in a small JSON file. */
  static String jsonString(String json, String key) {
    Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(\"([^\"]*)\"|([0-9][^,}\\s]*))")
        .matcher(json);
    if (!m.find()) return "";
    return m.group(2) != null ? m.group(2) : m.group(3);
  }

  // ---------------------------------------------------------------------------------------------
  // Team rules: a `scream-review` block in the project's AGENTS.md or CLAUDE.md
  // ---------------------------------------------------------------------------------------------

  Map<String, Object> teamSettings() {
    Map<String, Object> out = new LinkedHashMap<>();
    Map<String, String> merged = new TreeMap<>();
    List<String> sources = new ArrayList<>();
    // CLAUDE.md first, so AGENTS.md wins when both set the same key.
    for (String name : List.of("CLAUDE.md", "AGENTS.md")) {
      Path p = projectDir.resolve(name);
      if (!Files.isRegularFile(p)) continue;
      String text;
      try {
        text = Files.readString(p);
      } catch (IOException e) {
        continue;
      }
      Matcher block = Pattern.compile("```scream-review[^\\n]*\\n(.*?)```", Pattern.DOTALL).matcher(text);
      if (!block.find()) continue;
      sources.add(name);
      for (String line : block.group(1).split("\\R")) {
        String l = line.replaceAll("#.*$", "").trim();
        int c = l.indexOf(':');
        if (c <= 0) continue;
        String k = l.substring(0, c).trim(), v = l.substring(c + 1).trim();
        String prev = merged.put(k, v);
        if (prev != null && !prev.equals(v))
          warnings.add("Team rules: '" + k + "' is '" + prev + "' in CLAUDE.md and '" + v
              + "' in AGENTS.md; using AGENTS.md.");
      }
    }
    out.put("source", sources);
    out.put("settings", merged);
    for (String key : List.of("raise", "ignore"))
      for (String id : listSetting(merged, key))
        if (!RULES.containsKey(id))
          warnings.add("Team rules: '" + key + "' names " + id + ", which this version does not check.");
    return out;
  }

  static List<String> listSetting(Map<String, String> s, String key) {
    String v = s.get(key);
    if (v == null || v.isBlank()) return List.of();
    return Arrays.stream(v.replaceAll("[\\[\\]]", "").split("[,\\s]+")).map(String::trim)
        .filter(x -> !x.isEmpty()).toList();
  }

  void applySettings(Map<String, Object> teamRules) {
    @SuppressWarnings("unchecked")
    Map<String, String> s = (Map<String, String>) teamRules.get("settings");
    Set<String> ignore = new HashSet<>(listSetting(s, "ignore"));
    Set<String> raise = new HashSet<>(listSetting(s, "raise"));
    findings.removeIf(f -> ignore.contains(f.rule));
    for (Finding f : findings)
      if (raise.contains(f.rule) && !f.severity.equals("must-fix")) {
        f.severity = "must-fix";
        f.message += " (Raised to must-fix by the team's rules.)";
      }
  }

  /** Helper files teams copy in unchanged from a vendor: findings there are not the team's code. */
  static final Set<String> VENDORED_FILES = Set.of("LimelightHelpers.java");

  void dropVendored() {
    Set<String> skipped = new TreeSet<>();
    findings.removeIf(f -> {
      String name = Path.of(f.file).getFileName().toString();
      if (!VENDORED_FILES.contains(name)) return false;
      skipped.add(name);
      return true;
    });
    if (!skipped.isEmpty())
      warnings.add("Findings in " + String.join(", ", skipped) + " were left out: it is a vendor's"
          + " helper file copied into the project, not the team's own code.");
  }

  Set<String> selectFiles(List<Path> files, List<Path> markerFiles, List<String> only) {
    if (only.isEmpty()) return Set.of();
    Set<String> reviewed = Stream.concat(files.stream(),
        markerFiles.stream().filter(p -> !p.toString().endsWith(".java")))
        .map(p -> normalizePath(projectDir.relativize(p).toString()))
        .collect(Collectors.toSet());
    Set<String> selected = new HashSet<>();
    for (String path : new LinkedHashSet<>(only)) {
      String normalized = normalizePath(path);
      if (reviewed.contains(normalized)) {
        selected.add(normalized);
      } else {
        String warning = "--files path does not match a reviewed project file: " + path;
        warnings.add(warning);
        System.err.println(warning);
      }
    }
    return selected;
  }

  List<Finding> filter(Set<String> keep) {
    if (keep.isEmpty()) return new ArrayList<>(findings);
    List<Finding> out = new ArrayList<>();
    Set<String> omitted = new TreeSet<>();
    for (Finding f : findings) {
      boolean hit = !f.file.endsWith(".java") || keep.contains(f.file);
      for (Map<String, Object> r : f.related) hit |= keep.contains(String.valueOf(r.get("file")));
      if (hit) out.add(f);
      else omitted.add(f.rule);
    }
    if (!omitted.isEmpty())
      warnings.add("Java findings outside --files: " + String.join(", ", omitted) + ".");
    return out;
  }

  static String normalizePath(String p) {
    String s = p.replace('\\', '/');
    while (s.startsWith("./")) s = s.substring(2);
    return s;
  }

  // ---------------------------------------------------------------------------------------------
  // LOOP-BLOCK, LOOP-CONFIG, LOOP-PRINT
  // ---------------------------------------------------------------------------------------------

  /** Methods the scheduler or the robot base class calls every loop (20 ms). */
  static final Set<String> EVERY_LOOP_METHODS = Set.of("periodic", "robotPeriodic",
      "autonomousPeriodic", "teleopPeriodic", "testPeriodic", "disabledPeriodic",
      "simulationPeriodic", "simulationPeriodicInternal",
      "utilityPeriodic", "enabledPeriodic", "nonePeriodic"); // 2027 names
  /** Command methods called every loop while the command runs. */
  static final Set<String> COMMAND_LOOP_METHODS = Set.of("execute", "isFinished");
  /** Methods that run once on the main thread (still must not block). */
  static final Set<String> MAIN_THREAD_ONCE_METHODS = Set.of("initialize", "end", "robotInit",
      "autonomousInit", "teleopInit", "testInit", "disabledInit", "disabledExit", "autonomousExit",
      "teleopExit", "testExit", "simulationInit", "driverStationConnected",
      // 2027 names
      "disabledStart", "autonomousStart", "teleopStart", "utilityStart", "simulationStart",
      "disabledEnd", "autonomousEnd", "teleopEnd", "utilityEnd");
  /** Methods of a 2027 OpMode that run once on the main thread. */
  static final Set<String> OP_MODE_ONCE_METHODS = Set.of("start", "end");

  /** Commands v3 calls whose argument is a coroutine body: it runs once, pausing where it yields. */
  static final Set<String> COROUTINE_CALLS = Set.of("run", "executing", "noRequirements", "sideload");
  /** Coroutine calls that hand control back to the scheduler, so a loop around them does not block. */
  static final Set<String> PAUSING_CALLS = Set.of("yield", "park", "wait", "waitUntil", "await",
      "awaitAll", "awaitAny");

  /**
   * Command factories and constructors whose lambda or method-reference arguments run every loop,
   * by argument index. Argument lists not named here run once (runOnce, InstantCommand, ...).
   */
  static final Map<String, Set<Integer>> EVERY_LOOP_ARGS = Map.of(
      "run", Set.of(0), "runEnd", Set.of(0), "RunCommand", Set.of(0),
      "FunctionalCommand", Set.of(1, 3), "Trigger", Set.of(0, 1), "until", Set.of(0),
      "onlyWhile", Set.of(0), "waitUntil", Set.of(0), "runRepeatedly", Set.of(0));
  static final Set<String> ONCE_ARG_CALLS = Set.of("runOnce", "InstantCommand", "startEnd",
      "StartEndCommand", "runEnd", "FunctionalCommand", "finallyDo", "handleInterrupt",
      "beforeStarting", "andThen", "onlyIf", "unless", "whenCanceled", "whenExited");

  /** Calls whose lambdas run on another thread: not the robot loop. */
  static final Set<String> OTHER_THREAD = Set.of("Thread", "Notifier", "submit", "execute",
      "scheduleAtFixedRate", "scheduleWithFixedDelay", "runAsync", "supplyAsync", "startPeriodic");

  static final Set<String> WAIT_CONDITION_CALLS = Set.of("get", "hasElapsed", "getFPGATimestamp",
      "getTimestamp", "atSetpoint", "atGoal", "atReference", "isFinished", "getPosition",
      "getVelocity", "getAngle", "getDistance", "getValue", "getValueAsDouble", "getAsBoolean",
      "getAsDouble", "isPressed", "isDone", "isScheduled", "getMatchTime");

  /** coroutine: inside a Commands v3 command body, where only loops that yield run every loop. */
  record Context(boolean everyLoop, boolean coroutine, String entry, String entryFile, int entryLine) {
    Context(boolean everyLoop, String entry, String entryFile, int entryLine) {
      this(everyLoop, false, entry, entryFile, entryLine);
    }
  }

  static boolean isOpMode(Set<String> supertypes) {
    return supertypes.stream().map(RobotModel::simpleOf)
        .anyMatch(s -> s.equals("OpMode") || s.equals("PeriodicOpMode"));
  }

  /** A Commands v3 Mechanism: unlike a v2 subsystem, the scheduler never calls its periodic(). */
  boolean isMechanismV3(TypeInfo t) {
    return usesCommandsV3(t) && allSupertypes(t).stream().anyMatch(s -> simpleOf(s).equals("Mechanism"));
  }

  void checkLoops() {
    List<TypeInfo> sorted = types.values().stream().filter(t -> t.project)
        .sorted(Comparator.comparing(t -> t.fqn)).toList();
    for (TypeInfo t : sorted) {
      boolean command = isCommandClass(t);
      for (MethodInfo m : t.methods) {
        if (m.tree.getBody() == null) continue;
        String where = t.simple + "." + m.name;
        Context ctx = null;
        if (m.name.equals("periodic") && isMechanismV3(t))
          ctx = null; // runs only if robot code calls it, and is followed from there
        else if (command && m.name.equals("run") && usesCommandsV3(t) && m.paramTypeNames.size() == 1)
          ctx = new Context(false, true, where, t.file, m.line);
        else if (EVERY_LOOP_METHODS.contains(m.name) && m.paramTypeNames.isEmpty())
          ctx = new Context(true, where, t.file, m.line);
        else if (command && COMMAND_LOOP_METHODS.contains(m.name))
          ctx = new Context(true, where, t.file, m.line);
        else if ((command && MAIN_THREAD_ONCE_METHODS.contains(m.name))
            || (isRobotClass(t) && MAIN_THREAD_ONCE_METHODS.contains(m.name))
            || (OP_MODE_ONCE_METHODS.contains(m.name) && isOpMode(allSupertypes(t))))
          ctx = new Context(false, where, t.file, m.line);
        if (ctx != null) scanBody(t, m.tree.getBody(), ctx, 0, new HashSet<>(), where);
      }
      // Lambdas and method references handed to command factories, anywhere in the class.
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        member.accept(new TreeScanner<Void, Void>() {
          @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
            factoryArgs(t, methodName(mi), mi.getArguments(), mi);
            return super.visitMethodInvocation(mi, v);
          }
          @Override public Void visitNewClass(NewClassTree nc, Void v) {
            factoryArgs(t, simpleOf(nc.getIdentifier().toString()), nc.getArguments(), nc);
            return super.visitNewClass(nc, v);
          }
        }, null);
      }
    }
  }

  void factoryArgs(TypeInfo t, String name, List<? extends ExpressionTree> args, Tree site) {
    Set<Integer> loop = EVERY_LOOP_ARGS.get(name);
    boolean once = ONCE_ARG_CALLS.contains(name);
    if (COROUTINE_CALLS.contains(name) && args.size() == 1 && usesCommandsV3(t)
        && (args.get(0) instanceof MemberReferenceTree
            || args.get(0) instanceof LambdaExpressionTree l && l.getParameters().size() == 1)) {
      String where = name + "(...) in " + t.simple;
      Context ctx = new Context(false, true, where, t.file, line(t.cu, args.get(0)));
      if (args.get(0) instanceof LambdaExpressionTree lt)
        scanBody(t, lt.getBody(), ctx, 0, new HashSet<>(), where);
      else followReference(t, (MemberReferenceTree) args.get(0), ctx);
      return;
    }
    if (loop == null && !once) return;
    for (int i = 0; i < args.size(); i++) {
      ExpressionTree a = args.get(i);
      if (!(a instanceof LambdaExpressionTree) && !(a instanceof MemberReferenceTree)) continue;
      boolean everyLoop = loop != null && loop.contains(i);
      if (!everyLoop && !once) continue;
      int line = line(t.cu, a);
      String where = name + "(...) in " + t.simple;
      Context ctx = new Context(everyLoop, where, t.file, line);
      if (a instanceof LambdaExpressionTree lt)
        scanBody(t, lt.getBody(), ctx, 0, new HashSet<>(), where);
      else if (a instanceof MemberReferenceTree mr) followReference(t, mr, ctx);
    }
  }

  void followReference(TypeInfo t, MemberReferenceTree mr, Context ctx) {
    TypeInfo target = receiverType(t, mr.getQualifierExpression());
    if (target == null) return;
    String name = mr.getName().toString();
    for (Map.Entry<TypeInfo, MethodInfo> e : implementations(target, name))
      scanBody(e.getKey(), e.getValue().tree.getBody(), ctx, 1, new HashSet<>(),
          ctx.entry() + " \u2192 " + e.getKey().simple + "." + name);
  }

  /** The parsed project type an expression such as `this`, `intake` or `Autos` refers to. */
  TypeInfo receiverType(TypeInfo ctx, ExpressionTree recv) {
    if (recv instanceof ParenthesizedTree p) return receiverType(ctx, p.getExpression());
    if (recv instanceof IdentifierTree id) {
      String n = id.getName().toString();
      if (n.equals("this") || n.equals("super")) return ctx;
      TypeInfo ft = fieldType(ctx, n);
      if (ft != null) return ft.project ? ft : null;
      TypeInfo stat = resolve(n, ctx);
      return stat != null && stat.project ? stat : null;
    }
    if (recv instanceof MemberSelectTree ms && ms.getExpression() instanceof IdentifierTree id
        && id.getName().contentEquals("this")) {
      TypeInfo ft = fieldType(ctx, ms.getIdentifier().toString());
      return ft != null && ft.project ? ft : null;
    }
    return null;
  }

  /** Methods named `name` with a body in t, its parsed supertypes, or (for interfaces) implementers. */
  List<Map.Entry<TypeInfo, MethodInfo>> implementations(TypeInfo t, String name) {
    List<Map.Entry<TypeInfo, MethodInfo>> out = new ArrayList<>();
    for (MethodInfo m : t.methods)
      if (m.name.equals(name) && m.tree.getBody() != null) out.add(Map.entry(t, m));
    if (out.isEmpty())
      for (TypeInfo s : parsedSupertypes(t, new HashSet<>()))
        for (MethodInfo m : s.methods)
          if (m.name.equals(name) && m.tree.getBody() != null) out.add(Map.entry(s, m));
    if (out.isEmpty()) {
      // An interface or abstract method (e.g. an AdvantageKit IO layer): check every implementation.
      types.values().stream().filter(x -> x.project && x != t)
          .filter(x -> parsedSupertypes(x, new HashSet<>()).contains(t))
          .sorted(Comparator.comparing(x -> x.fqn))
          .forEach(x -> {
            for (MethodInfo m : x.methods)
              if (m.name.equals(name) && m.tree.getBody() != null) out.add(Map.entry(x, m));
          });
    }
    return out;
  }

  static final int MAX_DEPTH = 4;

  /** How many if/switch statements enclose the code being scanned, along the whole call path. */
  int guardDepth = 0;

  /** Confidence for a finding that is a problem only if the code really runs every loop. */
  String loopConfidence() { return guardDepth > 0 ? "medium" : "high"; }

  String guardNote() {
    return guardDepth > 0 ? " It is inside an if or switch, so check how often that runs: once on a"
        + " change is fine." : "";
  }

  void scanBody(TypeInfo t, Tree body, Context ctx, int depth, Set<String> visited, String path) {
    if (body == null || depth > MAX_DEPTH) return;
    body.accept(new TreeScanner<Void, Void>() {
      @Override public Void visitClass(ClassTree node, Void v) {
        return null; // anonymous classes: not this loop's code
      }
      @Override public Void visitNewClass(NewClassTree nc, Void v) {
        if (OTHER_THREAD.contains(simpleOf(nc.getIdentifier().toString()))) return null;
        inspectNew(t, nc, ctx, path);
        return super.visitNewClass(nc, v);
      }
      @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
        String name = methodName(mi);
        if (OTHER_THREAD.contains(name) && mi.getMethodSelect() instanceof MemberSelectTree) return null;
        inspectCall(t, mi, name, ctx, path);
        // Follow calls into the project's own code.
        TypeInfo target = null;
        ExpressionTree sel = mi.getMethodSelect();
        if (sel instanceof IdentifierTree) target = t;
        else if (sel instanceof MemberSelectTree ms) target = receiverType(t, ms.getExpression());
        if (target != null && !isCommandFactoryCall(name)) {
          for (Map.Entry<TypeInfo, MethodInfo> e : implementations(target, name)) {
            String key = e.getKey().fqn + "#" + name + "#" + e.getValue().line;
            if (visited.add(key))
              scanBody(e.getKey(), e.getValue().tree.getBody(), ctx, depth + 1, visited,
                  path + " \u2192 " + e.getKey().simple + "." + name);
          }
        }
        return super.visitMethodInvocation(mi, v);
      }
      @Override public Void visitIf(IfTree node, Void v) {
        scan(node.getCondition(), v);
        guardDepth++;
        try { scan(node.getThenStatement(), v); scan(node.getElseStatement(), v); }
        finally { guardDepth--; }
        return null;
      }
      @Override public Void visitSwitch(SwitchTree node, Void v) {
        scan(node.getExpression(), v);
        guardDepth++;
        try { scan(node.getCases(), v); } finally { guardDepth--; }
        return null;
      }
      @Override public Void visitLambdaExpression(LambdaExpressionTree node, Void v) {
        return null; // handled by factoryArgs when it is a command; otherwise not run here
      }
      @Override public Void visitWhileLoop(WhileLoopTree node, Void v) {
        if (coroutineLoop(node, node.getStatement())) return null;
        waitingLoop(t, node, node.getCondition(), node.getStatement(), ctx, path);
        return super.visitWhileLoop(node, v);
      }
      @Override public Void visitDoWhileLoop(DoWhileLoopTree node, Void v) {
        if (coroutineLoop(node, node.getStatement())) return null;
        waitingLoop(t, node, node.getCondition(), node.getStatement(), ctx, path);
        return super.visitDoWhileLoop(node, v);
      }
      @Override public Void visitForLoop(ForLoopTree node, Void v) {
        return coroutineLoop(node, node.getStatement()) ? null : super.visitForLoop(node, v);
      }
      /** Scans a Commands v3 loop that pauses. One that yields runs once per robot loop. */
      boolean coroutineLoop(Tree loop, StatementTree statement) {
        if (!ctx.coroutine() || !callsAny(statement, PAUSING_CALLS)) return false;
        boolean everyLoop = callsAny(statement, Set.of("yield"));
        int guards = guardDepth;
        guardDepth = 0; // an if around the whole loop does not make its body run less often
        try {
          scanBody(t, statement, new Context(everyLoop, true, ctx.entry(),
              ctx.entryFile(), ctx.entryLine()), depth, new HashSet<>(), path);
        } finally {
          guardDepth = guards;
        }
        return true;
      }
    }, null);
  }

  /** True when the code calls one of these methods on some object, outside nested lambdas. */
  static boolean callsAny(Tree code, Set<String> names) {
    boolean[] found = {false};
    code.accept(new TreeScanner<Void, Void>() {
      @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
        if (mi.getMethodSelect() instanceof MemberSelectTree && names.contains(methodName(mi)))
          found[0] = true;
        return super.visitMethodInvocation(mi, v);
      }
      @Override public Void visitLambdaExpression(LambdaExpressionTree node, Void v) { return null; }
      @Override public Void visitClass(ClassTree node, Void v) { return null; }
    }, null);
    return found[0];
  }

  /** Calls that build commands rather than run code now: their bodies are checked separately. */
  static boolean isCommandFactoryCall(String name) {
    return EVERY_LOOP_ARGS.containsKey(name) || ONCE_ARG_CALLS.contains(name);
  }

  String where(Context ctx, String path) {
    String how = ctx.everyLoop() ? "every loop" : "on the robot's main thread";
    return "Runs " + how + " from " + path + ".";
  }

  void inspectCall(TypeInfo t, MethodInvocationTree mi, String name, Context ctx, String path) {
    String sel = mi.getMethodSelect().toString();
    int line = line(t.cu, mi);
    String symbol = enclosing(t, mi);
    // LOOP-BLOCK: sleeping on the main thread.
    if (sel.equals("Thread.sleep") || sel.equals("Timer.delay") || sel.endsWith("Timer.delay")
        || (name.equals("sleep") && sel.contains("TimeUnit"))) {
      Finding f = add("LOOP-BLOCK", "high", t.file, line, symbol,
          sel + "() stops the whole robot program while it waits: no other subsystem, command or"
              + " driver input runs. " + where(ctx, path),
          lineText(t.cu, line));
      if (f != null) f.related.add(related(ctx.entryFile(), ctx.entryLine(), "called from " + ctx.entry()));
      return;
    }
    if (!ctx.everyLoop()) return;
    // LOOP-CONFIG: configuring devices every loop.
    String config = configCall(mi, name);
    if (config != null) {
      Finding f = add("LOOP-CONFIG", loopConfidence(), t.file, line, symbol,
          config + " sends configuration to the device over the CAN bus each time; every loop that"
              + " floods the bus and can overrun the loop. Configure once, in the constructor. "
              + where(ctx, path) + guardNote(),
          lineText(t.cu, line));
      if (f != null) f.related.add(related(ctx.entryFile(), ctx.entryLine(), "called from " + ctx.entry()));
      return;
    }
    // LOOP-PRINT: printing every loop.
    if (sel.matches("System\\.(out|err)\\.(println|print|printf|format)")) {
      Finding f = add("LOOP-PRINT", loopConfidence(), t.file, line, symbol,
          sel + " runs 50 times a second here. Console output is slow on the robot and floods the"
              + " Driver Station log. Log the value instead (DataLog, AdvantageKit, or a dashboard"
              + " entry). " + where(ctx, path) + guardNote(),
          lineText(t.cu, line));
      if (f != null) f.related.add(related(ctx.entryFile(), ctx.entryLine(), "called from " + ctx.entry()));
    }
  }

  /** A description of the device-configuration call, or null. */
  static String configCall(MethodInvocationTree mi, String name) {
    if (!(mi.getMethodSelect() instanceof MemberSelectTree ms)) return null;
    ExpressionTree recv = ms.getExpression();
    if (name.equals("apply") && recv instanceof MethodInvocationTree inner
        && methodName(inner).equals("getConfigurator"))
      return "getConfigurator().apply(...)";
    if (recv instanceof IdentifierTree id && id.getName().contentEquals("this")) return null;
    if (name.equals("configure") && mi.getArguments().size() >= 2) return "configure(...)";
    if (Set.of("burnFlash", "restoreFactoryDefaults", "setSmartCurrentLimit", "configFactoryDefault",
        "configAllSettings", "optimizeBusUtilization").contains(name)) return name + "(...)";
    if (name.matches("config(Supply|Stator)CurrentLimit|configPeakOutput(Forward|Reverse)"
        + "|configNominalOutput(Forward|Reverse)|configVoltageCompSaturation|config_k[PIDF]"))
      return name + "(...)";
    return null;
  }

  void waitingLoop(TypeInfo t, Tree loop, ExpressionTree cond, StatementTree body, Context ctx,
      String path) {
    boolean[] waits = {false};
    cond.accept(new TreeScanner<Void, Void>() {
      @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
        if (WAIT_CONDITION_CALLS.contains(methodName(mi))) waits[0] = true;
        return super.visitMethodInvocation(mi, v);
      }
    }, null);
    if (!waits[0]) return;
    boolean[] exits = {false};
    if (body != null) body.accept(new TreeScanner<Void, Void>() {
      @Override public Void visitBreak(BreakTree b, Void v) {
        exits[0] = true;
        return null;
      }
      @Override public Void visitReturn(ReturnTree r, Void v) {
        exits[0] = true;
        return null;
      }
      @Override public Void visitThrow(ThrowTree r, Void v) {
        exits[0] = true;
        return null;
      }
    }, null);
    if (exits[0]) return;
    int line = line(t.cu, loop);
    Finding f = add("LOOP-BLOCK", "medium", t.file, line, enclosing(t, loop),
        "This loop waits for a sensor, timer or mechanism. Nothing else in the robot program runs"
            + " until it finishes, and the value it waits on may never change while it blocks. "
            + (ctx.coroutine() ? "Call coroutine.yield() in the loop, or use coroutine.waitUntil(...). "
                : "Let a command wait instead (isFinished(), until(...), waitUntil(...)). ")
            + where(ctx, path),
        lineText(t.cu, line));
    if (f != null) f.related.add(related(ctx.entryFile(), ctx.entryLine(), "called from " + ctx.entry()));
  }

  /** "Type.method" for the method that contains tree. */
  String enclosing(TypeInfo t, Tree tree) {
    long pos = positions.getStartPosition(t.cu, tree);
    for (TypeInfo x : types.values()) {
      if (x.cu != t.cu) continue;
      for (MethodInfo m : x.methods) {
        long s = positions.getStartPosition(x.cu, m.tree), e = positions.getEndPosition(x.cu, m.tree);
        if (s <= pos && pos < e) return x.simple + "." + (m.isConstructor ? x.simple : m.name);
      }
    }
    return t.simple;
  }

  String lineText(CompilationUnitTree cu, int line) {
    String src = sources.get(cu);
    if (src == null || line <= 0) return null;
    String[] lines = src.split("\\R", -1);
    return line <= lines.length ? lines[line - 1].trim() : null;
  }

  // ---------------------------------------------------------------------------------------------
  // CAN-DUP
  // ---------------------------------------------------------------------------------------------

  /** CAN device classes, grouped by the kind of device that must have a unique ID on a bus. */
  static final Map<String, String> CAN_KIND = new HashMap<>();
  static {
    for (String s : List.of("TalonFX", "TalonFXS", "TalonSRX", "WPI_TalonFX", "WPI_TalonSRX",
        "VictorSPX", "WPI_VictorSPX")) CAN_KIND.put(s, "CTRE motor controller");
    CAN_KIND.put("CANcoder", "CTRE CANcoder");
    CAN_KIND.put("CANCoder", "CTRE CANcoder");
    CAN_KIND.put("Pigeon2", "CTRE Pigeon");
    CAN_KIND.put("WPI_Pigeon2", "CTRE Pigeon");
    CAN_KIND.put("PigeonIMU", "CTRE Pigeon");
    CAN_KIND.put("CANdle", "CTRE CANdle");
    CAN_KIND.put("CANrange", "CTRE CANrange");
    CAN_KIND.put("CANdi", "CTRE CANdi");
    for (String s : List.of("SparkMax", "SparkFlex", "CANSparkMax", "CANSparkFlex"))
      CAN_KIND.put(s, "REV motor controller");
    CAN_KIND.put("CANandcoder", "Redux Canandcoder");
    CAN_KIND.put("Canandcoder", "Redux Canandcoder");
    CAN_KIND.put("Canandgyro", "Redux Canandgyro");
    CAN_KIND.put("LaserCan", "Grapple LaserCAN");
  }
  static final Set<String> CTRE_KINDS = Set.of("CTRE motor controller", "CTRE CANcoder",
      "CTRE Pigeon", "CTRE CANdle", "CTRE CANrange", "CTRE CANdi");

  record CanDevice(String kind, String type, String bus, String id, String file, int line,
      String symbol, String evidence, TypeInfo owner, String holder) {}

  /**
   * True when two classes are alternatives that never run together: one extends the other, or both
   * implement the same project interface or abstract base that is not itself a subsystem, command or
   * robot class (for example ShooterIOSim and ShooterIOTalonFX both implementing ShooterIO, or one
   * IO class per robot variant). Devices in alternatives may share a CAN ID.
   */
  boolean alternatives(TypeInfo a, TypeInfo b) {
    if (a == b) return false;
    if (exclusiveCreation(a, b)) return true;
    List<TypeInfo> sa = parsedSupertypes(a, new HashSet<>()), sb = parsedSupertypes(b, new HashSet<>());
    if (sa.contains(b) || sb.contains(a)) return true;
    for (TypeInfo s : sa) {
      if (!sb.contains(s) || isSubsystem(s) || isCommandClass(s) || isRobotClass(s)) continue;
      boolean isAbstract = s.tree.getModifiers().getFlags().contains(Modifier.ABSTRACT);
      if (s.kind.equals("interface") || isAbstract) return true;
    }
    return false;
  }

  /** For each project class: the branches (if/else, switch case) around each place it is created. */
  Map<TypeInfo, List<Map<Tree, Integer>>> creationSites;

  Map<TypeInfo, List<Map<Tree, Integer>>> creationSites() {
    if (creationSites != null) return creationSites;
    creationSites = new HashMap<>();
    for (TypeInfo t : types.values()) {
      if (!t.project) continue;
      Deque<Map.Entry<Tree, Integer>> branches = new ArrayDeque<>();
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        member.accept(new TreeScanner<Void, Void>() {
          void branch(Tree node, int index, Tree child) {
            if (child == null) return;
            branches.push(Map.entry(node, index));
            try { scan(child, null); } finally { branches.pop(); }
          }
          @Override public Void visitIf(IfTree node, Void v) {
            scan(node.getCondition(), v);
            branch(node, 0, node.getThenStatement());
            branch(node, 1, node.getElseStatement());
            return null;
          }
          @Override public Void visitSwitch(SwitchTree node, Void v) {
            scan(node.getExpression(), v);
            for (int i = 0; i < node.getCases().size(); i++) branch(node, i, node.getCases().get(i));
            return null;
          }
          @Override public Void visitSwitchExpression(SwitchExpressionTree node, Void v) {
            scan(node.getExpression(), v);
            for (int i = 0; i < node.getCases().size(); i++) branch(node, i, node.getCases().get(i));
            return null;
          }
          @Override public Void visitConditionalExpression(ConditionalExpressionTree node, Void v) {
            scan(node.getCondition(), v);
            branch(node, 0, node.getTrueExpression());
            branch(node, 1, node.getFalseExpression());
            return null;
          }
          @Override public Void visitNewClass(NewClassTree nc, Void v) {
            TypeInfo created = resolve(nc.getIdentifier().toString().replaceAll("<.*>", ""), t);
            if (created != null && created.project) {
              Map<Tree, Integer> site = new IdentityHashMap<>();
              for (Map.Entry<Tree, Integer> e : branches) site.put(e.getKey(), e.getValue());
              creationSites.computeIfAbsent(created, k -> new ArrayList<>()).add(site);
            }
            return super.visitNewClass(nc, v);
          }
        }, null);
      }
    }
    return creationSites;
  }

  /**
   * True when both classes are created only in different branches of the same if/else or switch, so
   * they never exist together (for example one IO class per robot in a switch on the robot type).
   */
  boolean exclusiveCreation(TypeInfo a, TypeInfo b) {
    List<Map<Tree, Integer>> sa = creationSites().get(a), sb = creationSites().get(b);
    if (sa == null || sb == null) return false;
    for (Map<Tree, Integer> x : sa)
      for (Map<Tree, Integer> y : sb) {
        boolean apart = false;
        for (Map.Entry<Tree, Integer> e : x.entrySet()) {
          Integer other = y.get(e.getKey());
          if (other != null && !other.equals(e.getValue())) { apart = true; break; }
        }
        if (!apart) return false;
      }
    return true;
  }

  /** Every CAN device created in project code whose ID reads as a number. unresolved counts the rest. */
  List<CanDevice> canDevices(int[] unresolved) {
    List<CanDevice> devices = new ArrayList<>();
    for (TypeInfo t : types.values().stream().filter(x -> x.project)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        Deque<String> holders = new ArrayDeque<>();
        member.accept(new TreeScanner<Void, Void>() {
          @Override public Void visitVariable(VariableTree vt, Void v) {
            holders.push(vt.getName().toString());
            try { return super.visitVariable(vt, v); } finally { holders.pop(); }
          }
          @Override public Void visitAssignment(AssignmentTree a, Void v) {
            String target = a.getVariable().toString().replaceFirst("^this\\.", "");
            holders.push(target);
            try { return super.visitAssignment(a, v); } finally { holders.pop(); }
          }
          @Override public Void visitNewClass(NewClassTree nc, Void v) {
            String type = simpleOf(nc.getIdentifier().toString().replaceAll("<.*>", ""));
            String kind = CAN_KIND.get(type);
            if (kind != null && !nc.getArguments().isEmpty()) {
              // REVLib 2027 takes the bus first: new SparkMax(CANPort.CAN_S0, id, type).
              boolean busFirst = kind.equals("REV motor controller") && nc.getArguments().size() >= 3;
              String id = constantValue(t, nc.getArguments().get(busFirst ? 1 : 0), 0).trim();
              if (id.matches("\\d+")) {
                String bus = busFirst ? busName(t, nc.getArguments().get(0)) : "";
                if (CTRE_KINDS.contains(kind) && nc.getArguments().size() >= 2)
                  bus = busName(t, nc.getArguments().get(1));
                int line = line(t.cu, nc);
                String where = enclosing(t, nc);
                String holder = holders.isEmpty() ? where : t.simple + "." + holders.peek();
                devices.add(new CanDevice(kind, type, bus, id, t.file, line, where,
                    lineText(t.cu, line), t, holder));
              } else {
                unresolved[0]++;
              }
            }
            return super.visitNewClass(nc, v);
          }
        }, null);
      }
    }
    return devices;
  }

  void checkCanIds() {
    int[] unresolved = {0};
    List<CanDevice> devices = canDevices(unresolved);
    Map<String, List<CanDevice>> byKey = new TreeMap<>();
    for (CanDevice d : devices)
      byKey.computeIfAbsent(d.kind() + "|" + d.bus() + "|" + d.id(), k -> new ArrayList<>()).add(d);
    int skipped = 0;
    for (List<CanDevice> group : byKey.values()) {
      if (group.size() < 2) continue;
      // Keep only devices that clash with a device in a class that can run at the same time.
      List<CanDevice> same = group.stream().filter(d -> group.stream().anyMatch(o -> o != d
          && !alternatives(d.owner(), o.owner()))).toList();
      if (same.size() < 2) { skipped++; continue; }
      CanDevice first = same.get(0);
      String bus = first.bus().isEmpty() ? "the roboRIO CAN bus" : "CAN bus \"" + first.bus() + "\"";
      Finding f = add("CAN-DUP", "medium", first.file(), first.line(), first.symbol(),
          same.size() + " " + first.kind() + "s use CAN ID " + first.id() + " on " + bus
              + ". Only one of them will answer; the other will not move or will report errors. Give"
              + " each its own ID (and check the IDs set in Phoenix Tuner or REV Hardware Client).",
          first.evidence());
      if (f != null)
        for (CanDevice d : same.subList(1, same.size()))
          f.related.add(related(d.file(), d.line(), d.type() + " with the same ID"));
    }
    if (skipped > 0)
      warnings.add(skipped + " CAN ID(s) are shared only by alternative implementations (for"
          + " example a real and a simulated IO class, or one class per robot); these were not"
          + " reported, because only one of them is created at a time.");
    if (unresolved[0] > 0)
      warnings.add(unresolved[0] + " CAN device ID(s) could not be read as a number (passed in as a"
          + " parameter or computed), so they were not checked for duplicates.");
  }

  String busName(TypeInfo t, ExpressionTree arg) {
    if (arg instanceof NewClassTree nc && simpleOf(nc.getIdentifier().toString()).equals("CANBus")) {
      return nc.getArguments().isEmpty() ? "" : constantValue(t, nc.getArguments().get(0), 0);
    }
    if (arg instanceof IdentifierTree id) {
      FieldInfo f = findField(t, id.getName().toString());
      if (f != null && f.init != null) return busName(t, f.init);
    }
    if (arg instanceof MemberSelectTree ms) {
      TypeInfo owner = resolve(ms.getExpression().toString(), t);
      if (owner != null) {
        FieldInfo f = owner.fields.get(ms.getIdentifier().toString());
        if (f != null && f.init != null) return busName(owner, f.init);
      }
    }
    String v = constantValue(t, arg, 0);
    return v.equals("rio") ? "" : v;
  }

  // ---------------------------------------------------------------------------------------------
  // BIND-DUP
  // ---------------------------------------------------------------------------------------------

  void checkBindings() {
    Set<String> all = types.values().stream().filter(t -> t.project).map(t -> t.fqn)
        .collect(Collectors.toCollection(TreeSet::new));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> bindings = (List<Map<String, Object>>) (List<?>) extractBindings(all).get("bindings");
    Map<String, List<Map<String, Object>>> groups = new TreeMap<>();
    for (Map<String, Object> b : bindings) {
      if ("(custom trigger)".equals(b.get("controller"))) continue;
      String key = b.get("declaredIn") + "|" + b.get("controller") + "|" + b.get("trigger") + "|"
          + b.get("binding");
      groups.computeIfAbsent(key, k -> new ArrayList<>()).add(b);
    }
    for (List<Map<String, Object>> same : groups.values()) {
      if (same.size() < 2) continue;
      Map<String, Object> first = same.get(0);
      String port = String.valueOf(first.get("controllerPort"));
      String file = String.valueOf(first.get("file"));
      int line = (Integer) first.get("line");
      TypeInfo t = types.get(String.valueOf(first.get("declaredIn")));
      Finding f = add("BIND-DUP", "high", file, line, t == null ? null : t.simple,
          "Controller " + first.get("controller") + (port.isEmpty() ? "" : " (port " + port + ")")
              + ", " + first.get("trigger") + "." + first.get("binding") + "(...) is bound "
              + same.size() + " times, so one press starts every one of these commands at once:"
              + same.stream().map(b -> " " + b.get("command")).collect(Collectors.joining(";"))
              + ". If that is intended, compose them into one command so it is clear.",
          t == null ? null : lineText(t.cu, line));
      if (f != null)
        for (Map<String, Object> b : same.subList(1, same.size()))
          f.related.add(related(String.valueOf(b.get("file")), (Integer) b.get("line"),
              "same button, runs " + b.get("command")));
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Shared helpers for the command and motor rules
  // ---------------------------------------------------------------------------------------------

  /** The type of a name: a parameter or local variable declared in scope, else a field. */
  TypeInfo typeOfName(TypeInfo t, Tree scope, String name) {
    if (name == null) return null;
    if (name.equals("this")) return t;
    if (scope != null) {
      TypeInfo[] found = {null};
      scope.accept(new TreeScanner<Void, Void>() {
        @Override public Void visitVariable(VariableTree vt, Void v) {
          if (found[0] == null && vt.getName().contentEquals(name) && vt.getType() != null) {
            List<String> n = typeNames(vt.getType());
            if (!n.isEmpty()) found[0] = resolve(n.get(0), t);
          }
          return super.visitVariable(vt, v);
        }
        @Override public Void visitClass(ClassTree node, Void v) { return null; }
      }, null);
      if (found[0] != null) return found[0];
    }
    return fieldType(t, name);
  }

  /** The type an expression such as `shooter`, `this.shooter` or `this` refers to, or null. */
  TypeInfo exprType(TypeInfo t, Tree scope, ExpressionTree e) {
    if (e instanceof ParenthesizedTree p) return exprType(t, scope, p.getExpression());
    if (e instanceof IdentifierTree id) return typeOfName(t, scope, id.getName().toString());
    if (e instanceof MemberSelectTree ms && ms.getExpression() instanceof IdentifierTree id
        && id.getName().contentEquals("this"))
      return fieldType(t, ms.getIdentifier().toString());
    return null;
  }

  boolean projectSubsystem(TypeInfo t) {
    return t != null && t.project && isSubsystem(t);
  }

  /** Method names that read or reset state rather than drive the mechanism. */
  static final Pattern NOT_ACTUATING = Pattern.compile(
      "(get|is|has|can|should|at|reset|zero|log|record|print|publish|seed|register|update|refresh"
          + "|add|clear|display|report|calculate|to)([A-Z_].*)?");

  /** True when `name` is a project method of the subsystem (or its supertypes) that returns void. */
  boolean actuates(TypeInfo sub, String name) {
    if (NOT_ACTUATING.matcher(name).matches()) return false;
    List<TypeInfo> chain = new ArrayList<>();
    chain.add(sub);
    chain.addAll(parsedSupertypes(sub, new HashSet<>()));
    for (TypeInfo c : chain)
      for (MethodInfo m : c.methods)
        if (m.name.equals(name) && !m.isConstructor && "void".equals(m.returnType)) return true;
    return false;
  }

  /** True when the class's first library superclass is Command or CommandBase (not a group or PIDCommand). */
  boolean plainCommand(TypeInfo t) {
    TypeInfo c = t;
    for (int i = 0; i < 10 && c != null; i++) {
      if (c.extendsNames.isEmpty()) return false;
      String sup = c.extendsNames.get(0);
      TypeInfo next = resolveNoSuper(sup, c);
      if (next == null || !next.project) {
        String q = qualify(sup, c);
        String simple = simpleOf(q);
        return (simple.equals("Command") || simple.equals("CommandBase"))
            && (isWpilibCommandPkg(q) || !q.contains("."));
      }
      c = next;
    }
    return false;
  }

  boolean usesCommandsV3(TypeInfo t) {
    for (TypeInfo o = t; o != null; o = o.outer) {
      for (String i : o.singleImports) if (i.startsWith("org.wpilib.command3")) return true;
      for (String i : o.starImports) if (i.startsWith("org.wpilib.command3")) return true;
    }
    return false;
  }

  static boolean isAbstract(TypeInfo t) {
    return t.tree.getModifiers().getFlags().contains(Modifier.ABSTRACT);
  }

  // ---------------------------------------------------------------------------------------------
  // CMD-NO-REQUIREMENT
  // ---------------------------------------------------------------------------------------------

  /** Inline command factories and constructors: how many leading arguments are the code to run. */
  static final Map<String, Integer> INLINE_COMMANDS = Map.of(
      "run", 1, "runOnce", 1, "runEnd", 2, "startEnd", 2, "RunCommand", 1, "InstantCommand", 1,
      "StartEndCommand", 2, "FunctionalCommand", 4);

  record Use(TypeInfo subsystem, String call, int line) {}

  /** Calls in `body` that drive a project subsystem: shooter.setSpeed(...), shooter::stop, or setSpeed(...) inside one. */
  List<Use> drives(TypeInfo t, Tree scope, Tree body) {
    List<Use> out = new ArrayList<>();
    if (body == null) return out;
    body.accept(new TreeScanner<Void, Void>() {
      @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
        String name = methodName(mi);
        TypeInfo recv = null;
        String recvText = null;
        if (mi.getMethodSelect() instanceof MemberSelectTree ms) {
          recv = exprType(t, scope, ms.getExpression());
          recvText = ms.getExpression().toString();
        } else if (mi.getMethodSelect() instanceof IdentifierTree) {
          recv = t;
          recvText = null;
        }
        if (projectSubsystem(recv) && actuates(recv, name))
          out.add(new Use(recv, (recvText == null ? "" : recvText + ".") + name + "(...)",
              line(t.cu, mi)));
        return super.visitMethodInvocation(mi, v);
      }
      @Override public Void visitMemberReference(MemberReferenceTree mr, Void v) {
        TypeInfo recv = exprType(t, scope, mr.getQualifierExpression());
        String name = mr.getName().toString();
        if (projectSubsystem(recv) && actuates(recv, name))
          out.add(new Use(recv, mr.toString(), line(t.cu, mr)));
        return super.visitMemberReference(mr, v);
      }
      @Override public Void visitClass(ClassTree node, Void v) { return null; }
    }, null);
    return out;
  }

  /** True when `req` covers subsystem `s` (the same class, or one is a supertype of the other). */
  boolean covers(Collection<TypeInfo> req, TypeInfo s) {
    for (TypeInfo r : req) {
      if (r == s) return true;
      if (parsedSupertypes(s, new HashSet<>()).contains(r) || parsedSupertypes(r, new HashSet<>()).contains(s))
        return true;
    }
    return false;
  }

  /** Types listed as requirements; null if any of them cannot be worked out. */
  List<TypeInfo> requirementTypes(TypeInfo t, Tree scope, List<? extends ExpressionTree> args) {
    List<TypeInfo> out = new ArrayList<>();
    for (ExpressionTree a : args) {
      TypeInfo r = exprType(t, scope, a);
      if (r == null) return null;
      out.add(r);
    }
    return out;
  }

  /** Inline commands missing a requirement, grouped by class, method and subsystem before reporting. */
  final Map<String, List<Object[]>> inlineMissing = new LinkedHashMap<>();

  void checkRequirements() {
    for (TypeInfo t : types.values().stream().filter(x -> x.project)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      if (usesCommandsV3(t)) continue;
      if (isCommandClass(t) && plainCommand(t) && !isAbstract(t) && t.kind.equals("class"))
        checkCommandClassRequirements(t);
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        member.accept(new TreeScanner<Void, Void>() {
          @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
            String name = methodName(mi);
            if (INLINE_COMMANDS.containsKey(name) && inlineCommandsCall(t, mi))
              checkInline(t, member, name, mi.getArguments(), mi);
            return super.visitMethodInvocation(mi, v);
          }
          @Override public Void visitNewClass(NewClassTree nc, Void v) {
            String name = simpleOf(nc.getIdentifier().toString().replaceAll("<.*>", ""));
            if (INLINE_COMMANDS.containsKey(name) && Character.isUpperCase(name.charAt(0))
                && nc.getClassBody() == null)
              checkInline(t, member, name, nc.getArguments(), nc);
            return super.visitNewClass(nc, v);
          }
        }, null);
      }
    }
    reportInline();
  }

  /** One finding per class, method and subsystem, so a method with five such commands reads as one problem. */
  void reportInline() {
    for (List<Object[]> group : inlineMissing.values()) {
      TypeInfo t = (TypeInfo) group.get(0)[0];
      String name = (String) group.get(0)[1];
      Use first = (Use) group.get(0)[2];
      int line = (Integer) group.get(0)[3];
      String symbol = (String) group.get(0)[4];
      String sub = first.subsystem().simple;
      boolean inSubsystem = first.subsystem() == t;
      String field = Character.toLowerCase(sub.charAt(0)) + sub.substring(1);
      String how = inSubsystem
          ? "use the subsystem's own " + name + "(...) (without Commands.) or pass this as the last argument"
          : Character.isUpperCase(name.charAt(0)) ? "pass the subsystem as the last argument"
          : "use " + field + "." + name + "(...) or pass the subsystem as the last argument";
      String count = group.size() == 1 ? name + "(...) drives "
          : group.size() + (inSubsystem ? " Commands factories in this class drive " : " inline commands here drive ");
      Finding f = add("CMD-NO-REQUIREMENT", "medium", t.file, line, symbol,
          count + sub + " (" + first.call() + ") without requiring it. The scheduler then lets"
              + " another command drive the same motors at the same time, and the two fight; a new "
              + sub + " command will not interrupt this one. To fix, " + how + ".",
          lineText(t.cu, line));
      if (f != null)
        for (Object[] g : group.subList(1, group.size()))
          f.related.add(related(t.file, (Integer) g[3], "also drives " + sub + " without requiring it"));
    }
  }

  /** Commands.run(...) or a static-imported run(...): not a subsystem's own run(...), which requires it. */
  boolean inlineCommandsCall(TypeInfo t, MethodInvocationTree mi) {
    ExpressionTree sel = mi.getMethodSelect();
    if (sel instanceof MemberSelectTree ms) {
      String recv = ms.getExpression().toString();
      return recv.equals("Commands") || recv.endsWith(".Commands");
    }
    if (sel instanceof IdentifierTree id) {
      if (isSubsystem(t) || isCommandClass(t)) return false;
      String n = id.getName().toString();
      for (TypeInfo o = t; o != null; o = o.outer)
        for (MethodInfo m : o.methods) if (m.name.equals(n)) return false;
      for (String imp : t.singleImports) if (imp.endsWith("Commands." + n)) return true;
      for (String imp : t.starImports) if (imp.endsWith("Commands")) return true;
    }
    return false;
  }

  void checkInline(TypeInfo t, Tree scope, String name, List<? extends ExpressionTree> args, Tree site) {
    int code = INLINE_COMMANDS.get(name);
    if (args.size() < code) return;
    List<TypeInfo> req = requirementTypes(t, scope, args.subList(code, args.size()));
    if (req == null) return;
    List<Use> uses = new ArrayList<>();
    for (ExpressionTree a : args.subList(0, code)) {
      if (a instanceof LambdaExpressionTree lt) uses.addAll(drives(t, scope, lt.getBody()));
      else if (a instanceof MemberReferenceTree) uses.addAll(drives(t, scope, a));
    }
    Map<TypeInfo, Use> missing = new LinkedHashMap<>();
    for (Use u : uses) if (!covers(req, u.subsystem())) missing.putIfAbsent(u.subsystem(), u);
    int line = line(t.cu, site);
    String symbol = enclosing(t, site);
    for (Use u : missing.values())
      inlineMissing.computeIfAbsent(t.fqn + "|" + (u.subsystem() == t ? "" : symbol) + "|"
          + u.subsystem().fqn, k -> new ArrayList<>())
          .add(new Object[] {t, name, u, line, symbol});
  }

  void checkCommandClassRequirements(TypeInfo t) {
    List<TypeInfo> chain = new ArrayList<>();
    chain.add(t);
    for (TypeInfo s : parsedSupertypes(t, new HashSet<>())) if (s.project) chain.add(s);
    List<TypeInfo> req = new ArrayList<>();
    boolean[] unknown = {false};
    for (TypeInfo c : chain) {
      for (MethodInfo m : c.methods) {
        if (m.tree.getBody() == null) continue;
        m.tree.getBody().accept(new TreeScanner<Void, Void>() {
          @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
            String n = methodName(mi);
            boolean superCall = mi.getMethodSelect() instanceof IdentifierTree id
                && id.getName().contentEquals("super");
            if (n.equals("addRequirements") || (superCall && c == t)) {
              for (ExpressionTree a : mi.getArguments()) {
                TypeInfo r = exprType(c, m.tree, a);
                if (r != null && projectSubsystem(r)) req.add(r);
                else if (n.equals("addRequirements")) unknown[0] = true;
              }
            }
            return super.visitMethodInvocation(mi, v);
          }
        }, null);
      }
    }
    if (unknown[0]) return;
    Map<TypeInfo, Use> missing = new LinkedHashMap<>();
    for (MethodInfo m : t.methods) {
      if (m.isConstructor || m.tree.getBody() == null) continue;
      for (Use u : drives(t, m.tree, m.tree.getBody()))
        if (u.subsystem() != t && !covers(req, u.subsystem())) missing.putIfAbsent(u.subsystem(), u);
    }
    if (missing.isEmpty()) return;
    Use first = missing.values().iterator().next();
    String subs = missing.keySet().stream().map(s -> s.simple).collect(Collectors.joining(" and "));
    String field = first.call().contains(".") ? first.call().substring(0, first.call().indexOf('.')) : "the subsystem";
    Finding f = add("CMD-NO-REQUIREMENT", "medium", t.file, t.line, t.simple,
        t.simple + " drives " + subs + " (" + first.call() + ") but never requires it. The"
            + " scheduler then lets another command drive the same motors at the same time, and this"
            + " command is not interrupted when a new " + first.subsystem().simple + " command starts."
            + " Call addRequirements(" + field + ") in the constructor.",
        lineText(t.cu, t.line));
    if (f != null)
      for (Use u : missing.values()) f.related.add(related(t.file, u.line(), "drives " + u.subsystem().simple));
  }

  // ---------------------------------------------------------------------------------------------
  // CMD-NEVER-ENDS
  // ---------------------------------------------------------------------------------------------

  /** Bindings that start a command and never cancel it. */
  static final Set<String> START_ONLY_BINDINGS = Set.of("onTrue", "onFalse", "onChange",
      "whenPressed", "whenReleased", "whenActive");
  /** Decorators and groups that end the command they wrap. */
  static final Set<String> ENDING_CALLS = Set.of("until", "withTimeout", "onlyWhile", "raceWith",
      "withDeadline", "deadlineFor", "deadlineWith", "race", "deadline", "RaceCommandGroup",
      "ParallelRaceGroup", "ParallelDeadlineGroup");
  /** Decorators whose result ends when what they wrap ends. */
  static final Set<String> PASS_THROUGH = Set.of("withName", "ignoringDisable", "withInterruptBehavior",
      "asProxy", "finallyDo", "handleInterrupt", "beforeStarting", "unless", "onlyIf", "andThen",
      "alongWith", "sequence", "parallel");
  /** Factories that build a command that never ends. */
  static final Set<String> ENDLESS_FACTORIES = Set.of("run", "runEnd", "startEnd", "idle",
      "startRun");

  /** Set by endless(): the endless command requires no subsystem, so nothing can interrupt it. */
  boolean endlessUnrequired;

  /** True for Commands.run(...) or new RunCommand(...) given no subsystem to require. */
  static boolean noRequirementArgs(String name, List<? extends ExpressionTree> args) {
    Integer code = INLINE_COMMANDS.get(name);
    if (code == null && name.equals("idle")) return args.isEmpty();
    return code != null && args.size() == code;
  }

  /** Why the command an expression builds never ends, or null if it ends (or it cannot tell). */
  String endless(TypeInfo t, Tree scope, ExpressionTree e, int depth) {
    if (e == null || depth > 4) return null;
    if (e instanceof ParenthesizedTree p) return endless(t, scope, p.getExpression(), depth);
    if (e instanceof MethodInvocationTree mi) {
      String name = methodName(mi);
      ExpressionTree recv = mi.getMethodSelect() instanceof MemberSelectTree ms ? ms.getExpression() : null;
      if (ENDING_CALLS.contains(name)) return null;
      if (name.equals("repeatedly")) return "repeatedly() restarts it forever";
      if (PASS_THROUGH.contains(name)) {
        String r = recv == null || recv.toString().endsWith("Commands") ? null : endless(t, scope, recv, depth);
        if (r != null) return r;
        if (Set.of("andThen", "alongWith", "sequence", "parallel").contains(name))
          for (ExpressionTree a : mi.getArguments()) {
            String ra = endless(t, scope, a, depth);
            if (ra != null) return ra;
          }
        return null;
      }
      if (ENDLESS_FACTORIES.contains(name)) {
        boolean factory = recv == null ? isSubsystem(t) || inlineCommandsCall(t, mi)
            : recv.toString().endsWith("Commands") || projectSubsystem(exprType(t, scope, recv));
        if (factory) {
          boolean inline = recv == null ? !isSubsystem(t) : recv.toString().endsWith("Commands");
          if (inline && noRequirementArgs(name, mi.getArguments())) endlessUnrequired = true;
          return (recv == null ? "" : recv + ".") + name + "(...) never ends by itself";
        }
      }
      // A project method that returns a command: look at what it returns.
      TypeInfo owner = recv == null ? t : exprType(t, scope, recv);
      if (owner == null && recv != null) owner = receiverType(t, recv);
      if (owner == null || !owner.project) return null;
      List<MethodInfo> ms = new ArrayList<>(methodsNamed(owner, name));
      for (TypeInfo s : parsedSupertypes(owner, new HashSet<>())) ms.addAll(methodsNamed(s, name));
      MethodInfo m = ms.stream().filter(x -> x.tree.getBody() != null
          && x.tree.getParameters().size() == mi.getArguments().size()).findFirst().orElse(null);
      if (m == null) return null;
      TypeInfo mOwner = owner;
      for (TypeInfo c : types.values()) if (c.methods.contains(m)) mOwner = c;
      List<ExpressionTree> returns = new ArrayList<>();
      m.tree.getBody().accept(new TreeScanner<Void, Void>() {
        @Override public Void visitReturn(ReturnTree r, Void v) {
          if (r.getExpression() != null) returns.add(r.getExpression());
          return null;
        }
        @Override public Void visitLambdaExpression(LambdaExpressionTree l, Void v) { return null; }
        @Override public Void visitClass(ClassTree c, Void v) { return null; }
      }, null);
      if (returns.isEmpty()) return null;
      String why = null;
      for (ExpressionTree r : returns) {
        String w = endless(mOwner, m.tree, r, depth + 1);
        if (w == null) return null;
        if (why == null) why = w;
      }
      return why + " (returned by " + mOwner.simple + "." + name + "())";
    }
    if (e instanceof NewClassTree nc) {
      if (nc.getClassBody() != null) return null;
      String name = simpleOf(nc.getIdentifier().toString().replaceAll("<.*>", ""));
      if (name.equals("RunCommand") || name.equals("StartEndCommand")) {
        if (noRequirementArgs(name, nc.getArguments())) endlessUnrequired = true;
        return "new " + name + "(...) never ends by itself";
      }
      if (ENDING_CALLS.contains(name)) return null;
      TypeInfo c = resolve(nc.getIdentifier().toString().replaceAll("<.*>", ""), t);
      if (c == null || !c.project || !isCommandClass(c) || !plainCommand(c)) return null;
      MethodInfo fin = null;
      List<TypeInfo> chain = new ArrayList<>();
      chain.add(c);
      for (TypeInfo s : parsedSupertypes(c, new HashSet<>())) if (s.project) chain.add(s);
      for (TypeInfo x : chain)
        for (MethodInfo m : x.methods)
          if (fin == null && m.name.equals("isFinished") && m.paramTypeNames.isEmpty()) fin = m;
      if (fin == null) return c.simple + " has no isFinished(), so it never ends";
      if (fin.tree.getBody() != null) {
        List<? extends StatementTree> st = fin.tree.getBody().getStatements();
        if (st.size() == 1 && st.get(0) instanceof ReturnTree r && r.getExpression() != null
            && r.getExpression().toString().equals("false"))
          return c.simple + ".isFinished() always returns false";
      }
      return null;
    }
    if (e instanceof IdentifierTree id) {
      FieldInfo f = findField(t, id.getName().toString());
      if (f != null && f.init != null) return endless(t, null, f.init, depth + 1);
    }
    return null;
  }

  void checkNeverEnds() {
    for (TypeInfo t : types.values().stream().filter(x -> x.project)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      if (usesCommandsV3(t)) continue;
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        member.accept(new TreeScanner<Void, Void>() {
          @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
            String name = methodName(mi);
            if (START_ONLY_BINDINGS.contains(name) && mi.getArguments().size() == 1
                && mi.getMethodSelect() instanceof MemberSelectTree) {
              endlessUnrequired = false;
              String why = endless(t, member, mi.getArguments().get(0), 0);
              if (why != null) {
                int line = line(t.cu, mi);
                String rest = endlessUnrequired
                    ? " It requires no subsystem, so no other command can interrupt it: it runs for the"
                        + " rest of the match (until the robot is disabled). End it with until(...) or"
                        + " withTimeout(...), use runOnce(...) if it should happen once, or use"
                        + " whileTrue(...) if it should run only while the button is held."
                    : " It keeps running for the rest of the match unless another command that needs the"
                        + " same subsystem interrupts it, and meanwhile that subsystem's default command"
                        + " (for example driving with the joysticks) does not run. If it should run only while the button is held,"
                        + " use whileTrue(...); otherwise end it with until(...) or withTimeout(...)."
                        + " Holding a setpoint until the next command on purpose is fine: then say so in"
                        + " a comment.";
                add("CMD-NEVER-ENDS", endlessUnrequired ? "high" : "medium", t.file, line,
                    enclosing(t, mi),
                    "This binding starts the command with " + name + "(...), and nothing ends it: "
                        + why + "." + rest,
                    lineText(t.cu, line));
              }
            }
            return super.visitMethodInvocation(mi, v);
          }
        }, null);
      }
    }
  }

  // ---------------------------------------------------------------------------------------------
  // MOTOR-NO-CURRENT-LIMIT
  // ---------------------------------------------------------------------------------------------

  /** Motor controllers that support a current limit (Victor SPX does not). */
  static final Set<String> LIMITABLE_MOTORS = Set.of("TalonFX", "TalonFXS", "TalonSRX", "WPI_TalonFX",
      "WPI_TalonSRX", "SparkMax", "SparkFlex", "CANSparkMax", "CANSparkFlex");
  static final Pattern CURRENT_LIMIT = Pattern.compile("(?i)current_?limit");

  /** Source text of a type without its nested classes. */
  String ownText(TypeInfo t) {
    StringBuilder b = new StringBuilder();
    for (Tree m : t.tree.getMembers()) if (!(m instanceof ClassTree)) b.append(text(t.cu, m)).append('\n');
    return b.toString();
  }

  /**
   * True when this class (or its outer classes and supertypes) sets a current limit, or uses a
   * constants or config class that does: for Configs.Shooter.CONFIG that is the Configs.Shooter class.
   */
  boolean setsCurrentLimit(TypeInfo t) {
    List<TypeInfo> look = new ArrayList<>();
    look.add(t);
    for (TypeInfo o = t.outer; o != null; o = o.outer) look.add(o);
    look.addAll(parsedSupertypes(t, new HashSet<>()));
    Set<TypeInfo> used = new LinkedHashSet<>();
    for (Tree member : t.tree.getMembers()) {
      if (member instanceof ClassTree) continue;
      member.accept(new TreeScanner<Void, Void>() {
        @Override public Void visitMemberSelect(MemberSelectTree ms, Void v) {
          List<String> parts = new ArrayList<>(List.of(ms.toString().split("\\.")));
          if (!parts.isEmpty() && parts.get(0).matches("[A-Z]\\w*")) {
            TypeInfo x = resolve(parts.get(0), t);
            int i = 1;
            for (; x != null && i < parts.size(); i++) {
              TypeInfo nested = types.get(x.fqn + "." + parts.get(i));
              if (nested == null) break;
              x = nested;
            }
            // Count a constants class only through a configuration object or method it provides,
            // not because the same class sets a limit for some other motor.
            if (x != null && x.project && i < parts.size()) {
              String member = parts.get(i);
              FieldInfo fi = x.fields.get(member);
              if (fi != null && fi.typeText != null && fi.typeText.matches("(?s).*Config.*")) used.add(x);
              else if (fi == null && !methodsNamed(x, member).isEmpty()) used.add(x);
            }
          }
          return null; // the whole chain was handled here
        }
      }, null);
    }
    look.addAll(used);
    for (TypeInfo x : look)
      if (CURRENT_LIMIT.matcher(ownText(x)).find()) return true;
    return false;
  }

  void checkCurrentLimits() {
    for (TypeInfo t : types.values().stream().filter(x -> x.project)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      if (t.simple.equals("TunerConstants") || t.simple.matches(".*Sim(ulation|ulated)?(IO)?")
          || allSupertypes(t).stream().anyMatch(s -> s.contains("SwerveDrivetrain") || s.contains("SwerveModule")))
        continue; // generated swerve code configures its own limits; simulation needs none
      List<Tree> motors = new ArrayList<>();
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        member.accept(new TreeScanner<Void, Void>() {
          @Override public Void visitNewClass(NewClassTree nc, Void v) {
            String type = simpleOf(nc.getIdentifier().toString().replaceAll("<.*>", ""));
            if (LIMITABLE_MOTORS.contains(type)) motors.add(nc);
            return super.visitNewClass(nc, v);
          }
        }, null);
      }
      if (motors.isEmpty() || setsCurrentLimit(t)) continue;
      int line = line(t.cu, motors.get(0));
      String count = motors.size() == 1 ? "The motor controller" : "None of the " + motors.size() + " motor controllers";
      Finding f = add("MOTOR-NO-CURRENT-LIMIT", "medium", t.file, line, enclosing(t, motors.get(0)),
          count + " in " + t.simple + (motors.size() == 1 ? " has no" : " has a")
              + " current limit set here or in the constants and config classes it uses, so it runs"
              + " on the controller's factory default, which is not chosen for this mechanism. A"
              + " stalled or jammed mechanism then draws far more current than it needs: it can"
              + " brown out the robot, trip a breaker, or overheat the motor. Set a supply limit (and"
              + " a stator limit on Talon FX) in the motor's configuration. If the limit is set"
              + " somewhere the scan cannot see, ignore this.",
          lineText(t.cu, line));
      if (f != null)
        for (Tree m : motors.subList(1, motors.size()))
          f.related.add(related(t.file, line(t.cu, m), "another motor controller without a limit"));
    }
  }

  // ---------------------------------------------------------------------------------------------
  // LOOP-ALLOC (called from scanBody for code that runs every loop)
  // ---------------------------------------------------------------------------------------------

  /** Hardware objects: creating one again every loop re-opens the device or port. */
  static final Set<String> HARDWARE = new HashSet<>(List.of("DigitalInput", "DigitalOutput",
      "AnalogInput", "AnalogOutput", "AnalogPotentiometer", "Encoder", "DutyCycleEncoder",
      "AnalogEncoder", "DutyCycle", "Counter", "Ultrasonic", "Servo", "Solenoid", "DoubleSolenoid",
      "Compressor", "PneumaticHub", "PneumaticsControlModule", "PowerDistribution", "Relay",
      "PWMSparkMax", "PWMSparkFlex", "PWMTalonFX", "PWMTalonSRX", "PWMVictorSPX", "Spark", "Talon",
      "VictorSP", "Jaguar", "AddressableLED", "XboxController", "CommandXboxController", "Joystick",
      "CommandJoystick", "PS4Controller", "CommandPS4Controller", "PS5Controller",
      "CommandPS5Controller", "GenericHID", "CommandGenericHID", "ADXRS450_Gyro", "AHRS",
      "ColorSensorV3", "Rev2mDistanceSensor",
      // 2027 names
      "QuadratureEncoder", "EdgeCounter", "OnboardIMU", "Gamepad", "CommandGamepad",
      "DualShock4Controller", "CommandDualShock4Controller", "DualSenseController",
      "CommandDualSenseController"));
  /** Objects that keep state between loops: a new one each loop starts from zero every time. */
  static final Set<String> STATEFUL = Set.of("PIDController", "ProfiledPIDController",
      "SimpleMotorFeedforward", "ArmFeedforward", "ElevatorFeedforward", "TrapezoidProfile",
      "ExponentialProfile", "SlewRateLimiter", "LinearFilter", "MedianFilter", "Debouncer", "Timer",
      "BangBangController", "HolonomicDriveController", "LTVUnicycleController",
      "RamseteController", "PPHolonomicDriveController", "SparkClosedLoopController");
  /** Phoenix 6 control requests: meant to be created once and updated with withX(...). */
  static final Pattern CONTROL_REQUEST = Pattern.compile("DutyCycleOut|VoltageOut|TorqueCurrentFOC"
      + "|(Position|Velocity|MotionMagic\\w*|DynamicMotionMagic\\w*)(Voltage|DutyCycle|TorqueCurrentFOC)"
      + "|Follower|StaticBrake|NeutralOut|CoastOut|MusicTone|DifferentialDutyCycle|DifferentialVoltage");
  static final Set<String> COLLECTIONS = Set.of("ArrayList", "LinkedList", "HashMap", "TreeMap",
      "LinkedHashMap", "HashSet", "TreeSet", "LinkedHashSet", "ArrayDeque");

  void inspectNew(TypeInfo t, NewClassTree nc, Context ctx, String path) {
    if (!ctx.everyLoop() || nc.getClassBody() != null) return;
    String type = simpleOf(nc.getIdentifier().toString().replaceAll("<.*>", ""));
    int line = line(t.cu, nc);
    String symbol = enclosing(t, nc);
    String why;
    String confidence = loopConfidence();
    boolean small = false;
    if (HARDWARE.contains(type) || CAN_KIND.containsKey(type)) {
      why = "creates a new " + type + " every loop. Each one opens the device or port again: WPILib"
          + " stops the program with an \"already allocated\" error, or the robot floods the CAN bus."
          + " Create it once, as a field, and use that field here.";
    } else if (STATEFUL.contains(type)) {
      why = "creates a new " + type + " every loop, so it forgets everything between loops (the"
          + " integral and the last error, the profile's progress, the filter's history, the time"
          + " already counted) and does not do its job. Create it once, as a field.";
    } else if (CONTROL_REQUEST.matcher(type).matches()) {
      why = "creates a new " + type + " control request every loop. Phoenix 6 requests are meant to be"
          + " created once, as a field, and updated with withX(...): this makes garbage 50 times a"
          + " second, which can cause loop overruns.";
      small = true;
    } else if (COLLECTIONS.contains(type)) {
      why = "creates a new " + type + " every loop, which makes garbage 50 times a second and can cause"
          + " loop overruns. Create it once and clear() it, if it is needed every loop.";
      small = true;
    } else {
      return;
    }
    if (small) {
      // Garbage is one problem per method: report the first and list the rest.
      Finding first = allocGroups.get(t.file + "|" + symbol);
      if (first != null) {
        if (first.related.stream().noneMatch(r -> Integer.valueOf(line).equals(r.get("line"))))
          first.related.add(related(t.file, line, "also creates a new " + type + " every loop"));
        return;
      }
      confidence = "medium";
    }
    Finding f = add("LOOP-ALLOC", confidence, t.file, line, symbol,
        "This " + why + " " + where(ctx, path) + guardNote(), lineText(t.cu, line));
    if (f != null) {
      if (small) {
        f.severity = "small-thing";
        allocGroups.put(t.file + "|" + symbol, f);
      }
      f.related.add(related(ctx.entryFile(), ctx.entryLine(), "called from " + ctx.entry()));
    }
  }

  final Map<String, Finding> allocGroups = new HashMap<>();

  // ---------------------------------------------------------------------------------------------
  // MOTOR-SET-IN-PERIODIC
  // ---------------------------------------------------------------------------------------------

  static final Set<String> MOTOR_TYPES = new HashSet<>(List.of("TalonFX", "TalonFXS", "TalonSRX",
      "WPI_TalonFX", "WPI_TalonSRX", "VictorSPX", "WPI_VictorSPX", "SparkMax", "SparkFlex",
      "CANSparkMax", "CANSparkFlex", "PWMSparkMax", "PWMSparkFlex", "PWMTalonFX", "PWMTalonSRX",
      "PWMVictorSPX", "Spark", "Talon", "VictorSP", "MotorController", "MotorControllerGroup",
      "PWMMotorController"));
  static final Set<String> MOTOR_OUTPUT_CALLS = Set.of("set", "setVoltage", "setControl", "stopMotor",
      "setReference", "setSpeed", "setThrottle");

  /** The library type name of a field or local such as `motor`, or null. */
  String declaredTypeName(TypeInfo t, Tree scope, ExpressionTree e) {
    String name = null;
    if (e instanceof IdentifierTree id) name = id.getName().toString();
    else if (e instanceof MemberSelectTree ms && ms.getExpression() instanceof IdentifierTree id
        && id.getName().contentEquals("this")) name = ms.getIdentifier().toString();
    if (name == null) return null;
    String n = name;
    if (scope != null && !(e instanceof MemberSelectTree)) {
      String[] found = {null};
      scope.accept(new TreeScanner<Void, Void>() {
        @Override public Void visitVariable(VariableTree vt, Void v) {
          if (found[0] == null && vt.getName().contentEquals(n) && vt.getType() != null)
            found[0] = vt.getType().toString();
          return super.visitVariable(vt, v);
        }
        @Override public Void visitClass(ClassTree node, Void v) { return null; }
      }, null);
      if (found[0] != null) return simpleOf(found[0].replaceAll("<.*>", ""));
    }
    FieldInfo f = findField(t, name);
    return f == null || f.typeText == null ? null : simpleOf(f.typeText.replaceAll("<.*>", ""));
  }

  record MotorCall(TypeInfo type, MethodInvocationTree call, String path, MethodInvocationTree top) {}

  /** The first motor-output call reached from body, following calls into project code. */
  MotorCall findMotorOutput(TypeInfo t, MethodTree scope, Tree body, int depth, Set<String> visited,
      String path) {
    if (body == null || depth > MAX_DEPTH) return null;
    MotorCall[] found = {null};
    body.accept(new TreeScanner<Void, Void>() {
      @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
        if (found[0] != null) return null;
        String name = methodName(mi);
        ExpressionTree sel = mi.getMethodSelect();
        if (MOTOR_OUTPUT_CALLS.contains(name) && sel instanceof MemberSelectTree ms
            && MOTOR_TYPES.contains(String.valueOf(declaredTypeName(t, scope, ms.getExpression())))) {
          found[0] = new MotorCall(t, mi, path, mi);
          return null;
        }
        TypeInfo target = null;
        if (sel instanceof IdentifierTree) target = t;
        else if (sel instanceof MemberSelectTree ms) target = receiverType(t, ms.getExpression());
        if (target != null && !isCommandFactoryCall(name)) {
          for (Map.Entry<TypeInfo, MethodInfo> e : implementations(target, name)) {
            String key = e.getKey().fqn + "#" + name + "#" + e.getValue().line;
            if (!visited.add(key)) continue;
            MotorCall r = findMotorOutput(e.getKey(), e.getValue().tree, e.getValue().tree.getBody(),
                depth + 1, visited, path + " \u2192 " + e.getKey().simple + "." + name);
            if (r != null) {
              found[0] = depth == 0 ? new MotorCall(r.type(), r.call(), r.path(), mi) : r;
              return null;
            }
          }
        }
        return super.visitMethodInvocation(mi, v);
      }
      @Override public Void visitLambdaExpression(LambdaExpressionTree node, Void v) { return null; }
      @Override public Void visitClass(ClassTree node, Void v) { return null; }
    }, null);
    return found[0];
  }

  void checkMotorSetInPeriodic() {
    for (TypeInfo t : types.values().stream().filter(x -> x.project && isSubsystem(x))
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      if (isMechanismV3(t)) continue; // the Commands v3 scheduler does not call periodic()
      for (MethodInfo m : methodsNamed(t, "periodic")) {
        if (!m.paramTypeNames.isEmpty() || m.tree.getBody() == null) continue;
        MotorCall mc = findMotorOutput(t, m.tree, m.tree.getBody(), 0, new HashSet<>(),
            t.simple + ".periodic");
        if (mc == null) continue;
        int line = line(t.cu, mc.top());
        String call = mc.call().getMethodSelect() + "(...)";
        boolean direct = mc.type() == t && mc.top() == mc.call();
        Finding f = add("MOTOR-SET-IN-PERIODIC", "medium", t.file, line, t.simple + ".periodic",
            t.simple + ".periodic() sets a motor output (" + call
                + (direct ? "" : ", reached through " + mc.path()) + "), and periodic() runs every"
                + " loop whatever command is running. Commands for " + t.simple + " then fight it:"
                + " one sets the motor, periodic() sets it back. Drive the motor from commands"
                + " (run(...), runEnd(...)) and the default command instead. If " + t.simple + " is a"
                + " state machine on purpose (commands set a wanted state and periodic() applies it),"
                + " that is a valid design: add MOTOR-SET-IN-PERIODIC to ignore in the team's code"
                + " review rules.",
            lineText(t.cu, line));
        if (f != null && !direct)
          f.related.add(related(mc.type().file, line(mc.type().cu, mc.call()), "sets the motor: " + call));
      }
    }
  }

  // ---------------------------------------------------------------------------------------------
  // FLOAT-EQ
  // ---------------------------------------------------------------------------------------------

  /** Library methods that return a double (or float). `get` is left out: DigitalInput.get() is boolean. */
  static final Set<String> DOUBLE_GETTERS = Set.of("getValueAsDouble", "getAsDouble", "getDistance",
      "getRate", "getDegrees", "getRadians", "getRotations", "getFPGATimestamp", "getMatchTime",
      "getVoltage", "getBusVoltage", "getOutputCurrent", "getAppliedOutput", "getPosition",
      "getVelocity", "getX", "getY", "getZ", "getNorm", "getAngle", "getYaw", "getPitch", "getRoll",
      "getLeftX", "getLeftY", "getRightX", "getRightY", "getLeftTriggerAxis", "getRightTriggerAxis",
      "getRawAxis", "getAbsolutePosition", "getSetpoint", "getPositionError", "getVelocityError",
      "getTimestamp", "getSeconds", "getAverageVoltage", "getTemperature", "getMotorTemperature");
  static final Set<String> MATH_DOUBLE = Set.of("sqrt", "sin", "cos", "tan", "asin", "acos", "atan",
      "atan2", "pow", "hypot", "toRadians", "toDegrees", "exp", "log", "log10", "cbrt", "signum",
      "copySign", "floor", "ceil", "rint", "random", "IEEEremainder", "clamp", "applyDeadband",
      "inputModulus", "angleModulus", "interpolate");
  static final Set<String> FLOATING = Set.of("double", "float", "Double", "Float");

  /** True when the expression is known to be a double or float. */
  boolean floating(TypeInfo t, Tree scope, ExpressionTree e) {
    if (e instanceof ParenthesizedTree p) return floating(t, scope, p.getExpression());
    if (e instanceof LiteralTree lt)
      return lt.getKind() == Tree.Kind.DOUBLE_LITERAL || lt.getKind() == Tree.Kind.FLOAT_LITERAL;
    if (e instanceof TypeCastTree c) return FLOATING.contains(c.getType().toString());
    if (e instanceof UnaryTree u) return floating(t, scope, u.getExpression());
    if (e instanceof BinaryTree b) {
      switch (b.getKind()) {
        case PLUS, MINUS, MULTIPLY, DIVIDE, REMAINDER:
          return floating(t, scope, b.getLeftOperand()) || floating(t, scope, b.getRightOperand());
        default:
          return false;
      }
    }
    if (e instanceof ConditionalExpressionTree c)
      return floating(t, scope, c.getTrueExpression()) || floating(t, scope, c.getFalseExpression());
    if (e instanceof IdentifierTree || e instanceof MemberSelectTree) {
      String type = declaredTypeName(t, scope, e);
      if (type == null && e instanceof MemberSelectTree ms && ms.getExpression() instanceof IdentifierTree q) {
        // A constant such as Constants.kMaxSpeed or MathUtil-free static field.
        TypeInfo owner = resolve(q.getName().toString(), t);
        FieldInfo f = owner == null ? null : owner.fields.get(ms.getIdentifier().toString());
        if (f != null) type = f.typeText;
      }
      return type != null && FLOATING.contains(type);
    }
    if (e instanceof MethodInvocationTree mi) {
      String name = methodName(mi);
      ExpressionTree sel = mi.getMethodSelect();
      if (sel instanceof MemberSelectTree ms && (ms.getExpression().toString().equals("Math")
          || ms.getExpression().toString().equals("MathUtil"))) {
        if (MATH_DOUBLE.contains(name)) return true;
        if (Set.of("abs", "min", "max").contains(name))
          return mi.getArguments().stream().anyMatch(a -> floating(t, scope, a));
        return false;
      }
      TypeInfo owner = sel instanceof IdentifierTree ? t
          : sel instanceof MemberSelectTree ms ? receiverType(t, ms.getExpression()) : null;
      if (owner != null) {
        List<MethodInfo> ms = new ArrayList<>(methodsNamed(owner, name));
        for (TypeInfo s : parsedSupertypes(owner, new HashSet<>())) ms.addAll(methodsNamed(s, name));
        for (MethodInfo m : ms)
          if (m.tree.getParameters().size() == mi.getArguments().size())
            return FLOATING.contains(String.valueOf(m.returnType));
        return false;
      }
      return DOUBLE_GETTERS.contains(name) && mi.getArguments().size() <= 1;
    }
    return false;
  }

  void checkFloatEquality() {
    for (TypeInfo t : types.values().stream().filter(x -> x.project)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        if (member instanceof MethodTree mt && (mt.getName().contentEquals("equals")
            || mt.getName().contentEquals("hashCode") || mt.getName().contentEquals("compareTo")))
          continue;
        member.accept(new TreeScanner<Void, Void>() {
          // Several comparisons in one statement (a == 0.0 && b == 0.0) are one finding.
          Tree statement;
          Finding inStatement;
          @Override public Void scan(Tree tree, Void v) {
            if (!(tree instanceof StatementTree) || tree instanceof BlockTree) return super.scan(tree, v);
            Tree outerStatement = statement;
            Finding outerFinding = inStatement;
            statement = tree;
            inStatement = null;
            try { return super.scan(tree, v); }
            finally { statement = outerStatement; inStatement = outerFinding; }
          }
          @Override public Void visitBinary(BinaryTree b, Void v) {
            if ((b.getKind() == Tree.Kind.EQUAL_TO || b.getKind() == Tree.Kind.NOT_EQUAL_TO)
                && !b.getLeftOperand().toString().equals(b.getRightOperand().toString())
                && !isNull(b.getLeftOperand()) && !isNull(b.getRightOperand())
                && (floating(t, member, b.getLeftOperand()) || floating(t, member, b.getRightOperand()))
                && (measured(b.getLeftOperand()) || measured(b.getRightOperand()))) {
              int line = line(t.cu, b);
              String op = b.getKind() == Tree.Kind.EQUAL_TO ? "==" : "!=";
              // A reading compared with exactly zero is often a deliberate "stopped" or "no data"
              // check: a lead to confirm. A reading compared with a target is the classic bug.
              boolean zero = isZero(b.getLeftOperand()) || isZero(b.getRightOperand());
              if (inStatement != null) {
                inStatement.related.add(related(t.file, line, "also compares exactly: " + squash(b.toString())));
                if (!zero) inStatement.confidence = "medium";
                return super.visitBinary(b, v);
              }
              inStatement = add("FLOAT-EQ", zero ? "low" : "medium", t.file, line, enclosing(t, b),
                  "\"" + squash(b.toString()) + "\" compares decimal numbers exactly. After any"
                      + " calculation or sensor reading, two values that should match differ in the"
                      + " last digits, so " + op + " is " + (op.equals("==") ? "almost never true"
                      : "almost always true") + ". Compare with a tolerance instead: "
                      + "MathUtil.isNear(expected, actual, tolerance) or Math.abs(a - b) < tolerance.",
                  lineText(t.cu, line));
            }
            return super.visitBinary(b, v);
          }
          @Override public Void visitClass(ClassTree node, Void v) { return null; }
        }, null);
      }
    }
  }

  /** Names of values that come from a sensor or a calculation, not a flag or a config value. */
  static final Pattern MEASURED_NAME = Pattern.compile("(?i).*(velocity|speed|position|angle|rpm|rps"
      + "|distance|height|current|voltage|error|setpoint|rotations|degrees|radians|meters|persecond"
      + "|heading|output|power|effort).*");
  static final Set<String> MEASURED_GETTERS = Set.of("getValueAsDouble", "getDistance", "getRate",
      "getDegrees", "getRadians", "getRotations", "getVoltage", "getBusVoltage", "getOutputCurrent",
      "getAppliedOutput", "getPosition", "getVelocity", "getAngle", "getYaw", "getPitch", "getRoll",
      "getAbsolutePosition", "getPositionError", "getVelocityError", "getX", "getY", "getNorm");

  /** True for a sensor reading, a calculation, or a variable named like one. */
  boolean measured(ExpressionTree e) {
    if (e instanceof ParenthesizedTree p) return measured(p.getExpression());
    if (e instanceof UnaryTree u) return measured(u.getExpression());
    if (e instanceof BinaryTree b)
      return Set.of(Tree.Kind.PLUS, Tree.Kind.MINUS, Tree.Kind.MULTIPLY, Tree.Kind.DIVIDE).contains(b.getKind());
    if (e instanceof MethodInvocationTree mi) {
      String n = methodName(mi);
      if (MEASURED_GETTERS.contains(n)) return true;
      ExpressionTree sel = mi.getMethodSelect();
      if (sel instanceof MemberSelectTree ms && ms.getExpression().toString().equals("Math")) return true;
      return n.startsWith("get") && MEASURED_NAME.matcher(n).matches();
    }
    String name = e instanceof IdentifierTree id ? id.getName().toString()
        : e instanceof MemberSelectTree ms ? ms.getIdentifier().toString() : null;
    return name != null && !name.equals(name.toUpperCase(Locale.ROOT)) && MEASURED_NAME.matcher(name).matches();
  }

  static boolean isZero(ExpressionTree e) {
    if (e instanceof ParenthesizedTree p) return isZero(p.getExpression());
    return e instanceof LiteralTree lt && lt.getValue() instanceof Number n && n.doubleValue() == 0;
  }

  static boolean isNull(ExpressionTree e) {
    return e instanceof LiteralTree lt && lt.getKind() == Tree.Kind.NULL_LITERAL;
  }

  // ---------------------------------------------------------------------------------------------
  // MECH-UNUSED
  // ---------------------------------------------------------------------------------------------

  /** True when the method has statements (not just a comment or an empty body). */
  static boolean hasCode(MethodInfo m) {
    return m.tree.getBody() != null && !m.tree.getBody().getStatements().isEmpty();
  }

  /** How often `name` is read (not just assigned) inside `scope`. */
  static int reads(Tree scope, String name) {
    int[] n = {0};
    scope.accept(new TreeScanner<Void, Void>() {
      @Override public Void visitAssignment(AssignmentTree a, Void v) {
        ExpressionTree lhs = a.getVariable();
        boolean target = (lhs instanceof IdentifierTree id && id.getName().contentEquals(name))
            || (lhs instanceof MemberSelectTree ms && ms.getIdentifier().contentEquals(name)
                && ms.getExpression().toString().equals("this"));
        if (!target) scan(lhs, v);
        return scan(a.getExpression(), v);
      }
      @Override public Void visitIdentifier(IdentifierTree id, Void v) {
        if (id.getName().contentEquals(name)) n[0]++;
        return null;
      }
      @Override public Void visitMemberSelect(MemberSelectTree ms, Void v) {
        if (ms.getIdentifier().contentEquals(name) && ms.getExpression().toString().equals("this")) n[0]++;
        return super.visitMemberSelect(ms, v);
      }
    }, null);
    return n[0];
  }

  /** Generated code (Tuner X swerve, frc.robot.generated) or a simulation-only class. */
  boolean generatedOrSim(TypeInfo t) {
    if (t.pkg.endsWith(".generated") || t.pkg.contains(".generated.")) return true;
    String src = sources.get(t.cu);
    if (src != null && src.substring(0, Math.min(src.length(), 600)).contains("Generated by")) return true;
    for (TypeInfo o = t; o != null; o = o.outer)
      if (o.simple.matches(".*Sim(ulation|ulated)?(IO)?|Sim[A-Z].*|.*Sim[A-Z]\\w*")) return true;
    return false;
  }

  /** Reads of a field `name` from other classes, such as subsystems.arm or container.getArm(). */
  int readsElsewhere(TypeInfo owner, String name) {
    int n = 0;
    for (TypeInfo x : types.values()) {
      if (!x.project || x == owner || x.outer != null) continue;
      int[] c = {0};
      x.tree.accept(new TreeScanner<Void, Void>() {
        @Override public Void visitMemberSelect(MemberSelectTree ms, Void v) {
          if (ms.getIdentifier().contentEquals(name) && !ms.getExpression().toString().equals("this")) c[0]++;
          return super.visitMemberSelect(ms, v);
        }
      }, null);
      n += c[0];
    }
    return n;
  }

  void checkUnusedSubsystems() {
    // Where each project subsystem is created, and whether the created object is ever used.
    Map<TypeInfo, List<Object[]>> created = new LinkedHashMap<>(); // {TypeInfo where, line, used}
    for (TypeInfo t : types.values().stream().filter(x -> x.project)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        member.accept(new TreeScanner<Void, Void>() {
          Tree holder; // the variable or assignment the new object goes into
          String holderName;
          @Override public Void visitVariable(VariableTree vt, Void v) {
            Tree oh = holder; String on = holderName;
            holder = vt; holderName = vt.getName().toString();
            try { return super.visitVariable(vt, v); } finally { holder = oh; holderName = on; }
          }
          @Override public Void visitAssignment(AssignmentTree a, Void v) {
            Tree oh = holder; String on = holderName;
            ExpressionTree lhs = a.getVariable();
            holder = a;
            holderName = lhs instanceof IdentifierTree id ? id.getName().toString()
                : lhs instanceof MemberSelectTree ms ? ms.getIdentifier().toString() : null;
            try { return super.visitAssignment(a, v); } finally { holder = oh; holderName = on; }
          }
          @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
            Tree oh = holder; String on = holderName;
            holder = null; holderName = null; // an argument: the object is passed on, so used
            try { return super.visitMethodInvocation(mi, v); } finally { holder = oh; holderName = on; }
          }
          @Override public Void visitNewClass(NewClassTree nc, Void v) {
            TypeInfo s = resolve(nc.getIdentifier().toString().replaceAll("<.*>", ""), t);
            if (s != null && s.project && isSubsystem(s) && nc.getClassBody() == null) {
              boolean used;
              if (holderName == null) used = holder == null; // passed straight to a call or constructor
              else {
                boolean isField = holder instanceof VariableTree && member == holder;
                boolean fieldTarget = isField || findField(t, holderName) != null && !(holder instanceof VariableTree);
                Tree scope = fieldTarget ? t.tree : member;
                used = reads(scope, holderName) > 0 || (fieldTarget && readsElsewhere(t, holderName) > 0);
              }
              created.computeIfAbsent(s, k -> new ArrayList<>()).add(new Object[] {t, line(t.cu, nc), used});
            }
            Tree oh = holder; String on = holderName;
            holder = null; holderName = null; // constructor arguments are passed on
            try { return super.visitNewClass(nc, v); } finally { holder = oh; holderName = on; }
          }
        }, null);
      }
    }
    for (TypeInfo s : types.values().stream().filter(x -> x.project && isSubsystem(x))
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      if (isAbstract(s) || !s.kind.equals("class") || usesCommandsV3(s) || generatedOrSim(s)) continue;
      // A subsystem whose periodic() does work is busy even if no command uses it (vision, LEDs).
      boolean busy = methodsNamed(s, "periodic").stream().anyMatch(FrcReview::hasCode);
      List<Object[]> sites = created.get(s);
      if (sites == null) {
        boolean subclassed = types.values().stream().anyMatch(x -> x != s && x.project
            && parsedSupertypes(x, new HashSet<>()).contains(s));
        if (subclassed) continue;
        add("MECH-UNUSED", "medium", s.file, s.line, s.simple,
            s.simple + " is a subsystem, but the code never creates it, so it does nothing on the"
                + " robot. Create it in RobotContainer and give it commands, or delete it.",
            lineText(s.cu, s.line));
      } else if (!busy && sites.stream().noneMatch(o -> (Boolean) o[2])) {
        TypeInfo where = (TypeInfo) sites.get(0)[0];
        int line = (Integer) sites.get(0)[1];
        add("MECH-UNUSED", "medium", where.file, line, s.simple,
            s.simple + " is created here but nothing uses it: no button, default command or auto"
                + " runs one of its commands, and its periodic() does nothing. Bind its commands, or"
                + " remove it until it is needed.",
            lineText(where.cu, line));
      }
    }
  }

  // ---------------------------------------------------------------------------------------------
  // CONST-MAGIC
  // ---------------------------------------------------------------------------------------------

  /** Constructors whose number arguments are IDs, ports or gains. */
  static final Set<String> MAGIC_CONSTRUCTORS = new HashSet<>();
  static {
    MAGIC_CONSTRUCTORS.addAll(HARDWARE);
    MAGIC_CONSTRUCTORS.addAll(CAN_KIND.keySet());
    MAGIC_CONSTRUCTORS.addAll(List.of("PIDController", "ProfiledPIDController", "SimpleMotorFeedforward",
        "ArmFeedforward", "ElevatorFeedforward", "Slot0Configs", "Slot1Configs", "Slot2Configs"));
  }
  /** Calls whose number arguments are setpoints or gains. */
  static final Set<String> MAGIC_CALLS = Set.of("set", "setThrottle", "setVoltage", "setReference", "setSetpoint",
      "setGoal", "withPosition", "withVelocity", "withOutput", "withKP", "withKI", "withKD", "withKS",
      "withKV", "withKA", "withKG", "setP", "setI", "setD", "setFF", "pid", "pidf", "velocityFF",
      "setTolerance", "setTargetPosition", "setTargetVelocity", "setPosition", "setAngle",
      "setHeight", "setSpeed", "smartCurrentLimit", "withStatorCurrentLimit",
      "withSupplyCurrentLimit");
  static final Pattern GAIN_FIELD = Pattern.compile("k[PIDFSVAG]|kFF|[PIDF]");

  static boolean isConstantsClass(TypeInfo t) {
    for (TypeInfo o = t; o != null; o = o.outer)
      if (o.simple.matches("(?i).*(constants|config|configs|settings|tunerconstants|ports|ids)")) return true;
    return false;
  }

  /** A number literal other than 0, 1 and -1 (as a whole value), or null. */
  static LiteralTree magic(ExpressionTree e) {
    if (e instanceof ParenthesizedTree p) return magic(p.getExpression());
    if (e instanceof UnaryTree u && u.getKind() == Tree.Kind.UNARY_MINUS) return magic(u.getExpression());
    if (e instanceof LiteralTree lt && lt.getValue() instanceof Number n) {
      double d = Math.abs(n.doubleValue());
      return d == 0 || d == 1 ? null : lt;
    }
    return null;
  }

  void checkMagicNumbers() {
    for (TypeInfo t : types.values().stream().filter(x -> x.project && x.outer == null)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      if (isConstantsClass(t) || generatedOrSim(t)) continue;
      List<Object[]> hits = new ArrayList<>(); // {line, what}
      t.tree.accept(new TreeScanner<Void, Void>() {
        @Override public Void visitClass(ClassTree c, Void v) {
          TypeInfo nested = types.values().stream().filter(x -> x.tree == c).findFirst().orElse(null);
          if (nested != null && nested != t && isConstantsClass(nested)) return null;
          return super.visitClass(c, v);
        }
        @Override public Void visitVariable(VariableTree vt, Void v) {
          // A named constant (static final, or any final field) is the fix, not the problem.
          Set<Modifier> flags = vt.getModifiers().getFlags();
          if (flags.contains(Modifier.FINAL) && vt.getInitializer() != null
              && magic(vt.getInitializer()) != null) return null;
          return super.visitVariable(vt, v);
        }
        @Override public Void visitNewClass(NewClassTree nc, Void v) {
          String type = simpleOf(nc.getIdentifier().toString().replaceAll("<.*>", ""));
          if (MAGIC_CONSTRUCTORS.contains(type))
            for (ExpressionTree a : nc.getArguments())
              if (magic(a) != null) hits.add(new Object[] {line(t.cu, a), "new " + type + "(" + a + ")"});
          return super.visitNewClass(nc, v);
        }
        @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
          String name = methodName(mi);
          if (MAGIC_CALLS.contains(name) && mi.getMethodSelect() instanceof MemberSelectTree)
            for (ExpressionTree a : mi.getArguments())
              if (magic(a) != null) hits.add(new Object[] {line(t.cu, a), name + "(" + a + ")"});
          return super.visitMethodInvocation(mi, v);
        }
        @Override public Void visitAssignment(AssignmentTree a, Void v) {
          ExpressionTree lhs = a.getVariable();
          String field = lhs instanceof MemberSelectTree ms ? ms.getIdentifier().toString()
              : lhs instanceof IdentifierTree id ? id.getName().toString() : "";
          if (GAIN_FIELD.matcher(field).matches() && magic(a.getExpression()) != null)
            hits.add(new Object[] {line(t.cu, a), squash(a.toString())});
          return super.visitAssignment(a, v);
        }
      }, null);
      if (hits.isEmpty()) continue;
      hits.sort(Comparator.comparingInt(o -> (Integer) o[0]));
      int line = (Integer) hits.get(0)[0];
      String examples = hits.stream().limit(3).map(o -> String.valueOf(o[1])).collect(Collectors.joining(", "));
      Finding f = add("CONST-MAGIC", "medium", t.file, line, t.simple,
          (hits.size() == 1 ? "A bare number is used" : hits.size() + " bare numbers are used")
              + " as an ID, port, gain or setpoint in " + t.simple + " (" + examples
              + (hits.size() > 3 ? ", ..." : "") + "). Give each a name in the constants class"
              + " (for example SHOOTER_LEADER_ID or kP), so it is changed in one place and the code"
              + " says what it means.",
          lineText(t.cu, line));
      if (f != null)
        for (Object[] h : hits.subList(1, Math.min(hits.size(), 10)))
          f.related.add(related(t.file, (Integer) h[0], String.valueOf(h[1])));
    }
  }

  // ---------------------------------------------------------------------------------------------
  // CMD-NO-STOP
  // ---------------------------------------------------------------------------------------------

  /** Calls that hold a position or a state: leaving them set when the command ends is fine. */
  static final Pattern HOLDS = Pattern.compile("(?i).*(position|angle|height|goal|setpoint|goto|moveto"
      + "|pose|state|target|stop|brake|neutral|idle|zero|reset|extend|retract|deploy|stow|open|close"
      + "|solenoid|led|color|light|mode).*");

  /** The first call in body that runs a motor open-loop (speed, voltage or duty cycle), or null. */
  String openLoopCall(TypeInfo t, Tree scope, Tree body) {
    String[] found = {null};
    body.accept(new TreeScanner<Void, Void>() {
      @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
        if (found[0] != null) return null;
        String name = methodName(mi);
        ExpressionTree sel = mi.getMethodSelect();
        ExpressionTree recv = sel instanceof MemberSelectTree ms ? ms.getExpression() : null;
        boolean stopsIt = mi.getArguments().size() == 1 && magicOrZero(mi.getArguments().get(0));
        if (recv != null && MOTOR_OUTPUT_CALLS.contains(name) && !name.equals("stopMotor")
            && MOTOR_TYPES.contains(String.valueOf(declaredTypeName(t, scope, recv)))) {
          String args = mi.getArguments().toString();
          if (!stopsIt && !HOLDS.matcher(args).matches()) found[0] = recv + "." + name + "(...)";
        } else {
          TypeInfo sub = recv == null ? t : exprType(t, scope, recv);
          if (projectSubsystem(sub) && actuates(sub, name) && !HOLDS.matcher(name).matches() && !stopsIt)
            found[0] = (recv == null ? "" : recv + ".") + name + "(...)";
        }
        return super.visitMethodInvocation(mi, v);
      }
      @Override public Void visitClass(ClassTree c, Void v) { return null; }
    }, null);
    return found[0];
  }

  /** True for a literal 0 (stopping the motor). */
  static boolean magicOrZero(ExpressionTree e) {
    return isZero(e);
  }

  /** Subsystems given a default command anywhere: it takes over when a command ends. */
  Set<TypeInfo> withDefaultCommand() {
    Set<TypeInfo> out = new HashSet<>();
    for (TypeInfo t : types.values()) {
      if (!t.project) continue;
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        member.accept(new TreeScanner<Void, Void>() {
          @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
            if (methodName(mi).equals("setDefaultCommand")) {
              TypeInfo s = mi.getMethodSelect() instanceof MemberSelectTree ms
                  ? exprType(t, member, ms.getExpression()) : t;
              if (s != null) out.add(s);
            }
            return super.visitMethodInvocation(mi, v);
          }
        }, null);
      }
    }
    return out;
  }

  /** Decorators that run code when the command ends: the motor can be stopped there. */
  static final Set<String> END_HANDLERS = Set.of("finallyDo", "handleInterrupt", "andThen");

  static final String CHECK_COMPOSED_CLEANUP =
      " Check finallyDo or end() on the composed command and verify cleanup on interruption.";

  void checkNoStop() {
    Set<TypeInfo> defaults = withDefaultCommand();
    Map<String, List<Object[]>> groups = new LinkedHashMap<>(); // per class and subsystem
    for (TypeInfo t : types.values().stream().filter(x -> x.project)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      if (usesCommandsV3(t)) continue;
      if (isCommandClass(t) && plainCommand(t) && !isAbstract(t) && t.kind.equals("class"))
        checkCommandClassStops(t, defaults);
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        // Commands that something already stops: the receivers of finallyDo(...) and friends.
        Set<Tree> handled = Collections.newSetFromMap(new IdentityHashMap<>());
        member.accept(new TreeScanner<Void, Void>() {
          void markAll(Tree tree) {
            tree.accept(new TreeScanner<Void, Void>() {
              @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
                handled.add(mi);
                return super.visitMethodInvocation(mi, v);
              }
              @Override public Void visitNewClass(NewClassTree nc, Void v) {
                handled.add(nc);
                return super.visitNewClass(nc, v);
              }
            }, null);
          }
          void steps(List<? extends ExpressionTree> args) {
            // In a sequence, a later step can stop what an earlier one started.
            for (int i = 0; i < args.size() - 1; i++) markAll(args.get(i));
          }
          @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
            String n = methodName(mi);
            if (END_HANDLERS.contains(n) && mi.getMethodSelect() instanceof MemberSelectTree ms)
              markAll(ms.getExpression());
            if (n.equals("sequence")) steps(mi.getArguments());
            return super.visitMethodInvocation(mi, v);
          }
          @Override public Void visitNewClass(NewClassTree nc, Void v) {
            if (simpleOf(nc.getIdentifier().toString()).equals("SequentialCommandGroup"))
              steps(nc.getArguments());
            return super.visitNewClass(nc, v);
          }
        }, null);
        member.accept(new TreeScanner<Void, Void>() {
          void consider(String name, List<? extends ExpressionTree> args, Tree site, TypeInfo sub) {
            if (handled.contains(site) || args.isEmpty()) return;
            // An idle, default or hold command is meant to run until something else takes over.
            if (member instanceof MethodTree mt && mt.getName().toString().matches("(?i).*(idle|default|hold).*")) return;
            ExpressionTree code = args.get(0);
            if (!(code instanceof LambdaExpressionTree lt)) return;
            String call = openLoopCall(t, member, lt.getBody());
            if (call == null) return;
            TypeInfo driven = sub;
            if (driven == null) {
              List<Use> uses = drives(t, member, lt.getBody());
              driven = uses.isEmpty() ? (isSubsystem(t) ? t : null) : uses.get(0).subsystem();
            }
            if (driven != null && defaults.contains(driven)) return;
            String key = t.fqn + "|" + (driven == null ? "" : driven.fqn);
            groups.computeIfAbsent(key, k -> new ArrayList<>())
                .add(new Object[] {t, line(t.cu, site), name, call, driven, enclosing(t, site)});
          }
          @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
            String name = methodName(mi);
            if (name.equals("run")) {
              ExpressionTree sel = mi.getMethodSelect();
              TypeInfo sub = null;
              boolean ok;
              if (sel instanceof IdentifierTree) { ok = isSubsystem(t) || inlineCommandsCall(t, mi); sub = isSubsystem(t) && !inlineCommandsCall(t, mi) ? t : null; }
              else {
                ExpressionTree recv = ((MemberSelectTree) sel).getExpression();
                TypeInfo r = exprType(t, member, recv);
                ok = inlineCommandsCall(t, mi) || projectSubsystem(r) || recv.toString().equals("this");
                sub = projectSubsystem(r) ? r : null;
              }
              if (ok) consider(name, mi.getArguments(), mi, sub);
            }
            return super.visitMethodInvocation(mi, v);
          }
          @Override public Void visitNewClass(NewClassTree nc, Void v) {
            String name = simpleOf(nc.getIdentifier().toString().replaceAll("<.*>", ""));
            if (name.equals("RunCommand") && nc.getClassBody() == null) consider(name, nc.getArguments(), nc, null);
            return super.visitNewClass(nc, v);
          }
        }, null);
      }
    }
    for (List<Object[]> group : groups.values()) {
      TypeInfo t = (TypeInfo) group.get(0)[0];
      int line = (Integer) group.get(0)[1];
      String call = (String) group.get(0)[3];
      TypeInfo driven = (TypeInfo) group.get(0)[4];
      Finding f = add("CMD-NO-STOP", "low", t.file, line, (String) group.get(0)[5],
          (group.size() == 1 ? "This run(...) command" : group.size() + " run(...) commands in " + t.simple)
              + " set" + (group.size() == 1 ? "s" : "") + " a motor speed (" + call + "). The scan"
              + " found no local stop. Without cleanup the motor can keep its last output."
              + CHECK_COMPOSED_CLEANUP,
          lineText(t.cu, line));
      if (f != null)
        for (Object[] g : group.subList(1, group.size()))
          f.related.add(related(t.file, (Integer) g[1], "also check cleanup for: " + g[3]));
    }
  }

  void checkCommandClassStops(TypeInfo t, Set<TypeInfo> defaults) {
    String call = null;
    for (MethodInfo m : t.methods)
      if ((m.name.equals("execute") || m.name.equals("initialize")) && m.tree.getBody() != null) {
        call = openLoopCall(t, m.tree, m.tree.getBody());
        if (call != null) break;
      }
    if (call == null) return;
    List<TypeInfo> chain = new ArrayList<>();
    chain.add(t);
    for (TypeInfo s : parsedSupertypes(t, new HashSet<>())) if (s.project) chain.add(s);
    for (TypeInfo c : chain)
      for (MethodInfo m : c.methods)
        if (m.name.equals("end") && hasCode(m)) return; // it does something when it ends
    for (MethodInfo m : t.methods)
      if (!m.isConstructor && m.tree.getBody() != null)
        for (Use u : drives(t, m.tree, m.tree.getBody()))
          if (defaults.contains(u.subsystem())) return;
    add("CMD-NO-STOP", "low", t.file, t.line, t.simple,
        t.simple + " sets a motor speed (" + call + "). The scan found no end() cleanup in"
            + " this class or its parsed parents. Without cleanup the motor can keep its last output."
            + CHECK_COMPOSED_CLEANUP,
        lineText(t.cu, t.line));
  }

  // ---------------------------------------------------------------------------------------------
  // API-DEPRECATED (rules read from the Markdown files in references/)
  // ---------------------------------------------------------------------------------------------

  /** The skill's references folder: --references, or next to this script when run with java. */
  static Path referencesDir;

  static Path defaultReferences() {
    try {
      Optional<String[]> args = ProcessHandle.current().info().arguments();
      if (args.isPresent())
        for (String a : args.get())
          if (a.endsWith("FrcReview.java")) {
            Path p = Paths.get(a).toRealPath().getParent();
            if (p != null && p.getParent() != null) return p.getParent().resolve("references");
          }
    } catch (IOException | RuntimeException e) {
      // No process information on this platform: the caller warns.
    }
    return null;
  }

  record ApiRule(String kind, String match, String requires, Integer deprecated, Integer removed,
      String instead, String source) {}

  static Integer yearOrNull(String s) {
    s = s.replace("`", "").trim();
    return s.matches("\\d{4}") ? Integer.valueOf(s) : null;
  }

  /** Reads every table headed "| Match |" in references/*.md. covers gets file → last season covered. */
  List<ApiRule> loadApiRules(Map<String, Integer> covers) {
    List<ApiRule> out = new ArrayList<>();
    if (referencesDir == null || !Files.isDirectory(referencesDir)) return out;
    List<Path> files;
    try (Stream<Path> s = Files.list(referencesDir)) {
      files = s.filter(p -> p.toString().endsWith(".md")).sorted().toList();
    } catch (IOException e) {
      return out;
    }
    for (Path f : files) {
      List<String> lines;
      try {
        lines = Files.readAllLines(f, StandardCharsets.UTF_8);
      } catch (IOException e) {
        continue;
      }
      boolean inTable = false;
      for (String raw : lines) {
        String line = raw.replace("\r", "").trim();
        Matcher cm = Pattern.compile("Covers seasons up to:\\s*(\\d{4})").matcher(line);
        if (cm.find()) covers.put(f.getFileName().toString(), Integer.valueOf(cm.group(1)));
        if (line.startsWith("| Match | Requires import |")) { inTable = true; continue; }
        if (!line.startsWith("|")) { inTable = false; continue; }
        if (!inTable || line.startsWith("| ---")) continue;
        String[] cells = line.substring(1, line.length() - (line.endsWith("|") ? 1 : 0)).split("\\|", -1);
        if (cells.length < 5) continue;
        String match = cells[0].replace("`", "").trim();
        int sp = match.indexOf(' ');
        if (sp < 0) continue;
        String kind = match.substring(0, sp);
        if (!Set.of("import", "type", "call", "name", "motor", "override").contains(kind)) continue;
        String req = cells[1].replace("`", "").trim();
        out.add(new ApiRule(kind, match.substring(sp + 1).trim(), req.equals("\u2014") || req.isEmpty() ? null : req,
            yearOrNull(cells[2]), yearOrNull(cells[3]), cells[4].trim(), f.getFileName().toString()));
      }
    }
    return out;
  }

  static boolean importsStartingWith(TypeInfo t, String prefix) {
    TypeInfo top = t;
    while (top.outer != null) top = top.outer;
    for (String i : top.singleImports) if (i.startsWith(prefix)) return true;
    for (String i : top.starImports) if (i.startsWith(prefix)) return true;
    return false;
  }

  void checkApis() {
    Map<String, Integer> covers = new TreeMap<>();
    List<ApiRule> rules = loadApiRules(covers);
    if (rules.isEmpty()) {
      warnings.add("The season reference files (references/*.md) were not found, so deprecated and"
          + " removed APIs were not checked. Run the scan with scripts/run.sh, or pass --references.");
      return;
    }
    Integer season = yearOrNull(Objects.requireNonNullElse(yearOf(gradleRioVersion()), ""));
    if (season == null) {
      warnings.add("The project's season could not be read from build.gradle, so deprecated and"
          + " removed APIs were not checked.");
      return;
    }
    if (gradleRioVersion().contains("alpha"))
      warnings.add("The project uses WPILib " + gradleRioVersion() + ", an alpha release. The API"
          + " references describe the newest release checked, so some removed or renamed APIs may"
          + " still exist in this alpha.");
    int oldest = covers.values().stream().min(Integer::compare).orElse(season);
    if (season > oldest) {
      List<String> stale = covers.entrySet().stream().filter(e -> e.getValue() < season)
          .map(e -> e.getKey() + " (up to " + e.getValue() + ")").toList();
      warnings.add("The project is season " + season + ", but these API references were checked only"
          + " for earlier seasons: " + String.join(", ", stale) + ". Newer deprecations may be missing.");
    }
    for (TypeInfo t : types.values().stream().filter(x -> x.project && x.outer == null)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      Set<String> projectTypes = types.values().stream().filter(x -> x.project).map(x -> x.simple)
          .collect(Collectors.toSet());
      Map<ApiRule, List<Integer>> hits = new LinkedHashMap<>();
      for (ApiRule r : rules) {
        Integer from = r.removed() != null && (r.deprecated() == null || season >= r.removed())
            ? r.removed() : r.deprecated();
        if (from == null || season < from) continue;
        if (r.deprecated() == null && r.removed() != null && season < r.removed()) continue;
        if (r.requires() != null && !importsStartingWith(t, r.requires())) continue;
        List<Integer> lines = new ArrayList<>();
        switch (r.kind()) {
          case "import" -> {
            CompilationUnitTree cu = t.cu;
            for (ImportTree it : cu.getImports()) {
              String q = it.getQualifiedIdentifier().toString().replaceFirst("^static ", "");
              if (q.equals(r.match()) || q.startsWith(r.match() + ".") || q.startsWith(r.match()))
                if (q.startsWith(r.match())) lines.add(line(cu, it));
            }
          }
          case "type" -> {
            if (projectTypes.contains(r.match())) break; // the team's own class of that name
            t.tree.accept(new TreeScanner<Void, Void>() {
              void hit(Tree node) { lines.add(line(t.cu, node)); }
              @Override public Void visitIdentifier(IdentifierTree id, Void v) {
                if (id.getName().contentEquals(r.match())) hit(id);
                return null;
              }
              @Override public Void visitMemberSelect(MemberSelectTree ms, Void v) {
                if (ms.getIdentifier().contentEquals(r.match())) hit(ms);
                return super.visitMemberSelect(ms, v);
              }
            }, null);
          }
          case "call" -> t.tree.accept(new TreeScanner<Void, Void>() {
            @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
              if (methodName(mi).equals(r.match()) && mi.getMethodSelect() instanceof MemberSelectTree
                  && types.values().stream().noneMatch(x -> x.project && !methodsNamed(x, r.match()).isEmpty()))
                lines.add(line(t.cu, mi));
              return super.visitMethodInvocation(mi, v);
            }
          }, null);
          case "motor" -> {
            for (Tree member : t.tree.getMembers())
              member.accept(new TreeScanner<Void, Void>() {
                @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
                  // One argument at most: Phoenix 5's set(mode, value) is a different method.
                  if (methodName(mi).equals(r.match()) && mi.getArguments().size() <= 1
                      && mi.getMethodSelect() instanceof MemberSelectTree ms
                      && MOTOR_TYPES.contains(String.valueOf(declaredTypeName(t, member, ms.getExpression()))))
                    lines.add(line(t.cu, mi));
                  return super.visitMethodInvocation(mi, v);
                }
              }, null);
          }
          case "override" -> {
            if (isRobotClass(t))
              for (MethodInfo m : methodsNamed(t, r.match()))
                if (m.paramTypeNames.isEmpty()) lines.add(m.line);
          }
          case "name" -> t.tree.accept(new TreeScanner<Void, Void>() {
            @Override public Void visitIdentifier(IdentifierTree id, Void v) {
              if (id.getName().contentEquals(r.match())) lines.add(line(t.cu, id));
              return null;
            }
            @Override public Void visitMemberSelect(MemberSelectTree ms, Void v) {
              if (ms.getIdentifier().contentEquals(r.match())) lines.add(line(t.cu, ms));
              return super.visitMemberSelect(ms, v);
            }
          }, null);
          default -> { }
        }
        if (!lines.isEmpty()) hits.put(r, lines.stream().distinct().sorted().toList());
      }
      // One finding per library file and status (removed or deprecated), listing every API it found.
      Map<String, List<ApiRule>> groups = new TreeMap<>();
      for (ApiRule r : hits.keySet()) {
        boolean removed = r.removed() != null && season >= r.removed();
        // Renamed robot methods are apart: without @Override they build, but never run.
        String kind = r.kind().equals("override") ? " robot methods" : "";
        groups.computeIfAbsent(r.source() + kind + (removed ? " removed" : " deprecated"), k -> new ArrayList<>()).add(r);
      }
      for (Map.Entry<String, List<ApiRule>> g : groups.entrySet()) {
        boolean removed = g.getKey().endsWith(" removed");
        List<ApiRule> rs = new ArrayList<>(g.getValue());
        rs.sort(Comparator.comparing(r -> hits.get(r).get(0)));
        int first = hits.get(rs.get(0)).get(0);
        String effect = rs.get(0).kind().equals("override")
            ? ", so WPILib never calls it (and with @Override this code will not build)"
            : ", so this code will not build";
        StringBuilder msg = new StringBuilder();
        if (rs.size() == 1) {
          ApiRule r = rs.get(0);
          msg.append(apiName(r)).append(removed ? " was removed in " + r.removed() + effect
              + " for season " + season + "." : " is deprecated since " + r.deprecated()
              + (r.removed() != null ? " and is removed in " + r.removed() + "." : " and will be removed in a later season."))
              .append(" Use instead: ").append(clean(r.instead())).append(".");
        } else {
          msg.append(rs.size()).append(removed ? " APIs used here were removed" + effect.replace("calls it", "calls them") + " for season "
              + season + ":" : " APIs used here are deprecated, and will stop building once they are removed:");
          for (ApiRule r : rs)
            msg.append(" ").append(apiName(r)).append(" (").append(removed ? "removed " + r.removed()
                : "deprecated " + r.deprecated() + (r.removed() != null ? ", removed " + r.removed() : ""))
                .append("; use ").append(clean(r.instead())).append(");");
          msg.setLength(msg.length() - 1);
          msg.append(".");
        }
        msg.append(" Source: references/").append(rs.get(0).source()).append(".");
        Finding f = add("API-DEPRECATED", "high", t.file, first, null, msg.toString(), lineText(t.cu, first));
        if (f == null) continue;
        f.severity = removed ? "must-fix" : "should-fix";
        int n = 0;
        for (ApiRule r : rs)
          for (Integer l : hits.get(r))
            if (l != first && n++ < 15) f.related.add(related(t.file, l, "uses " + apiName(r)));
      }
    }
  }

  static String apiName(ApiRule r) {
    return switch (r.kind()) {
      case "call" -> r.match() + "(...)";
      case "motor" -> "motor " + r.match() + "(...)";
      case "override" -> r.match() + "()";
      default -> r.match();
    };
  }

  static String clean(String s) {
    s = s.replace("`", "").trim();
    return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
  }

  // ---------------------------------------------------------------------------------------------
  // MECH-NO-LIMIT
  // ---------------------------------------------------------------------------------------------

  static final Pattern POSITION_MECHANISM = Pattern.compile("(?i).*(arm|elevator|pivot|wrist|lift"
      + "|telescope|extension|hood|turret|climb).*");
  static final Pattern POSITION_CONTROL = Pattern.compile("\\b(PositionVoltage|PositionDutyCycle"
      + "|PositionTorqueCurrentFOC|MotionMagicVoltage|MotionMagicDutyCycle|MotionMagicTorqueCurrentFOC"
      + "|MotionMagicExpoVoltage|MotionMagicExpoDutyCycle|MotionMagicExpoTorqueCurrentFOC"
      + "|ProfiledPIDController|kMAXMotionPositionControl)\\b|ControlType\\.kPosition\\b");
  static final Pattern LIMITS = Pattern.compile("(?i)softlimit|soft_limit|limitswitch|limit_switch"
      + "|DigitalInput|MathUtil\\.clamp|\\bclamp\\(|Math\\.min\\(\\s*Math\\.max|Math\\.max\\(\\s*Math\\.min"
      + "|ReverseLimit|ForwardLimit|isAtLimit|HardLimit");

  /** Project classes whose text counts for t: itself, outer and super types, IO implementations and the config classes they use. */
  Set<TypeInfo> relatedTypes(TypeInfo t) {
    Set<TypeInfo> out = new LinkedHashSet<>();
    out.add(t);
    for (TypeInfo o = t.outer; o != null; o = o.outer) out.add(o);
    out.addAll(parsedSupertypes(t, new HashSet<>()));
    for (FieldInfo f : t.fields.values()) {
      if (f.typeNames.isEmpty()) continue;
      TypeInfo ft = resolve(f.typeNames.get(0), t);
      if (ft == null || !ft.project || isSubsystem(ft)) continue;
      out.add(ft);
      for (TypeInfo x : types.values())
        if (x.project && parsedSupertypes(x, new HashSet<>()).contains(ft)) out.add(x);
    }
    return out;
  }

  boolean mentions(Set<TypeInfo> group, Pattern p) {
    for (TypeInfo x : group) {
      if (p.matcher(ownText(x)).find()) return true;
      if (p == LIMITS && setsLimitThroughConfig(x)) return true;
    }
    return false;
  }

  /** A soft limit set through a constants or config object, as setsCurrentLimit() does for current limits. */
  boolean setsLimitThroughConfig(TypeInfo t) {
    Set<TypeInfo> used = new LinkedHashSet<>();
    for (Tree member : t.tree.getMembers()) {
      if (member instanceof ClassTree) continue;
      member.accept(new TreeScanner<Void, Void>() {
        @Override public Void visitMemberSelect(MemberSelectTree ms, Void v) {
          List<String> parts = new ArrayList<>(List.of(ms.toString().split("\\.")));
          if (!parts.isEmpty() && parts.get(0).matches("[A-Z]\\w*")) {
            TypeInfo x = resolve(parts.get(0), t);
            int i = 1;
            for (; x != null && i < parts.size(); i++) {
              TypeInfo nested = types.get(x.fqn + "." + parts.get(i));
              if (nested == null) break;
              x = nested;
            }
            if (x != null && x.project && i < parts.size()) {
              FieldInfo fi = x.fields.get(parts.get(i));
              if (fi != null && fi.typeText != null && fi.typeText.matches("(?s).*Config.*")) used.add(x);
            }
          }
          return null;
        }
      }, null);
    }
    for (TypeInfo x : used) if (LIMITS.matcher(ownText(x)).find()) return true;
    return false;
  }

  void checkMechanismLimits() {
    for (TypeInfo t : types.values().stream().filter(x -> x.project && isSubsystem(x))
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      if (isAbstract(t) || !t.kind.equals("class") || generatedOrSim(t)) continue;
      Set<TypeInfo> group = relatedTypes(t);
      boolean byName = POSITION_MECHANISM.matcher(t.simple).matches()
          && !t.simple.matches("(?i).*(roller|intake|flywheel|shooter|drive|swerve|alarm|chassis).*");
      boolean byControl = mentions(group, POSITION_CONTROL);
      if (!byName && !byControl) continue;
      if (group.stream().noneMatch(x -> CAN_KIND.keySet().stream().anyMatch(k -> ownText(x).contains("new " + k + "("))
          || MOTOR_TYPES.stream().anyMatch(k -> ownText(x).contains("new " + k + "("))))
        continue; // no motor created here (or in its IO classes): nothing to limit
      if (mentions(group, LIMITS)) continue;
      add("MECH-NO-LIMIT", "low", t.file, t.line, t.simple,
          t.simple + " looks like a position mechanism (" + (byControl ? "it uses position control"
              : "by its name") + "), but no soft limit, limit switch or clamp on its setpoint was"
              + " found in it, its IO classes or the configs they use. A wrong setpoint, a sensor"
              + " that reads wrong, or a bug can then drive it into its hard stop and break"
              + " something. Set soft limits to the mechanism's real range (and check them on the"
              + " robot), or clamp every setpoint with MathUtil.clamp(...).",
          lineText(t.cu, t.line));
    }
  }

  // ---------------------------------------------------------------------------------------------
  // UNITS-MIX
  // ---------------------------------------------------------------------------------------------

  static final Set<String> DEG_WORDS = Set.of("deg", "degs", "degree", "degrees");
  static final Set<String> RAD_WORDS = Set.of("rad", "rads", "radian", "radians");

  /** The words of a camelCase or snake_case name, lower case. */
  static List<String> words(String name) {
    List<String> out = new ArrayList<>();
    for (String w : name.split("_|(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])"))
      if (!w.isEmpty()) out.add(w.toLowerCase(Locale.ROOT));
    return out;
  }

  /** "deg", "rad" or null, from the name of a variable, field or getter. */
  static String unitOf(ExpressionTree e) {
    if (e instanceof ParenthesizedTree p) return unitOf(p.getExpression());
    if (e instanceof UnaryTree u) return unitOf(u.getExpression());
    String name = null;
    if (e instanceof IdentifierTree id) name = id.getName().toString();
    else if (e instanceof MemberSelectTree ms) name = ms.getIdentifier().toString();
    else if (e instanceof MethodInvocationTree mi && mi.getArguments().isEmpty()) {
      name = methodName(mi);
      if (name.equals("getDegrees")) return "deg";
      if (name.equals("getRadians")) return "rad";
      if (!name.startsWith("get")) return null;
    }
    if (name == null) return null;
    List<String> w = words(name);
    boolean deg = w.stream().anyMatch(DEG_WORDS::contains);
    boolean rad = w.stream().anyMatch(RAD_WORDS::contains);
    if (deg == rad) return null; // neither, or a conversion name such as degreesToRadians
    return deg ? "deg" : "rad";
  }

  /** Calls whose first argument must be in radians, or in degrees. */
  static final Set<String> TAKES_RADIANS = Set.of("sin", "cos", "tan", "fromRadians", "toDegrees",
      "radiansToDegrees", "radiansToRotations");
  static final Set<String> TAKES_DEGREES = Set.of("fromDegrees", "toRadians", "degreesToRadians",
      "degreesToRotations");

  /** A name that indicates RPM, without also naming a conversion to or from another unit. */
  static boolean rpmName(String name) {
    List<String> parts = words(name);
    return parts.contains("rpm") && Collections.disjoint(parts,
        Set.of("to", "from", "rps", "rotations", "rad", "radians"));
  }

  static ExpressionTree unparenthesized(ExpressionTree e) {
    while (e instanceof ParenthesizedTree p) e = p.getExpression();
    return e;
  }

  static boolean rpmArgument(ExpressionTree e) {
    e = unparenthesized(e);
    if (e instanceof IdentifierTree id) return rpmName(id.getName().toString());
    if (e instanceof MemberSelectTree ms) return rpmName(ms.getIdentifier().toString());
    return e instanceof MethodInvocationTree mi && mi.getArguments().isEmpty()
        && methodName(mi).startsWith("get") && rpmName(methodName(mi));
  }

  static final Pattern MOTOR_TURNS_PER_MECHANISM_TURN = Pattern.compile(
      "(?i)\\bmotor (?:turns|rotations) per (?:flywheel|mechanism|output|wheel) (?:turn|rotation)\\b");

  boolean motorTurnsPerMechanismTurn(TypeInfo t, ExpressionTree expression) {
    ExpressionTree e = unparenthesized(expression);
    TypeInfo owner = t;
    String name;
    if (e instanceof IdentifierTree id) name = id.getName().toString();
    else if (e instanceof MemberSelectTree ms) {
      owner = resolve(ms.getExpression().toString(), t);
      name = ms.getIdentifier().toString();
    } else return false;
    if (owner == null) return false;
    FieldInfo field = owner.fields.get(name);
    if (field == null || !field.isStatic) return false;
    String declaration = lineText(owner.cu, field.line);
    int comment = declaration == null ? -1 : declaration.indexOf("//");
    return comment >= 0 && MOTOR_TURNS_PER_MECHANISM_TURN.matcher(declaration.substring(comment)).find();
  }

  /** Raw TalonFX velocity multiplied by an explicitly documented motor-to-mechanism reduction. */
  void checkPhoenixVelocity() {
    // Feedback configuration may already convert the reported velocity. Leave those projects to
    // manual review, including cases where a ratio is configured outside the class being checked.
    boolean feedbackScaling = sources.values().stream().anyMatch(
        s -> s.contains("SensorToMechanismRatio") || s.contains("RotorToSensorRatio"));
    for (TypeInfo t : types.values()) {
      if (!t.project || generatedOrSim(t) || !importsStartingWith(t, "com.ctre.phoenix6.")) continue;
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        member.accept(new TreeScanner<Void, Void>() {
          void report(String rule, Tree site, String message) {
            int line = line(t.cu, site);
            add(rule, "low", t.file, line, enclosing(t, site), message, lineText(t.cu, line));
          }

          void checkRpm(Tree site, List<? extends ExpressionTree> args) {
            if (args.size() == 1 && rpmArgument(args.get(0)))
              report("PHOENIX-RPM", site, "The argument name suggests RPM. The numeric"
                  + " VelocityVoltage request expects rotations per second. Check whether this"
                  + " value needs to be divided by 60.");
          }

          @Override public Void visitNewClass(NewClassTree nc, Void v) {
            if (simpleOf(nc.getIdentifier().toString()).equals("VelocityVoltage")) checkRpm(nc, nc.getArguments());
            return super.visitNewClass(nc, v);
          }

          @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
            if (methodName(mi).equals("withVelocity") && mi.getMethodSelect() instanceof MemberSelectTree ms) {
              ExpressionTree recv = unparenthesized(ms.getExpression());
              String type = recv instanceof NewClassTree nc ? simpleOf(nc.getIdentifier().toString())
                  : declaredTypeName(t, member, recv);
              if ("VelocityVoltage".equals(type)) checkRpm(mi, mi.getArguments());
            }
            return super.visitMethodInvocation(mi, v);
          }

          void multiplyFactors(ExpressionTree expression, List<ExpressionTree> factors) {
            ExpressionTree e = unparenthesized(expression);
            if (e instanceof BinaryTree b && b.getKind() == Tree.Kind.MULTIPLY) {
              multiplyFactors(b.getLeftOperand(), factors);
              multiplyFactors(b.getRightOperand(), factors);
            } else factors.add(e);
          }

          boolean rawVelocity(ExpressionTree e) {
            return e instanceof MethodInvocationTree value && methodName(value).equals("getValueAsDouble")
                && value.getMethodSelect() instanceof MemberSelectTree accessor
                && accessor.getExpression() instanceof MethodInvocationTree velocity
                && methodName(velocity).equals("getVelocity")
                && velocity.getMethodSelect() instanceof MemberSelectTree motor
                && "TalonFX".equals(declaredTypeName(t, member, motor.getExpression()));
          }

          @Override public Void visitReturn(ReturnTree ret, Void v) {
            if (!feedbackScaling && member instanceof MethodTree method
                && rpmName(method.getName().toString()) && ret.getExpression() != null) {
              List<ExpressionTree> factors = new ArrayList<>();
              multiplyFactors(ret.getExpression(), factors);
              if (factors.size() == 3 && factors.stream().anyMatch(this::rawVelocity)
                  && factors.stream().anyMatch(e -> e instanceof LiteralTree lit
                      && lit.getValue() instanceof Number n && n.doubleValue() == 60)
                  && factors.stream().anyMatch(e -> motorTurnsPerMechanismTurn(t, e)))
                report("GEAR-RATIO-DIRECTION", ret, "This RPM calculation multiplies TalonFX velocity"
                    + " by a ratio documented as motor turns per mechanism turn. If the reading is"
                    + " motor speed and the result is mechanism speed, divide by the ratio.");
            }
            return super.visitReturn(ret, v);
          }
        }, null);
      }
    }
  }

  void checkUnits() {
    for (TypeInfo t : types.values().stream().filter(x -> x.project && x.outer == null)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      if (generatedOrSim(t)) continue;
      t.tree.accept(new TreeScanner<Void, Void>() {
        void report(Tree site, String text) {
          int line = line(t.cu, site);
          add("UNITS-MIX", "low", t.file, line, enclosing(t, site), text
              + " WPILib's math (Math.sin, Rotation2d, kinematics) works in radians; Phoenix 6 works in"
              + " rotations. Convert with Units.degreesToRadians(...) or Math.toRadians(...), or use"
              + " Rotation2d.fromDegrees(...), and name each variable after its unit.",
              lineText(t.cu, line));
        }
        @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
          String name = methodName(mi);
          if (mi.getArguments().size() == 1) {
            String unit = unitOf(mi.getArguments().get(0));
            String arg = squash(mi.getArguments().get(0).toString());
            if ("deg".equals(unit) && TAKES_RADIANS.contains(name))
              report(mi, name + "(" + arg + ") needs radians, but " + arg + " is named as degrees.");
            else if ("rad".equals(unit) && TAKES_DEGREES.contains(name))
              report(mi, name + "(" + arg + ") needs degrees, but " + arg + " is named as radians.");
          }
          if (mi.getMethodSelect() instanceof MemberSelectTree ms && name.equals("of")
              && mi.getArguments().size() == 1) {
            String unitType = ms.getExpression().toString();
            String unit = unitOf(mi.getArguments().get(0));
            String arg = squash(mi.getArguments().get(0).toString());
            if (unitType.endsWith("Radians") && "deg".equals(unit))
              report(mi, unitType + ".of(" + arg + ") treats a value named as degrees as radians.");
            else if (unitType.endsWith("Degrees") && "rad".equals(unit))
              report(mi, unitType + ".of(" + arg + ") treats a value named as radians as degrees.");
          }
          return super.visitMethodInvocation(mi, v);
        }
        @Override public Void visitNewClass(NewClassTree nc, Void v) {
          String type = simpleOf(nc.getIdentifier().toString());
          if (type.equals("Rotation2d") && nc.getArguments().size() == 1
              && "deg".equals(unitOf(nc.getArguments().get(0)))) {
            String arg = squash(nc.getArguments().get(0).toString());
            report(nc, "new Rotation2d(" + arg + ") takes radians, but " + arg + " is named as degrees.");
          }
          return super.visitNewClass(nc, v);
        }
        @Override public Void visitBinary(BinaryTree b, Void v) {
          if (Set.of(Tree.Kind.PLUS, Tree.Kind.MINUS, Tree.Kind.LESS_THAN, Tree.Kind.GREATER_THAN,
              Tree.Kind.LESS_THAN_EQUAL, Tree.Kind.GREATER_THAN_EQUAL).contains(b.getKind())) {
            String l = unitOf(b.getLeftOperand()), r = unitOf(b.getRightOperand());
            if (l != null && r != null && !l.equals(r))
              report(b, "\"" + squash(b.toString()) + "\" combines a value named in degrees with one"
                  + " named in radians.");
          }
          return super.visitBinary(b, v);
        }
        @Override public Void visitAssignment(AssignmentTree a, Void v) {
          String l = unitOf(a.getVariable()), r = unitOf(a.getExpression());
          if (l != null && r != null && !l.equals(r))
            report(a, "\"" + squash(a.toString()) + "\" stores a value named in "
                + (r.equals("deg") ? "degrees" : "radians") + " in one named in "
                + (l.equals("deg") ? "degrees" : "radians") + ".");
          return super.visitAssignment(a, v);
        }
        @Override public Void visitVariable(VariableTree vt, Void v) {
          if (vt.getInitializer() != null) {
            List<String> w = words(vt.getName().toString());
            boolean deg = w.stream().anyMatch(DEG_WORDS::contains), rad = w.stream().anyMatch(RAD_WORDS::contains);
            String l = deg == rad ? null : deg ? "deg" : "rad";
            String r = unitOf(vt.getInitializer());
            if (l != null && r != null && !l.equals(r))
              report(vt, vt.getName() + " is named in " + (l.equals("deg") ? "degrees" : "radians")
                  + " but is set from " + squash(vt.getInitializer().toString()) + ", named in "
                  + (r.equals("deg") ? "degrees" : "radians") + ".");
          }
          return super.visitVariable(vt, v);
        }
      }, null);
    }
  }

  // ---------------------------------------------------------------------------------------------
  // SWALLOWED-EXCEPTION
  // ---------------------------------------------------------------------------------------------

  void checkEmptyCatch() {
    for (TypeInfo t : types.values().stream().filter(x -> x.project && x.outer == null)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      t.tree.accept(new TreeScanner<Void, Void>() {
        @Override public Void visitCatch(CatchTree c, Void v) {
          if (c.getBlock().getStatements().isEmpty()) {
            int line = line(t.cu, c);
            add("SWALLOWED-EXCEPTION", "high", t.file, line, enclosing(t, c),
                "This catch block is empty, so the error (" + c.getParameter().getType()
                    + ") disappears without a trace. At least report it (DriverStation.reportError"
                    + " or a log entry) so a failure on the robot can be found.",
                lineText(t.cu, line));
          }
          return super.visitCatch(c, v);
        }
      }, null);
    }
  }

  // ---------------------------------------------------------------------------------------------
  // MERGE-MARKER
  // ---------------------------------------------------------------------------------------------

  List<Path> mergeMarkerFiles() {
    List<Path> candidates = new ArrayList<>();
    for (String f : List.of("build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts")) {
      Path p = projectDir.resolve(f);
      if (Files.isRegularFile(p)) candidates.add(p);
    }
    for (String dir : List.of("src", "vendordeps")) {
      Path d = projectDir.resolve(dir);
      if (!Files.isDirectory(d)) continue;
      try (Stream<Path> s = Files.walk(d)) {
        s.filter(Files::isRegularFile)
            .filter(p -> p.toString().matches(".*\\.(java|json|gradle|kts|path|auto|traj|chor|properties)$"))
            .sorted().forEach(candidates::add);
      } catch (IOException ignored) {
      }
    }
    return candidates;
  }

  void checkMergeMarkers(List<Path> candidates) {
    Pattern start = Pattern.compile("^<{7}( .*)?$");
    for (Path p : candidates) {
      List<String> lines;
      try {
        lines = Files.readAllLines(p, StandardCharsets.UTF_8);
      } catch (IOException e) {
        continue;
      }
      String rel = projectDir.relativize(p).toString().replace('\\', '/');
      for (int i = 0; i < lines.size(); i++) {
        if (start.matcher(lines.get(i)).matches())
          add("MERGE-MARKER", "high", rel, i + 1, null,
              "A merge-conflict marker was left in the file. The project will not build until the"
                  + " conflict is resolved: choose the right version between <<<<<<<, ======= and"
                  + " >>>>>>>, and delete the markers.",
              lines.get(i).trim());
      }
    }
  }

  // ---------------------------------------------------------------------------------------------
  // VENDOR-MISMATCH
  // ---------------------------------------------------------------------------------------------

  void checkVendordeps() {
    String season = yearOf(gradleRioVersion());
    List<Map<String, String>> vds = vendordeps();
    if (season == null) {
      Set<String> years = vds.stream().map(v -> yearOf(vendorYear(v))).filter(Objects::nonNull)
          .collect(Collectors.toCollection(TreeSet::new));
      if (years.size() > 1)
        warnings.add("Vendordeps are from different seasons (" + String.join(", ", years)
            + ") and the GradleRIO version could not be read.");
      return;
    }
    for (Map<String, String> v : vds) {
      String year = yearOf(vendorYear(v));
      if (year == null || year.equals(season)) continue;
      add("VENDOR-MISMATCH", "high", v.get("file"), 1, null,
          v.get("name") + " " + v.get("version") + " is for the " + year + " season, but the project"
              + " uses GradleRIO " + gradleRioVersion() + " (" + season + "). Vendor libraries must"
              + " match the WPILib season, or the code may not build or may fail on the robot."
              + " Install the " + season + " version (WPILib: Manage Vendor Libraries).",
          "\"" + seasonKey(v) + "\": \"" + vendorYear(v) + "\"");
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Behavior diff (--base): what the robot does differently from the base ref
  // ---------------------------------------------------------------------------------------------

  /** Parses the sources and marks project classes. Returns the robot class, or null if none. */
  TypeInfo prepare(List<Path> files) throws IOException {
    if (!parse(files)) return null;
    TypeInfo root = findRoot(null);
    Path sourceRoot = root != null ? sourceRootOf(root) : null;
    if (root == null) {
      Path main = projectDir.resolve("src").resolve("main").resolve("java");
      sourceRoot = Files.isDirectory(main) ? main : projectDir;
    }
    for (TypeInfo t : types.values()) {
      t.project = sourceRoot != null && projectDir.resolve(t.file).startsWith(sourceRoot);
      t.origin = t.project ? "project" : "library";
    }
    for (TypeInfo t : types.values()) t.category = categorize(t, root);
    return root;
  }

  /** One fact about the robot's behavior: a key that stays the same across versions, and its value. */
  record Fact(String key, String value, Map<String, Object> info) {}

  /** The behavior facts of this project, by kind: bindings, default commands, CAN devices, ... */
  Map<String, Map<String, Fact>> behaviorFacts() throws IOException {
    Map<String, Map<String, Fact>> out = new LinkedHashMap<>();
    for (String k : List.of("bindings", "defaultCommands", "canDevices", "mechanisms", "constants", "autos"))
      out.put(k, new TreeMap<>());
    Set<String> all = types.values().stream().filter(t -> t.project).map(t -> t.fqn)
        .collect(Collectors.toCollection(TreeSet::new));
    Map<String, Object> b = extractBindings(all);
    for (Object o : (List<?>) b.get("bindings")) {
      Map<?, ?> m = (Map<?, ?>) o;
      String port = String.valueOf(m.get("controllerPort"));
      String controller = m.get("controller") + (port.isEmpty() ? "" : " (port " + port + ")");
      String trigger = triggerKey(String.valueOf(m.get("trigger"))) + "." + m.get("binding");
      String key = controller + " | " + trigger;
      Map<String, Object> info = new LinkedHashMap<>();
      info.put("controller", controller);
      info.put("trigger", trigger);
      putFact(out.get("bindings"), key, String.valueOf(m.get("command")), info, m);
    }
    for (Object o : (List<?>) b.get("defaultCommands")) {
      Map<?, ?> m = (Map<?, ?>) o;
      String mech = m.get("mechanism") != null ? simpleOf(String.valueOf(m.get("mechanism")))
          : String.valueOf(m.get("mechanismField"));
      Map<String, Object> info = new LinkedHashMap<>();
      info.put("mechanism", mech);
      putFact(out.get("defaultCommands"), mech, String.valueOf(m.get("command")), info, m);
    }
    for (CanDevice d : canDevices(new int[1])) {
      String where = d.holder();
      Map<String, Object> info = new LinkedHashMap<>();
      info.put("type", d.type());
      info.put("field", where);
      String value = d.id(); // bus names are often computed; compare the ID only
      Map<String, Object> at = new LinkedHashMap<>();
      at.put("file", d.file());
      at.put("line", d.line());
      putFact(out.get("canDevices"), d.type() + " " + where, value, info, at);
    }
    for (TypeInfo t : types.values()) {
      if (!t.project || !isSubsystem(t) || isAbstract(t) || !t.kind.equals("class")) continue;
      Map<String, Object> info = new LinkedHashMap<>();
      info.put("name", t.simple);
      Map<String, Object> at = new LinkedHashMap<>();
      at.put("file", t.file);
      at.put("line", t.line);
      putFact(out.get("mechanisms"), t.simple, "", info, at);
    }
    for (TypeInfo t : types.values()) {
      if (!t.project) continue;
      String owner = t.fqn.startsWith(t.pkg + ".") && !t.pkg.isEmpty() ? t.fqn.substring(t.pkg.length() + 1) : t.fqn;
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof VariableTree v && v.getInitializer() != null) {
          Set<Modifier> mods = v.getModifiers().getFlags();
          boolean constant = mods.contains(Modifier.STATIC) && mods.contains(Modifier.FINAL)
              || t.kind.equals("interface");
          if (!constant) continue;
          String type = v.getType() == null ? "" : v.getType().toString();
          if (!isConstantsClass(t) && !type.matches("double|float|int|long|short|byte|boolean|String"
              + "|Double|Float|Integer|Long|Boolean")) continue;
          String name = owner + "." + v.getName();
          constantFact(out.get("constants"), t, name, v.getName().toString(), v.getInitializer(), v);
        } else if (member instanceof BlockTree block && block.isStatic() && isConstantsClass(t)) {
          // Settings filled in a static block: CLIMBER.CurrentLimits.StatorCurrentLimit = 60;
          for (StatementTree st : block.getStatements())
            if (st instanceof ExpressionStatementTree es && es.getExpression() instanceof AssignmentTree a) {
              String target = squash(a.getVariable().toString());
              constantFact(out.get("constants"), t, owner + "." + target,
                  target.substring(target.lastIndexOf('.') + 1), a.getExpression(), st);
            }
        }
      }
    }
    Path deploy = projectDir.resolve("src").resolve("main").resolve("deploy");
    if (Files.isDirectory(deploy)) {
      try (Stream<Path> s = Files.walk(deploy)) {
        for (Path p : s.filter(Files::isRegularFile).sorted().toList()) {
          String rel = projectDir.relativize(p).toString().replace('\\', '/');
          String kind = rel.endsWith(".auto") ? "PathPlanner auto" : rel.endsWith(".path") ? "PathPlanner path"
              : rel.endsWith(".traj") ? "Choreo trajectory" : rel.endsWith(".chor") ? "Choreo project" : null;
          if (kind == null) continue;
          Map<String, Object> info = new LinkedHashMap<>();
          info.put("kind", kind);
          info.put("file", rel);
          String content = Files.readString(p, StandardCharsets.UTF_8).replace("\r\n", "\n");
          putFact(out.get("autos"), rel, Integer.toHexString(content.hashCode()), info, null);
        }
      }
    }
    return out;
  }

  /** A trigger's text without the bindings chained before this one: a.whileTrue(x).onFalse is a.onFalse. */
  static String triggerKey(String trigger) {
    String t = trigger.replaceAll("\\s+\\.", ".").replaceAll("\\s+", " ");
    int cut = t.length();
    for (String b : BINDING_BEHAVIOR.keySet()) {
      int i = t.indexOf("." + b + "(");
      if (i >= 0 && i < cut) cut = i;
    }
    return t.substring(0, cut);
  }

  void constantFact(Map<String, Fact> into, TypeInfo t, String name, String simpleName,
      ExpressionTree value, Tree site) {
    Map<String, Object> info = new LinkedHashMap<>();
    info.put("name", name);
    String kind = constantKind(simpleName);
    if (kind.equals("other") && t.simple.matches("(?i).*(ids|ports|can|channels|dio|pwm)")) kind = "id or port";
    info.put("kind", kind);
    Map<String, Object> at = new LinkedHashMap<>();
    at.put("file", t.file);
    at.put("line", line(t.cu, site));
    putFact(into, name, squash(value.toString()), info, at);
  }

  static void putFact(Map<String, Fact> into, String key, String value, Map<String, Object> info, Map<?, ?> at) {
    Map<String, Object> i = new LinkedHashMap<>(info);
    if (at != null) {
      i.put("file", at.get("file"));
      i.put("line", at.get("line"));
    }
    Fact old = into.get(key);
    // The same key twice (one button bound to two commands): one fact with both values.
    if (old != null) into.put(key, new Fact(key, old.value() + "; " + value, old.info()));
    else into.put(key, new Fact(key, value, i));
  }

  static final Pattern GAIN_NAME = Pattern.compile("(?:^|_|(?<=[a-z0-9]))[kK][PIDSVAGF](?=$|_|[A-Z0-9])"
      + "|(?i:gain|pid|feedforward)|_[PIDF]$|^[PIDF]$");

  /** What kind of setting a constant's name suggests, so the report can point out the risky ones. */
  static String constantKind(String name) {
    if (GAIN_NAME.matcher(name).find()) return "gain";
    String n = name.toLowerCase(Locale.ROOT);
    if (n.contains("current") || n.endsWith("amps")) return "current limit";
    if (n.matches(".*(limit|min|max|lower|upper|forward|reverse|stow|range).*")) return "limit";
    if (n.matches(".*(speed|velocity|rpm|rps|volt|percent|output|power|accel|cruise|jerk|rate).*")) return "speed";
    if (n.matches(".*(setpoint|position|angle|height|target|offset).*")) return "setpoint";
    if (n.matches("(.*_)?(id|can|port|channel|.*_id)|.*(Id|ID|Port|Channel)") || name.matches(".*(Id|ID|Port|Channel)$")) return "id or port";
    return "other";
  }

  /** Compares the base's facts with this project's. Each change lists before and after. */
  static Map<String, Object> diffFacts(String base, Map<String, Map<String, Fact>> before,
      Map<String, Map<String, Fact>> after) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("base", base);
    int total = 0;
    Map<String, Object> counts = new LinkedHashMap<>();
    for (String kind : after.keySet()) {
      Map<String, Fact> a = before.getOrDefault(kind, Map.of()), b = after.get(kind);
      List<Map<String, Object>> changes = new ArrayList<>();
      Set<String> keys = new TreeSet<>(a.keySet());
      keys.addAll(b.keySet());
      int addedOrRemoved = 0;
      for (String k : keys) {
        Fact x = a.get(k), y = b.get(k);
        if (x != null && y != null && x.value().equals(y.value())) continue;
        // New and deleted constants come with new and deleted code; only changed values are news.
        if (kind.equals("constants") && (x == null || y == null)) { addedOrRemoved++; continue; }
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("change", x == null ? "added" : y == null ? "removed" : "changed");
        Map<String, Object> info = new LinkedHashMap<>((y != null ? y : x).info());
        Object file = info.remove("file"), line = info.remove("line");
        if (kind.equals("autos")) info.remove("file");
        c.putAll(info);
        if (kind.equals("autos")) c.put("file", k);
        boolean hasValue = !kind.equals("mechanisms") && !kind.equals("autos");
        if (hasValue && x != null) c.put("before", x.value());
        if (hasValue && y != null) c.put("after", y.value());
        if (file != null && !kind.equals("autos")) {
          c.put("file", file);
          c.put("line", line);
          if (y == null) c.put("in", "base");
        }
        changes.add(c);
      }
      // A device that only moved or was renamed (same type and ID) is not a change to the robot.
      if (kind.equals("canDevices")) {
        List<Map<String, Object>> moved = new ArrayList<>();
        for (Map<String, Object> r : changes) {
          if (!"removed".equals(r.get("change"))) continue;
          for (Map<String, Object> n : changes)
            if ("added".equals(n.get("change")) && !moved.contains(n) && Objects.equals(n.get("type"), r.get("type"))
                && Objects.equals(n.get("after"), r.get("before"))) {
              moved.add(r);
              moved.add(n);
              break;
            }
        }
        changes.removeAll(moved);
      }
      // Risky constants first: gains, limits and speeds before the rest.
      if (kind.equals("constants"))
        changes.sort(Comparator.comparingInt((Map<String, Object> c) -> List.of("gain", "current limit",
            "limit", "speed", "setpoint", "id or port", "other").indexOf(String.valueOf(c.get("kind"))))
            .thenComparing(c -> String.valueOf(c.get("name"))));
      out.put(kind, changes);
      counts.put(kind, changes.size());
      if (kind.equals("constants")) counts.put("constantsAddedOrRemoved", addedOrRemoved);
      total += changes.size();
    }
    counts.put("total", total);
    out.put("summary", counts);
    return out;
  }

  /** The behavior diff against base, or a warning (and null) when the base cannot be read. */
  Map<String, Object> behaviorDiff(Path project, String base) {
    Path temp = null;
    try {
      temp = Files.createTempDirectory("frc-code-review-base-");
      String err = extractRef(project, base, temp);
      if (err != null) {
        warnings.add("No behavior diff: " + err);
        return null;
      }
      FrcReview other = new FrcReview(temp);
      List<Path> files = other.findSources();
      Map<String, Map<String, Fact>> before;
      if (files.isEmpty()) {
        before = new LinkedHashMap<>(); // the robot code is new on this branch
      } else {
        PrintStream saved = System.err;
        try {
          System.setErr(new PrintStream(OutputStream.nullOutputStream()));
          other.prepare(files);
        } finally {
          System.setErr(saved);
        }
        before = other.behaviorFacts();
      }
      return diffFacts(base, before, behaviorFacts());
    } catch (IOException | InterruptedException | RuntimeException e) {
      warnings.add("No behavior diff: could not read " + base + " (" + e + ").");
      return null;
    } finally {
      if (temp != null) deleteTree(temp);
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Reviewing a git ref without touching the checkout
  // ---------------------------------------------------------------------------------------------

  /** Extracts the project folder at ref into dest with `git archive`. Returns an error or null. */
  static String extractRef(Path project, String ref, Path dest) throws IOException, InterruptedException {
    String[] prefix = new String[1];
    String err = git(project, prefix, "rev-parse", "--show-prefix");
    if (err != null) return "Not a git repository (needed for --ref): " + err;
    String p = prefix[0].trim();
    Path zip = dest.resolve(".frc-code-review.zip");
    err = git(project, null, "archive", "--format=zip", "-o", zip.toString(),
        p.isEmpty() ? ref : ref + ":" + p);
    if (err != null) return "Could not read " + ref + " with git archive: " + err;
    try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
      ZipEntry e;
      while ((e = in.getNextEntry()) != null) {
        Path target;
        try {
          target = dest.resolve(e.getName()).normalize();
        } catch (InvalidPathException bad) {
          continue; // a file name this system cannot write (such as non-ASCII under LANG=C)
        }
        if (!target.startsWith(dest)) continue; // never write outside the temporary folder
        if (e.isDirectory()) Files.createDirectories(target);
        else {
          Files.createDirectories(target.getParent());
          Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
      }
    }
    Files.delete(zip);
    return null;
  }

  static String git(Path dir, String[] stdout, String... args) throws IOException, InterruptedException {
    List<String> cmd = new ArrayList<>(List.of("git", "-C", dir.toString()));
    cmd.addAll(List.of(args));
    Process pr;
    try {
      pr = new ProcessBuilder(cmd).redirectErrorStream(false).start();
    } catch (IOException e) {
      return "git is not installed or not on PATH";
    }
    String out, errText;
    try (InputStream o = pr.getInputStream(); InputStream er = pr.getErrorStream()) {
      out = new String(o.readAllBytes(), StandardCharsets.UTF_8);
      errText = new String(er.readAllBytes(), StandardCharsets.UTF_8);
    }
    int code = pr.waitFor();
    if (code != 0) return errText.trim().isEmpty() ? "git exited with " + code : errText.trim();
    if (stdout != null) stdout[0] = out;
    return null;
  }

  static void deleteTree(Path root) {
    try (Stream<Path> s = Files.walk(root)) {
      s.sorted(Comparator.reverseOrder()).forEach(p -> {
        try {
          Files.deleteIfExists(p);
        } catch (IOException ignored) {
        }
      });
    } catch (IOException ignored) {
    }
  }
}

// =================================================================================================
// BEGIN SHARED ROBOT MODEL
// This block is identical in frc-visualize-code/scripts/FrcVisualize.java and
// frc-code-review/scripts/FrcReview.java. Edit both copies together; tests/check-shared-model.sh
// fails if they differ. It parses a robot project's Java source (no compiling) and knows its types,
// fields, methods, subsystems, commands, button bindings, default commands and constants.
// =================================================================================================

class RobotModel {
  // ---------------------------------------------------------------------------------------------
  // Model
  // ---------------------------------------------------------------------------------------------

  static final class FieldInfo {
    String name;
    List<String> typeNames = new ArrayList<>();
    String typeText;
    boolean isStatic;
    String newType; // simple/qualified name when initialised with `new X(...)`
    ExpressionTree init;
    int line;
  }

  static final class MethodInfo {
    String name;
    String returnType;
    boolean isPublic;
    boolean isConstructor;
    MethodTree tree;
    int line;
    List<List<String>> paramTypeNames = new ArrayList<>();
  }

  static final class TypeInfo {
    String fqn, simple, pkg, kind, file;
    int line;
    TypeInfo outer;
    ClassTree tree;
    CompilationUnitTree cu;
    List<String> singleImports = new ArrayList<>();
    List<String> starImports = new ArrayList<>();
    List<String> extendsNames = new ArrayList<>();
    List<String> implementsNames = new ArrayList<>();
    Map<String, FieldInfo> fields = new LinkedHashMap<>();
    List<MethodInfo> methods = new ArrayList<>();
    Set<String> refs = new LinkedHashSet<>();
    Set<String> news = new LinkedHashSet<>();
    boolean project; // under the robot project's own source root (vs. vendored library source)
    String origin; // "project" or the top-level folder of the vendored library
    String category;
    boolean heuristicSubsystem;
  }

  // ---------------------------------------------------------------------------------------------
  // State
  // ---------------------------------------------------------------------------------------------

  final Path projectDir;
  final Map<String, TypeInfo> types = new LinkedHashMap<>();
  final Map<CompilationUnitTree, String> sources = new HashMap<>();
  SourcePositions positions;
  final List<String> warnings = new ArrayList<>();
  final Map<String, Integer> frameworkImports = new TreeMap<>();

  RobotModel(Path projectDir) {
    this.projectDir = projectDir;
  }

  // ---------------------------------------------------------------------------------------------
  // Source discovery and parsing
  // ---------------------------------------------------------------------------------------------

  static final Set<String> SKIP_DIRS =
      Set.of("build", "bin", "out", ".gradle", ".git", ".idea", ".vscode", "node_modules",
          ".wpilib", "gradle", "docs", "vendordeps", "test", "tests", "testFixtures", ".claude");

  List<Path> findSources() throws IOException {
    try (Stream<Path> s = Files.walk(projectDir)) {
      return s.filter(p -> p.toString().endsWith(".java"))
          .filter(p -> {
            Path rel = projectDir.relativize(p);
            for (int i = 0; i < rel.getNameCount() - 1; i++)
              if (SKIP_DIRS.contains(rel.getName(i).toString())) return false;
            return Files.isRegularFile(p);
          })
          .sorted()
          .collect(Collectors.toList());
    }
  }

  boolean parse(List<Path> files) throws IOException {
    JavaCompiler jc = ToolProvider.getSystemJavaCompiler();
    if (jc == null) {
      System.err.println("This Java is a JRE, not a JDK: it has no Java parser. Use the JDK that"
          + " ships with WPILib (e.g. ~/wpilib/<year>/jdk).");
      return false;
    }
    DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
    StandardJavaFileManager fm = jc.getStandardFileManager(diags, null, StandardCharsets.UTF_8);
    List<JavaFileObject> inputs = new ArrayList<>();
    for (JavaFileObject o : fm.getJavaFileObjectsFromPaths(files)) inputs.add(withoutModuleImports(o));
    JavacTask task = (JavacTask) jc.getTask(null, fm, diags, List.of("-proc:none"), null, inputs);
    Iterable<? extends CompilationUnitTree> units = task.parse();
    positions = Trees.instance(task).getSourcePositions();
    Map<String, Integer> errorsPerFile = new TreeMap<>();
    for (Diagnostic<? extends JavaFileObject> d : diags.getDiagnostics()) {
      if (d.getKind() == Diagnostic.Kind.ERROR && d.getSource() != null) {
        String f = projectDir.relativize(Paths.get(d.getSource().toUri())).toString();
        errorsPerFile.merge(f, 1, Integer::sum);
      }
    }
    errorsPerFile.forEach((f, n) -> warnings.add("Parse errors in " + f + " (" + n
        + "). Results for that file may be incomplete; this JDK is "
        + Runtime.version().feature() + " \u2014 newer Java syntax needs a newer JDK."));
    for (CompilationUnitTree cu : units) {
      sources.put(cu, cu.getSourceFile().getCharContent(true).toString());
      String pkg = cu.getPackageName() == null ? "" : cu.getPackageName().toString();
      List<String> single = new ArrayList<>(), star = new ArrayList<>();
      for (ImportTree it : cu.getImports()) {
        if (it.isStatic()) continue;
        String q = it.getQualifiedIdentifier().toString();
        if (q.endsWith(".*")) star.add(q.substring(0, q.length() - 2));
        else single.add(q);
        countFramework(q);
      }
      String file = projectDir.relativize(Paths.get(cu.getSourceFile().toUri())).toString()
          .replace('\\', '/');
      for (Tree t : cu.getTypeDecls())
        if (t instanceof ClassTree ct) collectType(ct, cu, pkg, single, star, file, null);
    }
    return true;
  }

  static final Pattern MODULE_IMPORT = Pattern.compile("(?m)^([ \\t]*)import[ \\t]+module[ \\t]+([\\w.]+)[ \\t]*;");

  /**
   * WPILib 2027 code may use Java 25 module imports (import module wpilib.command3;), which an older
   * JDK cannot parse. Reads each as the package import it stands for, on the same line; modules that
   * are not WPILib's are left out.
   */
  static JavaFileObject withoutModuleImports(JavaFileObject file) throws IOException {
    String text = file.getCharContent(true).toString();
    Matcher m = MODULE_IMPORT.matcher(text);
    if (!m.find()) return file;
    String plain = m.replaceAll(x -> {
      String module = x.group(2);
      boolean wpilib = module.equals("wpilib") || module.startsWith("wpilib.");
      return Matcher.quoteReplacement(x.group(1) + (wpilib ? "import org." + module + ".*;" : ""));
    });
    return new SimpleJavaFileObject(file.toUri(), JavaFileObject.Kind.SOURCE) {
      @Override public CharSequence getCharContent(boolean ignoreEncodingErrors) { return plain; }
    };
  }

  void countFramework(String imp) {
    String key = null;
    if (imp.startsWith("edu.wpi.first.wpilibj2.command")) key = "v2 (edu.wpi.first.wpilibj2.command)";
    else if (imp.startsWith("org.wpilib.command2")) key = "v2 (org.wpilib.command2)";
    else if (imp.startsWith("org.wpilib.command3")) key = "v3 (org.wpilib.command3)";
    else if (imp.startsWith("edu.wpi.first.wpilibj.command")) key = "v1 legacy (edu.wpi.first.wpilibj.command)";
    if (key != null) frameworkImports.merge(key, 1, Integer::sum);
  }

  void collectType(ClassTree ct, CompilationUnitTree cu, String pkg, List<String> single,
      List<String> star, String file, TypeInfo outer) {
    TypeInfo t = new TypeInfo();
    t.simple = ct.getSimpleName().toString();
    t.fqn = outer != null ? outer.fqn + "." + t.simple : (pkg.isEmpty() ? t.simple : pkg + "." + t.simple);
    t.pkg = pkg;
    t.kind = ct.getKind().name().toLowerCase(Locale.ROOT).replace("annotation_type", "annotation");
    t.file = file;
    t.line = line(cu, ct);
    t.outer = outer;
    t.tree = ct;
    t.cu = cu;
    t.singleImports = single;
    t.starImports = star;
    if (ct.getExtendsClause() != null) t.extendsNames.addAll(typeNames(ct.getExtendsClause()).subList(0, 1));
    for (Tree i : ct.getImplementsClause()) {
      List<String> n = typeNames(i);
      if (!n.isEmpty()) t.implementsNames.add(n.get(0));
    }
    // Interfaces list their super-interfaces in the implements clause in javac's tree; treat as extends.
    if (ct.getKind() == Tree.Kind.INTERFACE) {
      t.extendsNames.addAll(t.implementsNames);
      t.implementsNames.clear();
    }
    types.put(t.fqn, t);

    TreeScanner<Void, Void> refScanner = new TreeScanner<>() {
      @Override public Void visitIdentifier(IdentifierTree node, Void v) {
        String n = node.getName().toString();
        if (!n.isEmpty() && Character.isUpperCase(n.charAt(0))) t.refs.add(n);
        return null;
      }
      @Override public Void visitNewClass(NewClassTree node, Void v) {
        List<String> n = typeNames(node.getIdentifier());
        if (!n.isEmpty()) t.news.add(n.get(0));
        return super.visitNewClass(node, v);
      }
      @Override public Void visitMemberSelect(MemberSelectTree node, Void v) {
        // Qualified type use such as SwerveRequest.FieldCentric
        String full = node.toString();
        if (full.matches("([A-Z]\\w*\\.)+[A-Z]\\w*")) t.refs.add(full);
        return super.visitMemberSelect(node, v);
      }
    };

    for (Tree m : ct.getMembers()) {
      if (m instanceof ClassTree nested) {
        collectType(nested, cu, pkg, single, star, file, t);
        continue;
      }
      if (m instanceof VariableTree vt) {
        FieldInfo f = new FieldInfo();
        f.name = vt.getName().toString();
        f.typeText = vt.getType() == null ? "" : vt.getType().toString();
        f.typeNames = typeNames(vt.getType());
        f.isStatic = vt.getModifiers().getFlags().contains(Modifier.STATIC);
        f.init = vt.getInitializer();
        if (f.init instanceof NewClassTree nc) {
          List<String> n = typeNames(nc.getIdentifier());
          if (!n.isEmpty()) f.newType = n.get(0);
        }
        f.line = line(cu, vt);
        t.fields.put(f.name, f);
      } else if (m instanceof MethodTree mt) {
        MethodInfo mi = new MethodInfo();
        mi.name = mt.getName().toString();
        mi.isConstructor = mi.name.equals("<init>");
        mi.returnType = mt.getReturnType() == null ? "" : mt.getReturnType().toString();
        Set<Modifier> flags = mt.getModifiers().getFlags();
        mi.isPublic = flags.contains(Modifier.PUBLIC)
            || (ct.getKind() == Tree.Kind.INTERFACE && !flags.contains(Modifier.PRIVATE));
        mi.tree = mt;
        mi.line = line(cu, mt);
        for (VariableTree p : mt.getParameters()) mi.paramTypeNames.add(typeNames(p.getType()));
        t.methods.add(mi);
      }
      m.accept(refScanner, null);
    }
  }

  /** Type names used in a type tree, outermost first (generics, arrays and annotations unwrapped). */
  static List<String> typeNames(Tree tree) {
    List<String> out = new ArrayList<>();
    collectTypeNames(tree, out);
    return out;
  }

  static void collectTypeNames(Tree tree, List<String> out) {
    if (tree == null) return;
    if (tree instanceof IdentifierTree id) {
      String n = id.getName().toString();
      if (!n.isEmpty() && Character.isUpperCase(n.charAt(0))) out.add(n);
    } else if (tree instanceof MemberSelectTree ms) {
      out.add(ms.toString());
    } else if (tree instanceof ParameterizedTypeTree pt) {
      collectTypeNames(pt.getType(), out);
      for (Tree a : pt.getTypeArguments()) collectTypeNames(a, out);
    } else if (tree instanceof ArrayTypeTree at) {
      collectTypeNames(at.getType(), out);
    } else if (tree instanceof WildcardTree wt) {
      collectTypeNames(wt.getBound(), out);
    } else if (tree instanceof AnnotatedTypeTree an) {
      collectTypeNames(an.getUnderlyingType(), out);
    } else if (tree instanceof UnionTypeTree ut) {
      for (Tree a : ut.getTypeAlternatives()) collectTypeNames(a, out);
    }
  }

  int line(CompilationUnitTree cu, Tree t) {
    long pos = positions.getStartPosition(cu, t);
    return pos < 0 ? 0 : (int) cu.getLineMap().getLineNumber(pos);
  }

  String text(CompilationUnitTree cu, Tree t) {
    long s = positions.getStartPosition(cu, t), e = positions.getEndPosition(cu, t);
    String src = sources.get(cu);
    if (s < 0 || e < 0 || src == null || e > src.length()) return t.toString();
    return src.substring((int) s, (int) e);
  }

  // ---------------------------------------------------------------------------------------------
  // Name resolution
  // ---------------------------------------------------------------------------------------------

  /** Resolves a simple or dotted type name used inside ctx to a parsed type, or null. */
  TypeInfo resolve(String name, TypeInfo ctx) {
    if (name == null || name.isEmpty()) return null;
    int dot = name.indexOf('.');
    if (dot > 0) {
      TypeInfo head = resolve(name.substring(0, dot), ctx);
      if (head != null) return types.get(head.fqn + name.substring(dot));
      return types.get(name); // fully qualified
    }
    for (TypeInfo o = ctx; o != null; o = o.outer) {
      TypeInfo n = types.get(o.fqn + "." + name);
      if (n != null) return n;
      if (o.simple.equals(name)) return o;
    }
    // Nested types inherited from parsed supertypes
    for (TypeInfo sup : parsedSupertypes(ctx, new HashSet<>())) {
      TypeInfo n = types.get(sup.fqn + "." + name);
      if (n != null) return n;
    }
    for (String imp : ctx.singleImports) {
      if (imp.endsWith("." + name)) return types.get(imp);
    }
    TypeInfo samePkg = types.get(ctx.pkg.isEmpty() ? name : ctx.pkg + "." + name);
    if (samePkg != null) return samePkg;
    for (String p : ctx.starImports) {
      TypeInfo n = types.get(p + "." + name);
      if (n != null) return n;
    }
    return null;
  }

  List<TypeInfo> parsedSupertypes(TypeInfo t, Set<String> seen) {
    List<TypeInfo> out = new ArrayList<>();
    if (t == null || !seen.add(t.fqn)) return out;
    for (String n : concat(t.extendsNames, t.implementsNames)) {
      TypeInfo s = resolveNoSuper(n, t);
      if (s != null) {
        out.add(s);
        out.addAll(parsedSupertypes(s, seen));
      }
    }
    return out;
  }

  /** resolve() without the inherited-nested-type step, to avoid recursion while walking supertypes. */
  TypeInfo resolveNoSuper(String name, TypeInfo ctx) {
    int dot = name.indexOf('.');
    if (dot > 0) {
      TypeInfo head = resolveNoSuper(name.substring(0, dot), ctx);
      return head != null ? types.get(head.fqn + name.substring(dot)) : types.get(name);
    }
    for (TypeInfo o = ctx; o != null; o = o.outer) {
      TypeInfo n = types.get(o.fqn + "." + name);
      if (n != null) return n;
    }
    for (String imp : ctx.singleImports) if (imp.endsWith("." + name)) return types.get(imp);
    TypeInfo samePkg = types.get(ctx.pkg.isEmpty() ? name : ctx.pkg + "." + name);
    if (samePkg != null) return samePkg;
    for (String p : ctx.starImports) {
      TypeInfo n = types.get(p + "." + name);
      if (n != null) return n;
    }
    return null;
  }

  /** Best-effort fully qualified name for a type that may not be parsed (e.g. a WPILib class). */
  String qualify(String name, TypeInfo ctx) {
    TypeInfo r = resolve(name, ctx);
    if (r != null) return r.fqn;
    String head = name.contains(".") ? name.substring(0, name.indexOf('.')) : name;
    String tail = name.contains(".") ? name.substring(name.indexOf('.')) : "";
    for (String imp : ctx.singleImports) if (imp.endsWith("." + head)) return imp + tail;
    return name;
  }

  static <T> List<T> concat(List<T> a, List<T> b) {
    List<T> l = new ArrayList<>(a);
    l.addAll(b);
    return l;
  }

  /** Every supertype name reachable from t, qualified where possible (parsed and external). */
  Set<String> allSupertypes(TypeInfo t) {
    Set<String> out = new LinkedHashSet<>();
    Deque<TypeInfo> q = new ArrayDeque<>(List.of(t));
    Set<String> seen = new HashSet<>();
    while (!q.isEmpty()) {
      TypeInfo c = q.poll();
      if (!seen.add(c.fqn)) continue;
      for (String n : concat(c.extendsNames, c.implementsNames)) {
        out.add(qualify(n, c));
        TypeInfo r = resolveNoSuper(n, c);
        if (r != null) q.add(r);
      }
    }
    return out;
  }

  // ---------------------------------------------------------------------------------------------
  // FRC classification
  // ---------------------------------------------------------------------------------------------

  static final Set<String> ROBOT_BASES = Set.of("TimedRobot", "TimesliceRobot", "IterativeRobotBase",
      "RobotBase", "LoggedRobot", "CommandRobot", "OpModeRobot", "LoggedOpModeRobot");
  static final Set<String> SUBSYSTEM_BASES = Set.of("SubsystemBase", "Subsystem", "Mechanism");
  static final Pattern COMMAND_BASE = Pattern.compile(
      "(Command|CommandBase|\\w*CommandGroup|InstantCommand|RunCommand|StartEndCommand|"
          + "FunctionalCommand|WaitCommand|\\w*PIDCommand|ProfiledPIDCommand|TrapezoidProfileCommand|"
          + "ConditionalCommand|SelectCommand|DeferredCommand|ProxyCommand|RepeatCommand|"
          + "ScheduleCommand|WrapperCommand)");

  static String simpleOf(String q) {
    int i = q.lastIndexOf('.');
    return i < 0 ? q : q.substring(i + 1);
  }

  static boolean isWpilibCommandPkg(String q) {
    return q.startsWith("edu.wpi.first.wpilibj2.command") || q.startsWith("org.wpilib.command")
        || q.startsWith("edu.wpi.first.wpilibj.command");
  }

  boolean isSubsystem(TypeInfo t) {
    for (String s : allSupertypes(t)) {
      String simple = simpleOf(s);
      if (SUBSYSTEM_BASES.contains(simple) && (isWpilibCommandPkg(s) || !s.contains("."))) return true;
    }
    return false;
  }

  boolean isCommandClass(TypeInfo t) {
    for (String s : allSupertypes(t)) {
      if (COMMAND_BASE.matcher(simpleOf(s)).matches() && (isWpilibCommandPkg(s) || !s.contains(".")))
        return true;
    }
    return false;
  }

  boolean isRobotClass(TypeInfo t) {
    for (String s : allSupertypes(t)) if (ROBOT_BASES.contains(simpleOf(s))) return true;
    return false;
  }

  String categorize(TypeInfo t, TypeInfo root) {
    if (t == root) return "robot";
    String lowerPkg = t.pkg.toLowerCase(Locale.ROOT);
    boolean subsystem = isSubsystem(t);
    if (!subsystem && t.project && t.kind.equals("class")) {
      // A project class whose superclass is unparsed and named like a subsystem.
      for (String s : t.extendsNames) {
        TypeInfo r = resolve(s, t);
        if (r == null && simpleOf(s).endsWith("Subsystem") && !qualify(s, t).startsWith("java.")) {
          subsystem = true;
          t.heuristicSubsystem = true;
          warnings.add(t.simple + " treated as a subsystem because its superclass " + s
              + " is named like one; its source was not found to confirm.");
        }
      }
    }
    if (!t.project) return subsystem || isCommandClass(t) ? "library-base" : "library";
    if (subsystem) return "subsystem";
    if (t.simple.equals("RobotContainer")) return "container";
    if (isCommandClass(t)) return "command";
    if (t.simple.endsWith("Constants") || t.simple.equals("Constants") || lowerPkg.endsWith(".constants")
        || lowerPkg.contains(".constants.") || t.simple.equals("Ports")) return "constants";
    if (lowerPkg.contains(".commands") || lowerPkg.contains(".autos") || lowerPkg.endsWith(".auto")
        || t.simple.equals("Superstructure") || t.simple.endsWith("Commands")) return "command";
    if (lowerPkg.contains(".subsystems")) return "subsystem-part";
    return "other";
  }

  TypeInfo findRoot(String rootName) {
    if (rootName != null) {
      for (TypeInfo t : types.values())
        if (t.fqn.equals(rootName) || t.simple.equals(rootName)) return t;
      return null;
    }
    List<TypeInfo> robots = types.values().stream().filter(t -> t.outer == null)
        .filter(this::isRobotClass).collect(Collectors.toList());
    for (TypeInfo t : robots) if (t.simple.equals("Robot")) return t;
    if (!robots.isEmpty()) {
      if (robots.size() > 1)
        warnings.add("Several robot classes found; using " + robots.get(0).fqn + ". Pass --root to choose.");
      return robots.get(0);
    }
    for (TypeInfo t : types.values()) if (t.simple.equals("Robot") && t.outer == null) return t;
    return null;
  }

  Path sourceRootOf(TypeInfo root) {
    Path f = projectDir.resolve(root.file).getParent();
    if (!root.pkg.isEmpty()) {
      for (int i = 0; i < root.pkg.split("\\.").length && f != null; i++) f = f.getParent();
    }
    return f;
  }

  // ---------------------------------------------------------------------------------------------
  // Button bindings and default commands
  // ---------------------------------------------------------------------------------------------

  static final Map<String, String> BINDING_BEHAVIOR = new LinkedHashMap<>();
  static {
    BINDING_BEHAVIOR.put("onTrue", "press: starts the command (it runs until it ends or is interrupted)");
    BINDING_BEHAVIOR.put("onFalse", "release: starts the command");
    BINDING_BEHAVIOR.put("onChange", "press or release: starts the command");
    BINDING_BEHAVIOR.put("whileTrue", "held: runs while held, cancelled on release");
    BINDING_BEHAVIOR.put("whileFalse", "not held: runs while released, cancelled on press");
    BINDING_BEHAVIOR.put("toggleOnTrue", "press: toggles the command on/off");
    BINDING_BEHAVIOR.put("toggleOnFalse", "release: toggles the command on/off");
    // Legacy (pre-2023) names
    BINDING_BEHAVIOR.put("whenPressed", "press: starts the command (legacy API)");
    BINDING_BEHAVIOR.put("whenReleased", "release: starts the command (legacy API)");
    BINDING_BEHAVIOR.put("whileHeld", "held: runs repeatedly while held (legacy API)");
    BINDING_BEHAVIOR.put("whenHeld", "held: runs while held (legacy API)");
    BINDING_BEHAVIOR.put("toggleWhenPressed", "press: toggles the command (legacy API)");
    BINDING_BEHAVIOR.put("whenActive", "trigger becomes true: starts the command (legacy API)");
    BINDING_BEHAVIOR.put("whileActiveContinuous", "while true: runs repeatedly (legacy API)");
    BINDING_BEHAVIOR.put("whileActiveOnce", "while true: runs (legacy API)");
  }

  static final Map<String, String> FACE_HINT = Map.of(
      "faceDown", "south face button (A on Xbox)",
      "faceRight", "east face button (B on Xbox)",
      "faceLeft", "west face button (X on Xbox)",
      "faceUp", "north face button (Y on Xbox)");

  Map<String, Object> extractBindings(Set<String> reachable) {
    List<Object> bindings = new ArrayList<>();
    List<Object> defaults = new ArrayList<>();
    Map<String, Map<String, Object>> controllers = new LinkedHashMap<>();
    for (String id : reachable) {
      TypeInfo t = types.get(id);
      if (!t.project) continue;
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        member.accept(new TreeScanner<Void, Void>() {
          @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
            String name = methodName(mi);
            if (BINDING_BEHAVIOR.containsKey(name) && mi.getArguments().size() == 1
                && mi.getMethodSelect() instanceof MemberSelectTree ms) {
              bindings.add(binding(t, ms.getExpression(), name, mi.getArguments().get(0), mi, controllers));
            } else if (name.equals("setDefaultCommand") && mi.getArguments().size() == 1) {
              defaults.add(defaultCommand(t, mi));
            }
            return super.visitMethodInvocation(mi, v);
          }
        }, null);
      }
    }
    bindings.sort(Comparator.comparing((Object o) -> String.valueOf(((Map<?, ?>) o).get("controllerPort")))
        .thenComparing(o -> String.valueOf(((Map<?, ?>) o).get("controller")))
        .thenComparing(o -> String.valueOf(((Map<?, ?>) o).get("file")))
        .thenComparingInt(o -> (Integer) ((Map<?, ?>) o).get("line")));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("controllers", new ArrayList<>(controllers.values()));
    out.put("bindings", bindings);
    out.put("defaultCommands", defaults);
    return out;
  }

  static String methodName(MethodInvocationTree mi) {
    ExpressionTree s = mi.getMethodSelect();
    if (s instanceof MemberSelectTree ms) return ms.getIdentifier().toString();
    if (s instanceof IdentifierTree id) return id.getName().toString();
    return "";
  }

  Map<String, Object> binding(TypeInfo ctx, ExpressionTree trigger, String how, ExpressionTree cmd,
      Tree site, Map<String, Map<String, Object>> controllers) {
    Map<String, Object> b = new LinkedHashMap<>();
    String[] ctrl = new String[3]; // field, type, port
    String pretty = prettyTrigger(ctx, trigger, ctrl);
    if (ctrl[0] != null) {
      Map<String, Object> c = controllers.computeIfAbsent(ctx.fqn + "#" + ctrl[0], k -> {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", ctrl[0]);
        m.put("type", ctrl[1]);
        m.put("port", ctrl[2]);
        m.put("declaredIn", ctx.fqn);
        return m;
      });
      b.put("controller", c.get("name"));
      b.put("controllerType", c.get("type"));
      b.put("controllerPort", c.get("port"));
    } else {
      b.put("controller", "(custom trigger)");
      b.put("controllerType", "");
      b.put("controllerPort", "");
    }
    b.put("trigger", pretty);
    String hint = null;
    for (Map.Entry<String, String> e : FACE_HINT.entrySet())
      if (pretty.matches(".*\\b" + e.getKey() + "\\b.*")) hint = (hint == null ? "" : hint + "; ") + e.getKey() + " = " + e.getValue();
    if (hint != null) b.put("triggerHint", hint);
    b.put("binding", how);
    b.put("behavior", BINDING_BEHAVIOR.get(how));
    b.put("command", squash(text(ctx.cu, cmd)));
    Map<String, Object> mech = mechanisms(ctx, cmd);
    b.put("mechanisms", mech.get("mechanisms"));
    b.put("commandMethods", mech.get("methods"));
    b.put("declaredIn", ctx.fqn);
    b.put("file", ctx.file);
    b.put("line", line(ctx.cu, site));
    return b;
  }

  Map<String, Object> defaultCommand(TypeInfo ctx, MethodInvocationTree mi) {
    Map<String, Object> d = new LinkedHashMap<>();
    String target = ctx.simple;
    String targetFqn = ctx.fqn;
    if (mi.getMethodSelect() instanceof MemberSelectTree ms) {
      ExpressionTree recv = ms.getExpression();
      String recvText = text(ctx.cu, recv);
      target = recvText;
      TypeInfo tt = fieldType(ctx, rootIdentifier(recv));
      if (tt != null && recv instanceof IdentifierTree) targetFqn = tt.fqn;
      else if (recvText.equals("this")) targetFqn = ctx.fqn;
      else targetFqn = null;
    }
    d.put("mechanismField", target);
    d.put("mechanism", targetFqn);
    ExpressionTree cmd = mi.getArguments().get(0);
    d.put("command", squash(text(ctx.cu, cmd)));
    d.put("mechanisms", mechanisms(ctx, cmd).get("mechanisms"));
    d.put("declaredIn", ctx.fqn);
    d.put("file", ctx.file);
    d.put("line", line(ctx.cu, mi));
    return d;
  }

  static String squash(String s) {
    s = s.replaceAll("\\s+", " ").replaceAll("\\( ", "(").replaceAll(" \\)", ")").replaceAll("\\. ", ".").trim();
    return s.length() > 220 ? s.substring(0, 217) + "..." : s;
  }

  static String rootIdentifier(ExpressionTree e) {
    while (true) {
      if (e instanceof MethodInvocationTree mi) e = mi.getMethodSelect();
      else if (e instanceof MemberSelectTree ms) {
        if (ms.getExpression() instanceof IdentifierTree id && id.getName().contentEquals("this"))
          return ms.getIdentifier().toString();
        e = ms.getExpression();
      } else if (e instanceof ParenthesizedTree p) e = p.getExpression();
      else if (e instanceof IdentifierTree id) return id.getName().toString();
      else return null;
    }
  }

  FieldInfo findField(TypeInfo ctx, String name) {
    if (name == null) return null;
    for (TypeInfo o = ctx; o != null; o = o.outer) {
      FieldInfo f = o.fields.get(name);
      if (f != null) return f;
      for (TypeInfo s : parsedSupertypes(o, new HashSet<>())) {
        FieldInfo sf = s.fields.get(name);
        if (sf != null) return sf;
      }
    }
    return null;
  }

  TypeInfo fieldType(TypeInfo ctx, String name) {
    FieldInfo f = findField(ctx, name);
    if (f == null || f.typeNames.isEmpty()) return null;
    return resolve(f.typeNames.get(0), ctx);
  }

  /** Readable trigger text, e.g. "start + not leftBumper". Fills ctrl[] with field, type, port. */
  String prettyTrigger(TypeInfo ctx, ExpressionTree e, String[] ctrl) {
    if (e instanceof ParenthesizedTree p) return prettyTrigger(ctx, p.getExpression(), ctrl);
    if (e instanceof MethodInvocationTree mi && mi.getMethodSelect() instanceof MemberSelectTree ms) {
      String m = ms.getIdentifier().toString();
      ExpressionTree recv = ms.getExpression();
      List<? extends ExpressionTree> args = mi.getArguments();
      switch (m) {
        case "and": return prettyTrigger(ctx, recv, ctrl) + " + " + prettyArg(ctx, args, ctrl);
        case "or": return prettyTrigger(ctx, recv, ctrl) + " or " + prettyArg(ctx, args, ctrl);
        case "negate": return "not " + prettyTrigger(ctx, recv, ctrl);
        case "debounce": return prettyTrigger(ctx, recv, ctrl) + " (debounced)";
        case "castTo": return prettyTrigger(ctx, recv, ctrl);
        default:
      }
      if (recv instanceof IdentifierTree || (recv instanceof MemberSelectTree rs
          && rs.getExpression() instanceof IdentifierTree ti && ti.getName().contentEquals("this"))) {
        noteController(ctx, rootIdentifier(recv), ctrl);
        String a = args.isEmpty() ? "" : "(" + args.stream().map(x -> squash(text(ctx.cu, x))).collect(Collectors.joining(", ")) + ")";
        return m + a;
      }
    }
    if (e instanceof NewClassTree nc) {
      String type = simpleOf(nc.getIdentifier().toString());
      List<? extends ExpressionTree> args = nc.getArguments();
      if ((type.equals("JoystickButton") || type.equals("POVButton")) && args.size() >= 2) {
        noteController(ctx, rootIdentifier(args.get(0)), ctrl);
        return (type.equals("POVButton") ? "POV " : "button ") + squash(text(ctx.cu, args.get(1)));
      }
      if (type.equals("Trigger") && args.size() == 1) {
        return "custom: " + squash(text(ctx.cu, args.get(0)));
      }
    }
    if (e instanceof IdentifierTree id) {
      // A Trigger stored in a field/variable; keep its name.
      return id.getName().toString();
    }
    return squash(text(ctx.cu, e));
  }

  String prettyArg(TypeInfo ctx, List<? extends ExpressionTree> args, String[] ctrl) {
    if (args.size() != 1) return "?";
    String[] other = new String[3];
    String s = prettyTrigger(ctx, args.get(0), other);
    if (other[0] != null && ctrl[0] != null && !other[0].equals(ctrl[0])) s = other[0] + "." + s;
    if (ctrl[0] == null) System.arraycopy(other, 0, ctrl, 0, 3);
    return s;
  }

  void noteController(TypeInfo ctx, String fieldName, String[] ctrl) {
    if (fieldName == null || ctrl[0] != null) return;
    FieldInfo f = findField(ctx, fieldName);
    if (f == null) return;
    ctrl[0] = fieldName;
    ctrl[1] = f.typeNames.isEmpty() ? f.typeText : simpleOf(f.typeNames.get(0));
    ctrl[2] = "";
    if (f.init instanceof NewClassTree nc && !nc.getArguments().isEmpty()) {
      ctrl[2] = constantValue(ctx, nc.getArguments().get(0), 0);
    }
  }

  /** Evaluates a literal or a reference to a constant initialised with a literal. */
  String constantValue(TypeInfo ctx, ExpressionTree e, int depth) {
    if (depth > 4) return squash(text(ctx.cu, e));
    if (e instanceof LiteralTree lt) return String.valueOf(lt.getValue());
    if (e instanceof ParenthesizedTree p) return constantValue(ctx, p.getExpression(), depth + 1);
    if (e instanceof IdentifierTree id) {
      FieldInfo f = findField(ctx, id.getName().toString());
      if (f != null && f.init != null) return constantValue(ctx, f.init, depth + 1);
    }
    if (e instanceof MemberSelectTree ms) {
      TypeInfo owner = resolve(ms.getExpression().toString(), ctx);
      if (owner != null) {
        FieldInfo f = owner.fields.get(ms.getIdentifier().toString());
        if (f != null && f.init != null) return constantValue(owner, f.init, depth + 1);
      }
    }
    return squash(text(ctx.cu, e));
  }

  /**
   * Which mechanisms (subsystems) a command expression refers to: subsystem fields it names, and —
   * one call at a time, up to a few levels deep — the subsystem fields used by the project methods
   * it calls. This is a static estimate, not the command's declared requirements.
   */
  Map<String, Object> mechanisms(TypeInfo ctx, ExpressionTree expr) {
    Set<String> mechs = new TreeSet<>();
    Set<String> methods = new LinkedHashSet<>();
    scanMechs(ctx, expr, 0, new HashSet<>(), mechs, methods);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("mechanisms", new ArrayList<>(mechs));
    m.put("methods", new ArrayList<>(methods));
    return m;
  }

  void scanMechs(TypeInfo ctx, Tree tree, int depth, Set<String> visited, Set<String> mechs,
      Set<String> methods) {
    if (tree == null || depth > 5) return;
    tree.accept(new TreeScanner<Void, Void>() {
      @Override public Void visitIdentifier(IdentifierTree id, Void v) {
        String n = id.getName().toString();
        if (n.equals("this")) {
          if (ctx.category.equals("subsystem")) mechs.add(ctx.fqn);
          return null;
        }
        TypeInfo ft = fieldType(ctx, n);
        if (ft != null && isMechanism(ft)) mechs.add(ft.fqn);
        return null;
      }
      @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void v) {
        ExpressionTree sel = mi.getMethodSelect();
        String name = methodName(mi);
        TypeInfo target = null;
        if (sel instanceof IdentifierTree) target = ctx; // unqualified call within this class
        else if (sel instanceof MemberSelectTree ms) {
          ExpressionTree recv = ms.getExpression();
          if (recv instanceof IdentifierTree rid) {
            String rn = rid.getName().toString();
            if (rn.equals("this")) target = ctx;
            else {
              target = fieldType(ctx, rn);
              if (target == null) {
                TypeInfo stat = resolve(rn, ctx); // static call such as Autos.shoot(...)
                if (stat != null && stat.project) target = stat;
              }
            }
          }
        }
        if (target != null) {
          if (isMechanism(target)) {
            mechs.add(target.fqn);
            if (target != ctx || sel instanceof MemberSelectTree) methods.add(target.simple + "." + name);
          } else if (target.project) {
            methods.add(target.simple + "." + name);
            for (MethodInfo m : methodsNamed(target, name)) {
              String key = target.fqn + "#" + name + "#" + m.line;
              if (m.tree.getBody() != null && visited.add(key))
                scanMechs(target, m.tree.getBody(), depth + 1, visited, mechs, methods);
            }
          }
        }
        return super.visitMethodInvocation(mi, v);
      }
      @Override public Void visitNewClass(NewClassTree nc, Void v) {
        TypeInfo t = resolve(typeNames(nc.getIdentifier()).stream().findFirst().orElse(""), ctx);
        if (t != null && t.project) methods.add("new " + t.simple);
        return super.visitNewClass(nc, v);
      }
    }, null);
  }

  boolean isMechanism(TypeInfo t) {
    return t.category.equals("subsystem") || (t.category.equals("library-base") && isSubsystem(t));
  }

  List<MethodInfo> methodsNamed(TypeInfo t, String name) {
    List<MethodInfo> out = new ArrayList<>();
    for (MethodInfo m : t.methods) if (m.name.equals(name)) out.add(m);
    if (out.isEmpty())
      for (TypeInfo s : parsedSupertypes(t, new HashSet<>()))
        for (MethodInfo m : s.methods) if (m.name.equals(name)) out.add(m);
    return out;
  }

  // ---------------------------------------------------------------------------------------------
  // Project metadata and JSON
  // ---------------------------------------------------------------------------------------------

  Map<String, Object> projectMeta(TypeInfo root) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("name", projectDir.getFileName() == null ? "" : projectDir.getFileName().toString());
    String wpilib = "unknown";
    for (String f : List.of("build.gradle", "build.gradle.kts")) {
      Path p = projectDir.resolve(f);
      if (Files.isRegularFile(p)) {
        try {
          Matcher mt = Pattern.compile("GradleRIO\"?\\)?\\s*version\\s*\\(?\\s*\"([^\"]+)\"")
              .matcher(Files.readString(p));
          if (mt.find()) wpilib = mt.group(1);
        } catch (IOException ignored) {
        }
      }
    }
    m.put("wpilibVersion", wpilib);
    String team = "";
    Path prefs = projectDir.resolve(".wpilib").resolve("wpilib_preferences.json");
    if (Files.isRegularFile(prefs)) {
      try {
        Matcher mt = Pattern.compile("\"teamNumber\"\\s*:\\s*(\\d+)").matcher(Files.readString(prefs));
        if (mt.find()) team = mt.group(1);
      } catch (IOException ignored) {
      }
    }
    m.put("teamNumber", team);
    String fw;
    Set<String> kinds = frameworkImports.keySet().stream()
        .map(k -> k.substring(0, k.indexOf(' '))).collect(Collectors.toCollection(TreeSet::new));
    if (kinds.isEmpty()) fw = "none detected";
    else fw = String.join(" + ", kinds.stream().map(k -> "Commands " + k).toList());
    m.put("commandFramework", fw);
    m.put("commandFrameworkImports", frameworkImports);
    long edu = types.values().stream().filter(t -> t.project)
        .flatMap(t -> t.singleImports.stream()).filter(i -> i.startsWith("edu.wpi.first")).count();
    long org = types.values().stream().filter(t -> t.project)
        .flatMap(t -> t.singleImports.stream()).filter(i -> i.startsWith("org.wpilib")).count();
    m.put("wpilibNamespace", org > 0 && edu == 0 ? "org.wpilib (2027+)"
        : edu > 0 && org == 0 ? "edu.wpi.first (2026 and earlier)"
        : org > 0 ? "mixed: org.wpilib and edu.wpi.first" : "unknown");
    m.put("rootFile", root.file);
    m.put("parsedFiles", types.values().stream().map(t -> t.file).distinct().count());
    m.put("javaVersionUsed", Runtime.version().toString());
    return m;
  }

  // ---------------------------------------------------------------------------------------------
  // Minimal JSON writer (sorted, stable output so regenerated files diff cleanly)
  // ---------------------------------------------------------------------------------------------

  static final class Json {
    static String write(Object o) {
      StringBuilder sb = new StringBuilder();
      write(o, sb, 0);
      return sb.toString();
    }

    static void write(Object o, StringBuilder sb, int ind) {
      if (o == null) sb.append("null");
      else if (o instanceof String s) str(s, sb);
      else if (o instanceof Number || o instanceof Boolean) sb.append(o);
      else if (o instanceof Map<?, ?> m) {
        if (m.isEmpty()) {
          sb.append("{}");
          return;
        }
        sb.append("{\n");
        int i = 0;
        for (Map.Entry<?, ?> e : m.entrySet()) {
          sb.append("  ".repeat(ind + 1));
          str(String.valueOf(e.getKey()), sb);
          sb.append(": ");
          write(e.getValue(), sb, ind + 1);
          sb.append(++i < m.size() ? ",\n" : "\n");
        }
        sb.append("  ".repeat(ind)).append('}');
      } else if (o instanceof Collection<?> c) {
        if (c.isEmpty()) {
          sb.append("[]");
          return;
        }
        boolean simple = c.stream().allMatch(x -> x instanceof String || x instanceof Number);
        if (simple && c.stream().mapToInt(x -> String.valueOf(x).length() + 4).sum() < 100) {
          sb.append('[');
          int i = 0;
          for (Object x : c) {
            write(x, sb, ind);
            if (++i < c.size()) sb.append(", ");
          }
          sb.append(']');
          return;
        }
        sb.append("[\n");
        int i = 0;
        for (Object x : c) {
          sb.append("  ".repeat(ind + 1));
          write(x, sb, ind + 1);
          sb.append(++i < c.size() ? ",\n" : "\n");
        }
        sb.append("  ".repeat(ind)).append(']');
      } else str(String.valueOf(o), sb);
    }

    static void str(String s, StringBuilder sb) {
      sb.append('"');
      for (char ch : s.toCharArray()) {
        switch (ch) {
          case '"' -> sb.append("\\\"");
          case '\\' -> sb.append("\\\\");
          case '\n' -> sb.append("\\n");
          case '\r' -> sb.append("\\r");
          case '\t' -> sb.append("\\t");
          case '<' -> sb.append("\\u003c"); // safe to embed inside <script>
          default -> {
            if (ch < 0x20) sb.append(String.format("\\u%04x", (int) ch));
            else sb.append(ch);
          }
        }
      }
      sb.append('"');
    }
  }
}

// =================================================================================================
// END SHARED ROBOT MODEL
// =================================================================================================
