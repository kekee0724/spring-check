package springcheck;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class CachedThreadPoolRule implements Rule {
    private static final Pattern CACHED_POOL = Pattern.compile(
            "(?<![\\w$.])(?:java\\.util\\.concurrent\\.)?Executors\\s*\\.\\s*newCachedThreadPool\\s*\\(");

    @Override
    public String name() {
        return "cached-thread-pool";
    }

    @Override
    public boolean checks(String file) {
        return file.endsWith(".java") && !file.contains("src/test/");
    }

    @Override
    public List<Problem> run(String file, List<String> lines) {
        List<Problem> problems = new ArrayList<>();
        State state = new State();
        for (int i = 0; i < lines.size(); i++) {
            if (CACHED_POOL.matcher(code(lines.get(i), state)).find()) {
                problems.add(new Problem(file, i + 1, name(),
                        "A cached thread pool can create an unbounded number of threads. "
                                + "Use Executors.newFixedThreadPool or a ThreadPoolTaskExecutor with a maximum size instead."));
            }
        }
        return problems;
    }

    /** The line without strings, character literals, and comments. */
    private static String code(String line, State state) {
        StringBuilder code = new StringBuilder(line.length());
        int i = 0;
        while (i < line.length()) {
            if (state.comment) {
                int end = line.indexOf("*/", i);
                if (end < 0) {
                    break;
                }
                state.comment = false;
                i = end + 2;
                code.append(' ');
            } else if (line.startsWith("//", i)) {
                break;
            } else if (line.startsWith("/*", i)) {
                state.comment = true;
                i += 2;
            } else if (line.charAt(i) == '"' || line.charAt(i) == '\'') {
                char quote = line.charAt(i);
                i++;
                while (i < line.length()) {
                    if (line.charAt(i) == '\\') {
                        i += 2;
                    } else if (line.charAt(i) == quote) {
                        i++;
                        break;
                    } else {
                        i++;
                    }
                }
                code.append("\"\"");
            } else {
                code.append(line.charAt(i));
                i++;
            }
        }
        return code.toString();
    }

    /** Tracks block comments that continue onto the next line. */
    private static class State {
        boolean comment;
    }
}
