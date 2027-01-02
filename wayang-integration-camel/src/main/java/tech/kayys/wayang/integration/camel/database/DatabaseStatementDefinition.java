package tech.kayys.wayang.integration.camel.database;

import java.sql.JDBCType;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import tech.kayys.wayang.integration.ir.DatabaseEndpointConfiguration;

/**
 * Administrator-owned SQL definition. SQL is never stored in Integration IR and is
 * executed only as a JDBC PreparedStatement with the declared positional parameters.
 */
public record DatabaseStatementDefinition(String statementId,
        DatabaseEndpointConfiguration.Operation operation, String sql,
        List<Parameter> parameters) {
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    private static final Pattern PARAMETER = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");

    public DatabaseStatementDefinition {
        if (statementId == null || !ID.matcher(statementId).matches()) {
            throw new IllegalArgumentException("statementId must be a logical identifier");
        }
        Objects.requireNonNull(operation, "operation");
        if (sql == null || sql.isBlank() || sql.length() > 65_536) {
            throw new IllegalArgumentException("SQL must contain between 1 and 65536 characters");
        }
        parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        Set<String> names = new HashSet<>();
        for (Parameter parameter : parameters) {
            Objects.requireNonNull(parameter, "parameter");
            if (!names.add(parameter.name())) throw new IllegalArgumentException("Duplicate SQL parameter name");
        }
        SqlShape shape = inspectSql(sql);
        if (shape.placeholders() != parameters.size()) {
            throw new IllegalArgumentException("SQL positional placeholder count does not match parameter metadata");
        }
        if (operation == DatabaseEndpointConfiguration.Operation.SELECT && !shape.firstKeyword().equals("SELECT")) {
            throw new IllegalArgumentException("SELECT statements must begin with SELECT; data-modifying CTEs are not accepted");
        }
        if (operation == DatabaseEndpointConfiguration.Operation.EXECUTE
                && !Set.of("INSERT", "UPDATE", "DELETE", "MERGE").contains(shape.firstKeyword())) {
            throw new IllegalArgumentException("EXECUTE supports only INSERT, UPDATE, DELETE or MERGE statements");
        }
        if (shape.multipleStatements()) throw new IllegalArgumentException("Multiple SQL statements are not permitted");
    }

    public record Parameter(String name, JDBCType type, boolean required, boolean nullable) {
        public Parameter {
            if (name == null || !PARAMETER.matcher(name).matches()) {
                throw new IllegalArgumentException("SQL parameter name is invalid");
            }
            Objects.requireNonNull(type, "type");
            if (required && nullable) {
                // Required and nullable is meaningful: the caller must supply the key, whose value may be null.
            }
        }
    }

    private record SqlShape(String firstKeyword, int placeholders, boolean multipleStatements) { }

    /**
     * Count JDBC placeholders outside SQL strings, quoted identifiers and comments.
     * Semicolons outside those regions are rejected to prevent statement chaining.
     */
    private static SqlShape inspectSql(String sql) {
        int placeholders = 0;
        boolean single = false, quoted = false, lineComment = false, blockComment = false;
        StringBuilder first = new StringBuilder();
        boolean keywordStarted = false;
        boolean multiple = false;
        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            char next = i + 1 < sql.length() ? sql.charAt(i + 1) : '\0';
            if (lineComment) {
                if (c == '\n' || c == '\r') lineComment = false;
                continue;
            }
            if (blockComment) {
                if (c == '*' && next == '/') { blockComment = false; i++; }
                continue;
            }
            if (!single && !quoted && c == '-' && next == '-') { lineComment = true; i++; continue; }
            if (!single && !quoted && c == '/' && next == '*') { blockComment = true; i++; continue; }
            if (single) {
                if (c == '\\' && i + 1 < sql.length()) { i++; continue; }
                if (c == '\'' && next == '\'') { i++; continue; }
                if (c == '\'') single = false;
                continue;
            }
            if (quoted) {
                if (c == '"' && next == '"') { i++; continue; }
                if (c == '"') quoted = false;
                continue;
            }
            if (c == '\'') { single = true; continue; }
            if (c == '"') { quoted = true; continue; }
            if (c == ';') { multiple = true; continue; }
            if (c == '
            if (!keywordStarted && Character.isLetter(c)) {
                first.append(Character.toUpperCase(c));
            } else if (!keywordStarted && first.length() > 0 && !Character.isLetter(c)) {
                keywordStarted = true;
            }
        }
        if (single || quoted || blockComment) throw new IllegalArgumentException("SQL contains an unterminated quote or comment");
        if (multiple) throw new IllegalArgumentException("SQL statement separators are not permitted");
        if (first.length() == 0) throw new IllegalArgumentException("SQL statement has no leading keyword");
        return new SqlShape(first.toString(), placeholders, false);
    }
}
 || c == '`') throw new IllegalArgumentException("Dollar-quoted SQL and backtick identifiers are not supported by the statement catalog");
            if (c == '?') { placeholders++; continue; }
            if (!keywordStarted && Character.isLetter(c)) {
                first.append(Character.toUpperCase(c));
            } else if (!keywordStarted && first.length() > 0 && !Character.isLetter(c)) {
                keywordStarted = true;
            }
        }
        if (single || quoted || blockComment) throw new IllegalArgumentException("SQL contains an unterminated quote or comment");
        if (multiple) throw new IllegalArgumentException("SQL statement separators are not permitted");
        if (first.length() == 0) throw new IllegalArgumentException("SQL statement has no leading keyword");
        return new SqlShape(first.toString(), placeholders, false);
    }
}
