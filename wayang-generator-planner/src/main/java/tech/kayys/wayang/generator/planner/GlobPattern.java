package tech.kayys.wayang.generator.planner;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Small platform-independent glob subset for manifest output allowlists. */
final class GlobPattern {
    private final Pattern regex;

    private GlobPattern(Pattern regex) {
        this.regex = regex;
    }

    static GlobPattern compile(String glob) {
        return new GlobPattern(Pattern.compile("^" + toRegex(glob) + "$"));
    }

    boolean matches(String path) {
        return regex.matcher(path).matches();
    }

    private static String toRegex(String glob) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char ch = glob.charAt(i);
            switch (ch) {
                case '*' -> {
                    if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                        i++;
                        if (i + 1 < glob.length() && glob.charAt(i + 1) == '/') {
                            i++;
                            out.append("(?:.*/)?");
                        } else {
                            out.append(".*");
                        }
                    } else {
                        out.append("[^/]*");
                    }
                }
                case '?' -> out.append("[^/]");
                case '{' -> {
                    int close = glob.indexOf('}', i + 1);
                    if (close < 0) {
                        throw new IllegalArgumentException("Unclosed glob alternative: " + glob);
                    }
                    String body = glob.substring(i + 1, close);
                    String[] alternatives = body.split(",", -1);
                    if (alternatives.length < 2) {
                        throw new IllegalArgumentException("Glob braces require at least two alternatives: " + glob);
                    }
                    List<String> branches = new ArrayList<>();
                    for (String alternative : alternatives) {
                        if (alternative.isEmpty() || alternative.indexOf('{') >= 0) {
                            throw new IllegalArgumentException("Invalid nested or empty glob alternative: " + glob);
                        }
                        branches.add(toRegex(alternative));
                    }
                    out.append("(?:").append(String.join("|", branches)).append(")");
                    i = close;
                }
                case '}' -> throw new IllegalArgumentException("Unexpected closing glob brace: " + glob);
                default -> {
                    if ("\\.[]()^$+|".indexOf(ch) >= 0) {
                        out.append('\\');
                    }
                    out.append(ch);
                }
            }
        }
        return out.toString();
    }
}
