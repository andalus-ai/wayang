package tech.kayys.wayang.generator.planner;

import java.util.ArrayList;
import java.util.List;

/** Strict SemVer range evaluator for exact, wildcard, caret, tilde and comparator clauses. */
final class TemplatePackVersionRange {
    private TemplatePackVersionRange() { }

    static boolean matches(String range, String version) {
        SemanticVersion candidate = SemanticVersion.parse(version);
        boolean matched = false;
        for (String alternative : range.split("\\\\|\\\\|", -1)) {
            String expression = alternative.trim();
            // Parse every alternative even after an earlier match. Otherwise malformed
            // trailing clauses (for example "1.0.0 ||") are silently accepted.
            boolean expressionMatches = matchesConjunction(expression, candidate);
            boolean prereleaseAllowed = !candidate.hasPrerelease()
                    || permitsPrerelease(expression, candidate);
            matched |= expressionMatches && prereleaseAllowed;
        }
        return matched;
    }
    private static boolean permitsPrerelease(String expression, SemanticVersion candidate) {
        if (expression.equals("*") || expression.equalsIgnoreCase("x")) return false;
        if (expression.startsWith("^") || expression.startsWith("~")) {
            SemanticVersion lower = SemanticVersion.parse(expression.substring(1));
            return lower.hasPrerelease() && lower.sameCore(candidate);
        }
        for (String clause : expression.split("\\s+")) {
            String version = clause.replaceFirst("^(>=|<=|>|<|=)", "");
            if (!version.isBlank() && version.matches("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)-[0-9A-Za-z.-]+(\\+[0-9A-Za-z.-]+)?")) {
                SemanticVersion bound = SemanticVersion.parse(version);
                if (bound.sameCore(candidate)) return true;
            }
        }
        return false;
    }

    private static boolean matchesConjunction(String expression, SemanticVersion candidate) {
        if (expression.equals("*") || expression.equalsIgnoreCase("x")) return candidate != null;
        if (expression.isBlank()) throw new IllegalArgumentException("Empty semantic-version range alternative");
        if (expression.startsWith("^") || expression.startsWith("~")) {
            char operator = expression.charAt(0);
            SemanticVersion lower = SemanticVersion.parse(expression.substring(1));
            SemanticVersion upper;
            if (operator == '~') {
                upper = SemanticVersion.parse(lower.major() + "." + (lower.minor() + 1) + ".0");
            } else if (lower.major() > 0) {
                upper = SemanticVersion.parse((lower.major() + 1) + ".0.0");
            } else if (lower.minor() > 0) {
                upper = SemanticVersion.parse("0." + (lower.minor() + 1) + ".0");
            } else {
                upper = SemanticVersion.parse("0.0." + (lower.patch() + 1));
            }
            return candidate.compareTo(lower) >= 0 && candidate.compareTo(upper) < 0;
        }

        String[] clauses = expression.split("\\s+");
        List<String> normalized = new ArrayList<>();
        for (String clause : clauses) if (!clause.isBlank()) normalized.add(clause);
        if (normalized.size() == 1 && normalized.get(0).matches("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(-[0-9A-Za-z.-]+)?(\\+[0-9A-Za-z.-]+)?")) {
            return candidate.compareTo(SemanticVersion.parse(normalized.get(0))) == 0;
        }
        if (normalized.isEmpty()) throw new IllegalArgumentException("Empty semantic-version range");
        for (String clause : normalized) {
            String operator;
            if (clause.startsWith(">=") || clause.startsWith("<=")) operator = clause.substring(0, 2);
            else if (clause.startsWith(">") || clause.startsWith("<") || clause.startsWith("=")) operator = clause.substring(0, 1);
            else throw new IllegalArgumentException("Unsupported semantic-version range clause: " + clause);
            SemanticVersion bound = SemanticVersion.parse(clause.substring(operator.length()));
            int comparison = candidate.compareTo(bound);
            boolean accepted = switch (operator) {
                case ">=" -> comparison >= 0;
                case "<=" -> comparison <= 0;
                case ">" -> comparison > 0;
                case "<" -> comparison < 0;
                case "=" -> comparison == 0;
                default -> false;
            };
            if (!accepted) return false;
        }
        return true;
    }
}
