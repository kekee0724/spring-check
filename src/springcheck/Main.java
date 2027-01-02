package springcheck;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public class Main {
    static final String VERSION = "0.5.0";
    private static final Set<String> SKIP = Set.of(".git", "target", "build", "node_modules", "out");
    private static final String IGNORE_MARKER = "spring-check:ignore";
    private static final String IGNORE_FILE_MARKER = IGNORE_MARKER + "-file";
    private static final Pattern INLINE_IGNORE = Pattern.compile(IGNORE_MARKER + "(?!-file)");
    private static final Set<String> FORMATS = Set.of("text", "json", "sarif");
    private static final String USAGE = "Usage: java -cp out springcheck.Main [--format text|json|sarif] [--changed-since ref] [--list-rules] [--version] [folder]";

    static List<String> listRules() {
        return Rules.all().stream()
                .map(Rule::name)
                .sorted()
                .toList();
    }

    /** The command line after parse(). */
    record Arguments(String format, boolean listRules, boolean version, String folder, String changedSince) {
    }

    public static void main(String[] args) throws IOException {
        // --version wins over every other argument, wherever it appears.
        for (String arg : args) {
            if ("--version".equals(arg)) {
                System.out.println("spring-check " + VERSION);
                return;
            }
        }
        Arguments arguments;
        try {
            arguments = parse(args);
        } catch (IllegalArgumentException error) {
            System.err.println(error.getMessage());
            System.err.println(USAGE);
            System.exit(2);
            return;
        }
        String format = arguments.format();

        if (arguments.listRules()) {
            List<String> names = listRules();
            if ("json".equals(format)) {
                printUtf8(JsonOutput.names(names));
            } else {
                names.forEach(System.out::println);
            }
            return;
        }

        Path root = Path.of(arguments.folder());
        String pathError = validatePath(root);
        if (pathError != null) {
            System.err.println(pathError);
            System.exit(2);
            return;
        }
        List<Problem> problems = checkOrExit(root, arguments.changedSince());
        // Json and SARIF keep stdout for the document alone, so the counts and the summary go to stderr.
        PrintStream summary = "text".equals(format) ? System.out : System.err;
        if ("json".equals(format)) {
            printUtf8(JsonOutput.problems(problems));
        } else if ("sarif".equals(format)) {
            printUtf8(SarifOutput.log(problems, Path.of("").toAbsolutePath()));
        } else {
            boolean github = "true".equals(System.getenv("GITHUB_ACTIONS"));
            for (Problem problem : problems) {
                System.out.println(github ? annotation(problem) : text(problem));
            }
        }
        countByRule(problems).forEach((rule, count) -> summary.println(rule + ": " + count));
        summary.println(problems.size() + " problem(s) found");
        if (!problems.isEmpty()) {
            System.exit(1);
        }
    }

    /** The message to print when the path cannot be checked, or null when it exists. */
    static String validatePath(Path path) {
        return Files.exists(path) ? null : "spring-check: " + path + " does not exist";
    }

    /** Reads the options in any order. A bad option throws IllegalArgumentException with a message. */
    static Arguments parse(String[] args) {
        String format = null;
        boolean listRules = false;
        boolean version = false;
        String folder = null;
        String changedSince = null;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--format".equals(arg)) {
                if (format != null) {
                    throw new IllegalArgumentException("--format is given more than once.");
                }
                if (i + 1 == args.length || args[i + 1].startsWith("--")) {
                    throw new IllegalArgumentException("--format needs a value: text, json or sarif.");
                }
                format = args[++i];
                if (!FORMATS.contains(format)) {
                    throw new IllegalArgumentException("Unknown format '" + format + "'. Use text, json or sarif.");
                }
            } else if ("--changed-since".equals(arg)) {
                if (changedSince != null) {
                    throw new IllegalArgumentException("--changed-since is given more than once.");
                }
                if (++i == args.length || args[i].isBlank() || args[i].startsWith("-")) {
                    throw new IllegalArgumentException("--changed-since needs a Git ref.");
                }
                changedSince = args[i];
            } else if ("--version".equals(arg)) {
                version = true;
            } else if ("--list-rules".equals(arg)) {
                // Only honored before the folder, as it always was.
                if (folder == null) {
                    listRules = true;
                }
            } else if (arg.startsWith("--")) {
                throw new IllegalArgumentException("Unknown option '" + arg + "'.");
            } else if (folder == null) {
                folder = arg; // any further folder is ignored, as before
            }
        }
        if (listRules && "sarif".equals(format)) {
            // SARIF is a scan result; a list of rule names has no SARIF form.
            throw new IllegalArgumentException("--list-rules does not take --format sarif. Use text or json.");
        }
        return new Arguments(format == null ? "text" : format, listRules, version, folder == null ? "." : folder, changedSince);
    }

    /** Prints on stdout as UTF-8, whatever the platform's default encoding is. */
    private static void printUtf8(String text) {
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        out.println(text);
        out.flush();
    }

    static Map<String, Integer> countByRule(List<Problem> problems) {
        Map<String, Integer> counts = new TreeMap<>();
        for (Problem problem : problems) {
            counts.merge(problem.rule(), 1, Integer::sum);
        }
        return counts;
    }

    private static List<Problem> checkOrExit(Path root, String ref) throws IOException {
        Set<Path> changed;
        try {
            changed = ref == null ? null : changedFiles(root, ref);
        } catch (IOException error) {
            System.err.println("spring-check: --changed-since " + ref + ": " + error.getMessage());
            System.exit(2);
            return List.of();
        }
        try {
            return check(root, changed);
        } catch (ProjectConfig.ConfigException error) {
            System.err.println(error.getMessage());
            System.exit(2);
            return List.of();
        }
    }

    private static Set<Path> changedFiles(Path root, String ref) throws IOException {
        Path dir = Files.isDirectory(root) ? root : root.toAbsolutePath().getParent();
        Set<Path> paths = new HashSet<>();
        // Git diff includes staged and unstaged edits, but knows nothing about untracked files.
        paths.addAll(gitPaths(dir, "git", "diff", "--relative", "--name-only", "-z", ref, "--", "."));
        paths.addAll(gitPaths(dir, "git", "ls-files", "--others", "--exclude-standard", "-z", "--", "."));
        return paths;
    }

    private static List<Path> gitPaths(Path dir, String... command) throws IOException {
        Process git = new ProcessBuilder(command).directory(dir.toFile())
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var stdout = git.getInputStream()) {
            String output = new String(stdout.readAllBytes(), StandardCharsets.UTF_8);
            if (git.waitFor() != 0) {
                throw new IOException("Git failed in " + dir + ". Check the repository and ref.");
            }
            return Stream.of(output.split("\0")).filter(name -> !name.isEmpty())
                    .map(name -> dir.resolve(name).toAbsolutePath().normalize()).toList();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while running Git.", error);
        } finally {
            git.destroy();
        }
    }

    static List<Problem> check(Path root) throws IOException {
        return check(root, null);
    }

    static List<Problem> check(Path root, Set<Path> changed) throws IOException {
        Set<String> disabled = ProjectConfig.disabledRules(root);
        List<Rule> rules = Rules.all().stream().filter(rule -> !disabled.contains(rule.name())).toList();
        List<Path> files;
        try (Stream<Path> stream = Files.walk(root)) {
            files = stream.filter(file -> changed == null || changed.contains(file.toAbsolutePath().normalize()))
                    .filter(Files::isRegularFile).filter(file -> !skipped(root, file)).sorted().toList();
        }
        List<Problem> problems = new ArrayList<>();
        for (Path file : files) {
            problems.addAll(checkFile(file, rules));
        }
        return problems;
    }

    private static List<Problem> checkFile(Path file, List<Rule> rules) throws IOException {
        String name = file.normalize().toString().replace('\\', '/');
        List<Rule> matchingRules = rules.stream().filter(rule -> rule.checks(name)).toList();
        if (matchingRules.isEmpty()) {
            return List.of();
        }
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        List<String> lines = text.lines().toList();
        if (isFileIgnored(name, lines)) {
            return List.of();
        }
        List<Problem> problems = new ArrayList<>();
        for (Rule rule : matchingRules) {
            for (Problem problem : rule.run(name, lines)) {
                if (!isIgnored(lines, problem.line())) {
                    problems.add(problem);
                }
            }
        }
        return problems;
    }

    private static boolean isFileIgnored(String name, List<String> lines) {
        String comment = name.endsWith(".java") ? "//" : "#";
        return lines.stream().limit(10).map(String::strip)
                .anyMatch(line -> line.startsWith(comment)
                        && line.substring(comment.length()).strip().equals(IGNORE_FILE_MARKER));
    }

    private static boolean isIgnored(List<String> lines, int lineNumber) {
        return lineNumber >= 1
                && lineNumber <= lines.size()
                && INLINE_IGNORE.matcher(lines.get(lineNumber - 1)).find();
    }

    private static boolean skipped(Path root, Path file) {
        for (Path part : root.relativize(file)) {
            if (SKIP.contains(part.toString())) {
                return true;
            }
        }
        return false;
    }

    static String text(Problem problem) {
        return problem.file() + ":" + problem.line() + " [" + problem.rule() + "] " + problem.message();
    }

    static String annotation(Problem problem) {
        return "::error file=" + escape(problem.file()).replace(":", "%3A").replace(",", "%2C")
                + ",line=" + problem.line() + ",title=" + problem.rule() + "::" + escape(problem.message());
    }

    private static String escape(String text) {
        return text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A");
    }
}
