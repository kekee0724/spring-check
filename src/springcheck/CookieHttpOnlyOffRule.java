package springcheck;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class CookieHttpOnlyOffRule implements Rule {
    private static final Pattern PROPERTY = setting(
            "server\\.servlet\\.session\\.cookie\\.http-?only");
    private static final Pattern YAML = setting(
            "(?:(?:(?:(?:server\\.)?servlet\\.)?session\\.)?cookie\\.)?http-?only");

    @Override
    public String name() {
        return "cookie-http-only-off";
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
                        "With http-only off, JavaScript on the page can read the session cookie, so an XSS bug lets an attacker steal the session. Remove the setting or set it to true."));
            }
        }
        return problems;
    }

    private static boolean isYaml(String file) {
        return file.endsWith(".yml") || file.endsWith(".yaml");
    }

    private static Pattern setting(String name) {
        return Pattern.compile("^\\s*" + name + "\\s*[=:]\\s*([\"']?)false\\1\\s*(?:#.*)?$",
                Pattern.CASE_INSENSITIVE);
    }
}
