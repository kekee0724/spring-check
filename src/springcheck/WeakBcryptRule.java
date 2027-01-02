package springcheck;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class WeakBcryptRule implements Rule {
    private static final Pattern BCRYPT_STRENGTH = Pattern.compile(
            "\\bnew\\s+(?:[\\w.]+\\.)?BCryptPasswordEncoder\\s*\\(\\s*(?:[^,)]*,\\s*)?(-?[0-9]+)\\s*(?:,|\\))"
    );

    private static final Pattern TEXT = Pattern.compile("\"[^\"\\\\]*(?:\\\\.[^\"\\\\]*)*\"|'(?:\\\\.|[^'\\\\])+'");
    private static final Pattern COMMENT = Pattern.compile("//.*|/\\*.*?(?:\\*/|$)");

    @Override
    public String name() {
        return "weak-bcrypt";
    }

    @Override
    public boolean checks(String file) {
        return file.endsWith(".java") && !file.contains("src/test/");
    }

    @Override
    public List<Problem> run(String file, List<String> lines) {
        List<Problem> problems = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher matcher = BCRYPT_STRENGTH.matcher(code(lines.get(i)));
            while (matcher.find()) {
                int strength = Integer.parseInt(matcher.group(1));
                if (strength >= 0 && strength < 10) {
                    problems.add(new Problem(file, i + 1, name(),
                            "BCrypt strength " + strength + " is below the default of 10. Use at least 10 so password hashes are harder to guess."));
                }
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
