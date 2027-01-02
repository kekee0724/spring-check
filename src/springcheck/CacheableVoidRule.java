package springcheck;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class CacheableVoidRule implements Rule {
    private static final Pattern ANNOTATION = Pattern.compile(
            "^@Cacheable(?:\\s*\\([^)]*\\))?(?:\\s+|$).*");
    private static final Pattern VOID_METHOD = Pattern.compile(
            "^(?:@\\w+(?:\\([^)]*\\))?\\s+)*"
                    + "(?:(?:public|private|protected|static|final|synchronized|abstract)\\s+)*"
                    + "void\\s+\\w+\\s*\\(.*$");

    @Override
    public String name() {
        return "cacheable-void";
    }

    @Override
    public boolean checks(String file) {
        return file.endsWith(".java") && !file.contains("src/test/");
    }

    @Override
    public List<Problem> run(String file, List<String> lines) {
        List<Problem> problems = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (ANNOTATION.matcher(line).matches()
                    && VOID_METHOD.matcher(declaration(lines, i)).matches()) {
                problems.add(new Problem(file, i + 1, name(),
                        "@Cacheable is on a void method, so there is no result to cache. "
                                + "Spring stores null and then skips the method for the same arguments. "
                                + "Remove @Cacheable, or return a value."));
            }
        }
        return problems;
    }

    private static String declaration(List<String> lines, int start) {
        String rest = lines.get(start).trim()
                .replaceFirst("^@Cacheable(?:\\s*\\([^)]*\\))?", "").trim();
        int next = start + 1;
        while (next < lines.size() && (rest.isEmpty() || rest.matches("@\\w+(?:\\([^)]*\\))?"))) {
            rest = lines.get(next).trim();
            next++;
        }
        return rest;
    }
}
