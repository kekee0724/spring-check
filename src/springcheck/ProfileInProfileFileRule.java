package springcheck;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ProfileInProfileFileRule implements Rule {
    private static final Pattern PROFILE_FILE = Pattern.compile("application-.+\\.(?:properties|ya?ml)");
    private static final Pattern PROPERTY = Pattern.compile("^\\s*spring\\.profiles\\.active(?:\\s*[=:].*|\\s+.*)?$");
    private static final Pattern YAML_KEY = Pattern.compile("^( *)(?:\"([^\"]+)\"|'([^']+)'|([^:#][^:]*?))\\s*:\\s*(.*)$");

    private record Level(int indent, String key) {}

    @Override
    public String name() {
        return "profile-in-profile-file";
    }

    @Override
    public boolean checks(String file) {
        return PROFILE_FILE.matcher(file.substring(file.lastIndexOf('/') + 1)).matches();
    }

    @Override
    public List<Problem> run(String file, List<String> lines) {
        if (!checks(file)) {
            return List.of();
        }
        List<Problem> problems = new ArrayList<>();
        if (file.endsWith(".properties")) {
            for (int i = 0; i < lines.size(); i++) {
                if (PROPERTY.matcher(lines.get(i)).matches()) {
                    problems.add(problem(file, i + 1));
                }
            }
            return problems;
        }

        List<Level> parents = new ArrayList<>();
        int scalarIndent = -1;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String text = line.strip();
            if (text.isEmpty() || text.startsWith("#")) {
                continue;
            }
            int indent = line.length() - line.stripLeading().length();
            if (scalarIndent >= 0) {
                if (indent > scalarIndent) {
                    continue;
                }
                scalarIndent = -1;
            }
            if (indent == 0 && (text.matches("---(?:\\s+#.*)?") || text.matches("\\.\\.\\.(?:\\s+#.*)?"))) {
                parents.clear();
                continue;
            }
            while (!parents.isEmpty() && parents.get(parents.size() - 1).indent() >= indent) {
                parents.remove(parents.size() - 1);
            }

            Matcher mapping = YAML_KEY.matcher(line);
            if (!mapping.matches()) {
                continue;
            }
            String key = mapping.group(2) != null ? mapping.group(2)
                    : mapping.group(3) != null ? mapping.group(3) : mapping.group(4).strip();
            String path = String.join(".", parents.stream().map(Level::key).toList());
            if ((path.isEmpty() ? key : path + "." + key).equals("spring.profiles.active")) {
                problems.add(problem(file, i + 1));
            }
            String value = mapping.group(5).strip();
            if (value.isEmpty() || value.startsWith("#")) {
                parents.add(new Level(indent, key));
            } else if (value.startsWith("|") || value.startsWith(">")) {
                scalarIndent = indent;
            }
        }
        return problems;
    }

    private Problem problem(String file, int line) {
        return new Problem(file, line, name(),
                "Spring Boot cannot activate profiles from a profile-specific file. Move spring.profiles.active to application.properties or application.yml.");
    }
}
