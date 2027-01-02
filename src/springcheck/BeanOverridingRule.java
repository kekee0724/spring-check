package springcheck;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class BeanOverridingRule implements Rule {
    private static final String KEY = "spring.main.allow-bean-definition-overriding";
    private static final Pattern PROPERTY = Pattern.compile(
            Pattern.quote(KEY) + "(?:\\s*[=:]\\s*|\\s+)true\\s*",
            Pattern.CASE_INSENSITIVE);

    @Override
    public String name() {
        return "bean-overriding";
    }

    @Override
    public boolean checks(String file) {
        String name = file.substring(file.lastIndexOf('/') + 1);
        boolean settings = name.startsWith("application") || name.startsWith("bootstrap");
        return settings && name.endsWith(".properties") && !file.contains("src/test/");
    }

    @Override
    public List<Problem> run(String file, List<String> lines) {
        List<Problem> problems = new ArrayList<>();
        boolean continued = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).stripLeading();
            if (!continued && (line.startsWith("#") || line.startsWith("!"))) {
                continue;
            }
            if (!continued && PROPERTY.matcher(line).matches()) {
                problems.add(new Problem(file, i + 1, name(),
                        "Bean overriding can hide duplicate bean names. Remove " + KEY
                                + " and resolve any name conflicts."));
            }
            // An odd number of trailing backslashes continues this value on the next line.
            int end = line.length();
            while (end > 0 && line.charAt(end - 1) == '\\') {
                end--;
            }
            continued = (line.length() - end) % 2 == 1;
        }
        return problems;
    }
}
