package springcheck;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PlainHttpUrlRule implements Rule {

    private static final Pattern HTTP_URL = Pattern.compile(
            "\\bhttp://(\\[[^\\]]+\\]|[^/:?#\\s\"'<>]+)([^\\s\"'<>]*)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Set<String> EXCLUDED_HOSTS = Set.of(
            "localhost",
            "127.0.0.1",
            "0.0.0.0",
            "[::1]",
            "www.w3.org",
            "xml.org",
            "schemas.xmlsoap.org",
            "schema.org"
    );

    // Names of XML features, namespaces and schemas, which are never requested as a page
    private static final Pattern NAME_PATH = Pattern.compile("/(xml|ns|schemas?)/|\\.(dtd|xsd)$|#$");

    // A value for the API docs, such as @Schema(example = "http://...")
    private static final Pattern EXAMPLE = Pattern.compile("\\bexample\\s*=\\s*$");

    @Override
    public String name() {
        return "plain-http-url";
    }

    @Override
    public boolean checks(String file) {
        return file.endsWith(".java") && !file.contains("src/test/");
    }

    @Override
    public List<Problem> run(String file, List<String> lines) {
        List<Problem> problems = new ArrayList<>();

        boolean inBlockComment = false;
        boolean inString = false;
        boolean inChar = false;
        boolean inTextBlock = false;

        StringBuilder literal = new StringBuilder();
        int literalLine = 0;
        boolean example = false;

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);

            for (int j = 0; j < line.length(); j++) {
                char c = line.charAt(j);
                char next = j + 1 < line.length()
                        ? line.charAt(j + 1) : '\0';

                // Inside a Java text block
                if (inTextBlock) {
                    if (c == '\\' && j + 1 < line.length()) {
                        literal.append(c).append(next);
                        j++;
                    } else if (c == '"' && j + 2 < line.length()
                            && line.charAt(j + 1) == '"'
                            && line.charAt(j + 2) == '"') {

                        checkLiteral(file, literalLine,
                                literal.toString(), example, problems);

                        literal.setLength(0);
                        inTextBlock = false;
                        j += 2;
                    } else {
                        literal.append(c);
                    }
                    continue;
                }

                // Inside a multiline comment
                if (inBlockComment) {
                    if (c == '*' && next == '/') {
                        inBlockComment = false;
                        j++;
                    }
                    continue;
                }
                // Inside a normal string or character literal
                if (inString || inChar) {
                    if (c == '\\' && j + 1 < line.length()) {
                        if (inString) {
                            literal.append(c).append(next);
                        }
                        j++;
                    } else if (inString && c == '"') {
                        checkLiteral(file, literalLine,
                                literal.toString(), example, problems);

                        literal.setLength(0);
                        inString = false;
                    } else if (inChar && c == '\'') {
                        inChar = false;
                    } else if (inString) {
                        literal.append(c);
                    }
                    continue;
                }

                // Ignore single-line comments
                if (c == '/' && next == '/') {
                    break;
                }
                // Start multiline comment
                if (c == '/' && next == '*') {
                    inBlockComment = true;
                    j++;
                    continue;
                }
                // Start Java text block
                if (c == '"' && j + 2 < line.length()
                        && line.charAt(j + 1) == '"'
                        && line.charAt(j + 2) == '"') {

                    inTextBlock = true;
                    literalLine = i + 1;
                    example = EXAMPLE.matcher(line.substring(0, j)).find();
                    literal.setLength(0);
                    j += 2;
                    continue;
                }

                // Start normal string
                if (c == '"') {
                    inString = true;
                    literalLine = i + 1;
                    example = EXAMPLE.matcher(line.substring(0, j)).find();
                    literal.setLength(0);
                } else if (c == '\'') {
                    inChar = true;
                }
            }

            // Preserve line boundaries inside text blocks
            if (inTextBlock) {
                literal.append('\n');
            }

            // Ordinary Java strings cannot span physical lines
            if (inString) {
                inString = false;
                literal.setLength(0);
            }
        }

        // Handle a text block that reaches the end of the file
        if (inTextBlock) {
            checkLiteral(file, literalLine, literal.toString(), example, problems);
        }
        return problems;
    }

    private static void checkLiteral(
            String file,
            int startLine,
            String value,
            boolean example,
            List<Problem> problems) {

        // A URL inside a longer text, such as a license, is not an address that the code calls
        if (example || !value.strip().toLowerCase(Locale.ROOT).startsWith("http://")) {
            return;
        }

        Matcher matcher = HTTP_URL.matcher(value);

        while (matcher.find()) {
            String host = matcher.group(1).toLowerCase(Locale.ROOT);

            if (isExcludedHost(host) || NAME_PATH.matcher(matcher.group(2)).find()) {
                continue;
            }

            int line = startLine;

            for (int i = 0; i < matcher.start(); i++) {
                if (value.charAt(i) == '\n') {
                    line++;
                }
            }
            problems.add(new Problem(
                    file,
                    line,
                    "plain-http-url",
                    "External HTTP URL found. Use HTTPS instead: http://" + host
            ));
        }
    }

    private static boolean isExcludedHost(String host) {
        String normalizedHost = host.toLowerCase(Locale.ROOT);

        return normalizedHost.contains("%")
                || normalizedHost.contains("$")
                || !normalizedHost.contains(".")
                || normalizedHost.startsWith("schemas.")
                || EXCLUDED_HOSTS.contains(normalizedHost);
    }
}
