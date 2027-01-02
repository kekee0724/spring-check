package springcheck;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class ErrorMessageRule implements Rule {
    private static final Pattern PROPERTY = setting("(?:server|spring\\.web)\\.error\\.include-?message");
    private static final Pattern YAML = setting("(?:(?:(?:server|spring\\.web)\\.)?error\\.)?include-?message");

    @Override
    public String name() {
        return "error-message";
    }

    @Override
    public boolean checks(String file) {
        String name = file.substring(file.lastIndexOf('/') + 1);
        boolean settings = name.startsWith("application") || name.startsWith("bootstrap");
        return settings && (name.endsWith(".properties") || isYaml(name)) && !file.contains("src/test/");
    }

    @Override
    public List<Problem> run(String file, List<String> lines) {
        // In YAML the setting is usually nested, so its own line has only the last part of the name.
        Pattern setting = isYaml(file) ? YAML : PROPERTY;
        List<Problem> problems = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (setting.matcher(lines.get(i)).matches()) {
                problems.add(new Problem(file, i + 1, name(),
                        "This sends the exception message to every client, which can leak internal details. Use never, or on_param while debugging."));
            }
        }
        return problems;
    }

    private static boolean isYaml(String file) {
        return file.endsWith(".yml") || file.endsWith(".yaml");
    }

    private static Pattern setting(String name) {
        return Pattern.compile("^\\s*" + name + "\\s*[=:]\\s*([\"']?)always\\1\\s*(?:#.*)?$", Pattern.CASE_INSENSITIVE);
    }
}
