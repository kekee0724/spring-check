package springcheck;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class QueryWithoutModifyingRule implements Rule {
    private static final Pattern JPA_IMPORT = Pattern.compile("^\\s*import\\s+org\\.springframework\\.data\\.jpa\\.");
    private static final Pattern QUERY_ANNOTATION = Pattern.compile("@Query\\s*\\(");
    private static final Pattern MODIFYING_ANNOTATION = Pattern.compile("@Modifying\\b");
    private static final Pattern DATA_CHANGE = Pattern.compile("(?is)^\\s*(?:UPDATE|DELETE|INSERT)\\b");
    private static final Pattern RETURNING_CLAUSE = Pattern.compile("(?i)\\bRETURNING\\b");
    private static final Pattern VALUE_PARAM = Pattern.compile("\\bvalue\\s*=");
    private static final Pattern STRING_LITERAL = Pattern.compile(
            "\"\"\"(.*?)\"\"\"|\"((?:\\\\.|[^\"\\\\])*)\"",
            Pattern.DOTALL);
    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);

    @Override
    public String name() {
        return "query-without-modifying";
    }

    @Override
    public boolean checks(String file) {
        return file.endsWith(".java") && !file.contains("src/test/");
    }

    @Override
    public List<Problem> run(String file, List<String> lines) {
        if (!importsSpringDataJpa(lines)) {
            return List.of();
        }

        List<Problem> problems = new ArrayList<>();
        String full = String.join("\n", lines);
        int i = 0;
        while (i < lines.size()) {
            String stripped = stripLineComment(lines.get(i));
            Matcher matcher = QUERY_ANNOTATION.matcher(stripped);
            if (!matcher.find()) {
                i++;
                continue;
            }

            int openParenOffset = lineOffset(lines, i) + matcher.end() - 1;
            int closeParenOffset = findMatchingParen(full, openParenOffset);
            if (closeParenOffset < 0) {
                i++;
                continue;
            }

            int endLine = offsetToLine(full, closeParenOffset);
            String args = full.substring(openParenOffset + 1, closeParenOffset);
            String queryText = extractQueryText(args);

            if (queryText != null && isModifyingWithoutReturning(queryText)
                    && !hasModifyingAnnotation(lines, i, matcher.start(), endLine)) {
                problems.add(new Problem(file, i + 1, name(),
                        "@Query changes data without @Modifying, so it will fail when called. "
                                + "Add @Modifying to this repository method."));
            }

            i = endLine + 1;
        }
        return problems;
    }

    private static boolean importsSpringDataJpa(List<String> lines) {
        for (String line : lines) {
            if (JPA_IMPORT.matcher(line).find()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isModifyingWithoutReturning(String queryText) {
        String withoutComments = BLOCK_COMMENT.matcher(queryText).replaceAll(" ");
        return DATA_CHANGE.matcher(withoutComments).find()
                && !RETURNING_CLAUSE.matcher(withoutComments).find();
    }

    private static String extractQueryText(String args) {
        String target = args;
        int start = skipWhitespace(args, 0);
        if (start >= args.length() || args.charAt(start) != '"') {
            Matcher valueMatcher = VALUE_PARAM.matcher(args);
            if (valueMatcher.find()) {
                target = args.substring(valueMatcher.end());
            }
        }

        // Read the leading string literal (and any '+' concatenated string literals).
        StringBuilder sb = new StringBuilder();
        int pos = skipWhitespace(target, 0);
        boolean found = false;
        while (pos < target.length()) {
            Matcher m = STRING_LITERAL.matcher(target);
            m.region(pos, target.length());
            if (!m.lookingAt()) {
                break;
            }
            found = true;
            String textBlock = m.group(1);
            String regular = m.group(2);
            sb.append(textBlock != null ? textBlock : regular);
            pos = skipWhitespace(target, m.end());
            if (pos < target.length() && target.charAt(pos) == '+') {
                pos = skipWhitespace(target, pos + 1);
            } else {
                break;
            }
        }
        return found ? sb.toString() : null;
    }

    private static int skipWhitespace(String s, int pos) {
        while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) {
            pos++;
        }
        return pos;
    }

    private static boolean hasModifyingAnnotation(
            List<String> lines, int startLine, int queryStartCol, int endLine) {
        // Check the @Query line itself, stopping before any statement boundary preceding @Query.
        String firstLine = stripLineComment(lines.get(startLine));
        int boundary = lastStatementBoundary(firstLine, queryStartCol);
        String firstLineScope = boundary >= 0 ? firstLine.substring(boundary + 1) : firstLine;
        if (MODIFYING_ANNOTATION.matcher(firstLineScope).find()) {
            return true;
        }
        for (int line = startLine + 1; line <= endLine; line++) {
            if (MODIFYING_ANNOTATION.matcher(stripLineComment(lines.get(line))).find()) {
                return true;
            }
        }

        // Scan upward over adjacent annotations belonging to the same method,
        // unless a previous method/block ended on this line before @Query.
        if (boundary < 0) {
            int parenDepth = 0;
            for (int line = startLine - 1; line >= 0; line--) {
                String trimmed = stripLineComment(lines.get(line)).trim();
                if (trimmed.isEmpty() || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                    continue;
                }
                if (trimmed.endsWith(";") || trimmed.endsWith("{") || trimmed.endsWith("}")) {
                    break;
                }
                if (MODIFYING_ANNOTATION.matcher(trimmed).find()) {
                    return true;
                }
                // Track parentheses when walking backwards across multi-line annotations.
                for (int c = trimmed.length() - 1; c >= 0; c--) {
                    char ch = trimmed.charAt(c);
                    if (ch == ')') {
                        parenDepth++;
                    } else if (ch == '(') {
                        parenDepth--;
                    }
                }
                if (parenDepth > 0) {
                    continue;
                }
                if (!trimmed.startsWith("@")) {
                    break;
                }
            }
        }

        // Scan downward over adjacent annotations between @Query and the method declaration.
        int parenDepth = 0;
        for (int line = endLine + 1; line < lines.size(); line++) {
            String trimmed = stripLineComment(lines.get(line)).trim();
            if (trimmed.isEmpty() || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                continue;
            }
            if (MODIFYING_ANNOTATION.matcher(trimmed).find()) {
                return true;
            }
            if (parenDepth == 0 && !trimmed.startsWith("@")) {
                break;
            }
            for (int c = 0; c < trimmed.length(); c++) {
                char ch = trimmed.charAt(c);
                if (ch == '(') {
                    parenDepth++;
                } else if (ch == ')') {
                    parenDepth--;
                }
            }
        }

        return false;
    }

    private static int lastStatementBoundary(String line, int beforeIndex) {
        int last = -1;
        boolean inString = false;
        for (int i = 0; i < beforeIndex && i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '\\' && inString) {
                i++;
                continue;
            }
            if (ch == '"') {
                inString = !inString;
            } else if (!inString && (ch == ';' || ch == '{' || ch == '}')) {
                last = i;
            }
        }
        return last;
    }

    private static String stripLineComment(String line) {
        if (line.trim().startsWith("*")) {
            return "";
        }
        boolean inString = false;
        for (int i = 0; i < line.length() - 1; i++) {
            char ch = line.charAt(i);
            if (ch == '\\' && inString) {
                i++;
                continue;
            }
            if (ch == '"') {
                inString = !inString;
            } else if (!inString && ch == '/' && line.charAt(i + 1) == '/') {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static int findMatchingParen(String text, int openOffset) {
        int depth = 0;
        int i = openOffset;
        while (i < text.length()) {
            if (text.startsWith("\"\"\"", i)) {
                int end = text.indexOf("\"\"\"", i + 3);
                if (end < 0) {
                    return -1;
                }
                i = end + 3;
                continue;
            }
            char ch = text.charAt(i);
            if (ch == '"') {
                i++;
                while (i < text.length()) {
                    char sc = text.charAt(i);
                    if (sc == '\\') {
                        i += 2;
                        continue;
                    }
                    i++;
                    if (sc == '"') {
                        break;
                    }
                }
                continue;
            }
            if (ch == '(') {
                depth++;
            } else if (ch == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
            i++;
        }
        return -1;
    }

    private static int lineOffset(List<String> lines, int lineIndex) {
        int offset = 0;
        for (int i = 0; i < lineIndex; i++) {
            offset += lines.get(i).length() + 1;
        }
        return offset;
    }

    private static int offsetToLine(String text, int offset) {
        int line = 0;
        for (int i = 0; i < offset && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
