package springcheck;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class FormatInLogRule implements Rule {
    private static final Pattern LOG_FORMAT = Pattern.compile("\\b(?:log|logger|LOG|LOGGER)\\.(?:trace|debug|info|warn|error)\\s*\\(\\s*String\\.format\\s*\\(");
    // Characters are matched too, so that '"' does not look like the start of a string.
    private static final Pattern TEXT = Pattern.compile("\"(?:\\\\.|[^\"\\\\])*+\"|'(?:\\\\.|[^'\\\\])++'");
    private static final Pattern COMMENT = Pattern.compile("//.*|/\\*.*?(?:\\*/|$)");

    @Override
    public String name() {
        return "format-in-log";
    }

    @Override
    public boolean checks(String file) {
        return file.endsWith(".java") && !file.contains("src/test/");
    }

    @Override
    public List<Problem> run(String file, List<String> lines) {
        List<Problem> problems = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (LOG_FORMAT.matcher(code(lines.get(i))).find()) {
                problems.add(new Problem(file, i + 1, name(),
                        "String.format inside a log call formats the message by hand. Use the logger's {} placeholders instead, so formatting only happens when the level is enabled."));
            }
        }
        return problems;
    }

    /** The line without strings and comments. */
    private static String code(String line) {
        if (line.trim().startsWith("*")) {
            return ""; // inside a block comment
        }
        String withoutText = TEXT.matcher(line).replaceAll("\"\"");
        return COMMENT.matcher(withoutText).replaceAll("");
    }
}
