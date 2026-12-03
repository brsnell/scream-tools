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

  static final String VERSION = "1.0.0";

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
    Path project = Paths.get(".");
    Path out = null;
    String ref = null;
    List<String> only = new ArrayList<>();
    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--project" -> project = Paths.get(args[++i]);
        case "--out" -> out = Paths.get(args[++i]);
        case "--ref" -> ref = args[++i];
        case "--files" -> {
          while (i + 1 < args.length && !args[i + 1].startsWith("--")) only.add(args[++i]);
        }
        case "--version" -> {
          System.out.println("frc-code-review " + VERSION);
          return;
        }
        case "-h", "--help" -> {
          System.out.println(
              "usage: java FrcReview.java [--project DIR] [--ref REF] [--files F...] [--out FILE]\n"
                  + "  --project  robot project folder (default: current folder)\n"
                  + "  --ref      review this git ref (branch, tag, commit or fetched pull request)\n"
                  + "             instead of the working tree; the checkout is not changed\n"
                  + "  --files    report findings only for these files (paths relative to the\n"
                  + "             project); the whole project is still read\n"
                  + "  --out      write the JSON here (default: print it)\n"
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
      code = r.run(project, ref, only, out);
    } finally {
      if (temp != null) deleteTree(temp);
    }
    System.exit(code);
  }

  int run(Path originalProject, String ref, List<String> only, Path out) throws IOException {
    // Java only.
    List<String> otherLanguages = otherLanguages();
    List<Path> files = findSources();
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
    if (!parse(files)) return 2;

    TypeInfo root = findRoot(null);
    Path sourceRoot = root != null ? sourceRootOf(root) : null;
    if (root == null) {
      warnings.add("No robot class (extending TimedRobot or RobotBase) was found; every class under"
          + " src/main/java is treated as robot code.");
      Path main = projectDir.resolve("src").resolve("main").resolve("java");
      sourceRoot = Files.isDirectory(main) ? main : projectDir;
    }
    for (TypeInfo t : types.values()) {
      t.project = sourceRoot != null && projectDir.resolve(t.file).startsWith(sourceRoot);
      t.origin = t.project ? "project" : "library";
    }
    for (TypeInfo t : types.values()) t.category = categorize(t, root);

    Map<String, Object> settings = teamSettings();

    checkLoops();
    checkCanIds();
    checkBindings();
    checkEmptyCatch();
    checkMergeMarkers();
    checkVendordeps();

    applySettings(settings);
    List<Finding> shown = filter(only);
    shown.sort(Comparator.comparingInt((Finding f) -> SEVERITY_ORDER.indexOf(f.severity))
        .thenComparing(f -> f.file).thenComparingInt(f -> f.line).thenComparing(f -> f.rule));

    Map<String, Object> json = new LinkedHashMap<>();
    json.put("tool", "frc-code-review " + VERSION);
    json.put("project", meta(originalProject, ref, root));
    json.put("teamRules", settings);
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
    String text = Json.write(json) + "\n";
    if (out != null) {
      Path parent = out.toAbsolutePath().getParent();
      if (parent != null) Files.createDirectories(parent);
      Files.writeString(out, text, StandardCharsets.UTF_8);
    } else {
      System.out.print(text);
    }
    System.err.println("frc-code-review " + VERSION + ": " + shown.size() + " finding(s) ("
        + summary.get("must-fix") + " must-fix, " + summary.get("should-fix") + " should-fix), "
        + warnings.size() + " warning(s)" + (out != null ? "; wrote " + out : ""));
    return 0;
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
        v.put("frcYear", jsonString(text, "frcYear"));
        out.add(v);
      }
    } catch (IOException ignored) {
    }
    return out;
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

  List<Finding> filter(List<String> only) {
    if (only.isEmpty()) return new ArrayList<>(findings);
    Set<String> keep = only.stream().map(FrcReview::normalizePath).collect(Collectors.toSet());
    List<Finding> out = new ArrayList<>();
    for (Finding f : findings) {
      boolean hit = keep.contains(f.file);
      for (Map<String, Object> r : f.related) hit |= keep.contains(String.valueOf(r.get("file")));
      if (hit) out.add(f);
    }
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
      "simulationPeriodic", "simulationPeriodicInternal");
  /** Command methods called every loop while the command runs. */
  static final Set<String> COMMAND_LOOP_METHODS = Set.of("execute", "isFinished");
  /** Methods that run once on the main thread (still must not block). */
  static final Set<String> MAIN_THREAD_ONCE_METHODS = Set.of("initialize", "end", "robotInit",
      "autonomousInit", "teleopInit", "testInit", "disabledInit", "disabledExit", "autonomousExit",
      "teleopExit", "testExit", "simulationInit", "driverStationConnected");

  /**
   * Command factories and constructors whose lambda or method-reference arguments run every loop,
   * by argument index. Argument lists not named here run once (runOnce, InstantCommand, ...).
   */
  static final Map<String, Set<Integer>> EVERY_LOOP_ARGS = Map.of(
      "run", Set.of(0), "runEnd", Set.of(0), "RunCommand", Set.of(0),
      "FunctionalCommand", Set.of(1, 3), "Trigger", Set.of(0, 1), "until", Set.of(0),
      "onlyWhile", Set.of(0), "waitUntil", Set.of(0));
  static final Set<String> ONCE_ARG_CALLS = Set.of("runOnce", "InstantCommand", "startEnd",
      "StartEndCommand", "runEnd", "FunctionalCommand", "finallyDo", "handleInterrupt",
      "beforeStarting", "andThen", "onlyIf", "unless");

  /** Calls whose lambdas run on another thread: not the robot loop. */
  static final Set<String> OTHER_THREAD = Set.of("Thread", "Notifier", "submit", "execute",
      "scheduleAtFixedRate", "scheduleWithFixedDelay", "runAsync", "supplyAsync", "startPeriodic");

  static final Set<String> WAIT_CONDITION_CALLS = Set.of("get", "hasElapsed", "getFPGATimestamp",
      "getTimestamp", "atSetpoint", "atGoal", "atReference", "isFinished", "getPosition",
      "getVelocity", "getAngle", "getDistance", "getValue", "getValueAsDouble", "getAsBoolean",
      "getAsDouble", "isPressed", "isDone", "isScheduled", "getMatchTime");

  record Context(boolean everyLoop, String entry, String entryFile, int entryLine) {}

  void checkLoops() {
    List<TypeInfo> sorted = types.values().stream().filter(t -> t.project)
        .sorted(Comparator.comparing(t -> t.fqn)).toList();
    for (TypeInfo t : sorted) {
      boolean command = isCommandClass(t);
      for (MethodInfo m : t.methods) {
        if (m.tree.getBody() == null) continue;
        String where = t.simple + "." + m.name;
        Context ctx = null;
        if (EVERY_LOOP_METHODS.contains(m.name) && m.paramTypeNames.isEmpty())
          ctx = new Context(true, where, t.file, m.line);
        else if (command && COMMAND_LOOP_METHODS.contains(m.name))
          ctx = new Context(true, where, t.file, m.line);
        else if ((command && MAIN_THREAD_ONCE_METHODS.contains(m.name))
            || (isRobotClass(t) && MAIN_THREAD_ONCE_METHODS.contains(m.name)))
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
          ctx.entry() + " → " + e.getKey().simple + "." + name);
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
                  path + " → " + e.getKey().simple + "." + name);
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
        waitingLoop(t, node, node.getCondition(), node.getStatement(), ctx, path);
        return super.visitWhileLoop(node, v);
      }
      @Override public Void visitDoWhileLoop(DoWhileLoopTree node, Void v) {
        waitingLoop(t, node, node.getCondition(), node.getStatement(), ctx, path);
        return super.visitDoWhileLoop(node, v);
      }
    }, null);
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
          sel + " runs 50 times a second here. Console output is slow on the roboRIO and floods the"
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
            + " until it finishes, and the value it waits on may never change while it blocks. Let a"
            + " command wait instead (isFinished(), until(...), waitUntil(...)). " + where(ctx, path),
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
      String symbol, String evidence, TypeInfo owner) {}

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

  void checkCanIds() {
    List<CanDevice> devices = new ArrayList<>();
    int[] unresolved = {0};
    for (TypeInfo t : types.values().stream().filter(x -> x.project)
        .sorted(Comparator.comparing(x -> x.fqn)).toList()) {
      for (Tree member : t.tree.getMembers()) {
        if (member instanceof ClassTree) continue;
        member.accept(new TreeScanner<Void, Void>() {
          @Override public Void visitNewClass(NewClassTree nc, Void v) {
            String type = simpleOf(nc.getIdentifier().toString().replaceAll("<.*>", ""));
            String kind = CAN_KIND.get(type);
            if (kind != null && !nc.getArguments().isEmpty()) {
              String id = constantValue(t, nc.getArguments().get(0), 0).trim();
              if (id.matches("\\d+")) {
                String bus = "";
                if (CTRE_KINDS.contains(kind) && nc.getArguments().size() >= 2)
                  bus = busName(t, nc.getArguments().get(1));
                int line = line(t.cu, nc);
                devices.add(new CanDevice(kind, type, bus, id, t.file, line, enclosing(t, nc),
                    lineText(t.cu, line), t));
              } else {
                unresolved[0]++;
              }
            }
            return super.visitNewClass(nc, v);
          }
        }, null);
      }
    }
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

  void checkMergeMarkers() {
    List<Path> candidates = new ArrayList<>();
    for (String f : List.of("build.gradle", "build.gradle.kts", "settings.gradle")) {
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
      Set<String> years = vds.stream().map(v -> yearOf(v.get("frcYear"))).filter(Objects::nonNull)
          .collect(Collectors.toCollection(TreeSet::new));
      if (years.size() > 1)
        warnings.add("Vendordeps are from different seasons (" + String.join(", ", years)
            + ") and the GradleRIO version could not be read.");
      return;
    }
    for (Map<String, String> v : vds) {
      String year = yearOf(v.get("frcYear"));
      if (year == null || year.equals(season)) continue;
      add("VENDOR-MISMATCH", "high", v.get("file"), 1, null,
          v.get("name") + " " + v.get("version") + " is for the " + year + " season, but the project"
              + " uses GradleRIO " + gradleRioVersion() + " (" + season + "). Vendor libraries must"
              + " match the WPILib season, or the code may not build or may fail on the robot."
              + " Install the " + season + " version (WPILib: Manage Vendor Libraries).",
          "\"frcYear\": \"" + v.get("frcYear") + "\"");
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
        Path target = dest.resolve(e.getName()).normalize();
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
    JavacTask task = (JavacTask) jc.getTask(null, fm, diags, List.of("-proc:none"), null,
        fm.getJavaFileObjectsFromPaths(files));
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
        + Runtime.version().feature() + " — newer Java syntax needs a newer JDK."));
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
      "RobotBase", "LoggedRobot", "CommandRobot");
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
