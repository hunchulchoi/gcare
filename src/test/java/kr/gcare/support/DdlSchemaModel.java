package kr.gcare.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal schema model built from Hibernate-style PostgreSQL DDL. It understands the statement
 * shapes used by the generated baseline and by later migrations: create table, alter table add or
 * drop column, alter column type/null, add or drop constraint, create or drop index. Test-scope only.
 */
public final class DdlSchemaModel {
    public final Map<String, Map<String, String>> tables = new TreeMap<>();
    public final Map<String, String> constraints = new TreeMap<>();
    public final Map<String, String> indexes = new TreeMap<>();

    private static final Pattern CREATE_TABLE = Pattern.compile("(?s)^create table (\\w+) \\((.*)\\)$");
    private static final Pattern ALTER = Pattern.compile("(?s)^alter table (?:if exists )?(\\w+) (.*)$");
    private static final Pattern INDEX = Pattern.compile("(?s)^create (unique )?index (\\w+) on (.*)$");

    public static DdlSchemaModel of(List<String> statements) {
        DdlSchemaModel model = new DdlSchemaModel();
        for (String statement : statements) model.apply(normalize(statement));
        return model;
    }

    public static List<String> split(String script) {
        List<String> out = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : script.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--")) continue;
            current.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                out.add(current.toString());
                current.setLength(0);
            }
        }
        if (current.toString().trim().length() > 0) out.add(current.toString());
        return out;
    }

    static String normalize(String statement) {
        String s = statement.trim();
        if (s.endsWith(";")) s = s.substring(0, s.length() - 1);
        return s.replaceAll("\\s+", " ").trim().toLowerCase();
    }

    private void apply(String s) {
        if (s.isEmpty()) return;
        Matcher m = CREATE_TABLE.matcher(s);
        if (m.matches()) {
            Map<String, String> columns = new TreeMap<>();
            for (String part : splitTopLevel(m.group(2))) {
                String p = part.trim();
                if (p.startsWith("primary key")) constraints.put(m.group(1) + ".pk", p);
                else if (p.startsWith("constraint ")) {
                    String[] tokens = p.split(" ", 3);
                    constraints.put(tokens[1], m.group(1) + " " + tokens[2]);
                } else {
                    String[] tokens = p.split(" ", 2);
                    columns.put(tokens[0], tokens.length > 1 ? tokens[1] : "");
                }
            }
            tables.put(m.group(1), columns);
            return;
        }
        m = INDEX.matcher(s);
        if (m.matches()) {
            indexes.put(m.group(2), (m.group(1) == null ? "" : "unique ") + m.group(3));
            return;
        }
        if (s.startsWith("drop index ")) {
            indexes.remove(s.replace("drop index if exists ", "").replace("drop index ", "").trim());
            return;
        }
        m = ALTER.matcher(s);
        if (m.matches()) {
            alter(m.group(1), m.group(2));
            return;
        }
        throw new IllegalArgumentException("Unsupported migration statement: " + s);
    }

    private void alter(String table, String action) {
        Map<String, String> columns = tables.get(table);
        if (columns == null) throw new IllegalArgumentException("Unknown table in alter: " + table);
        if (action.startsWith("add constraint ")) {
            String[] tokens = action.split(" ", 4);
            constraints.put(tokens[2], table + " " + tokens[3]);
        } else if (action.startsWith("drop constraint ")) {
            constraints.remove(action.replace("drop constraint if exists ", "").replace("drop constraint ", "").trim());
        } else if (action.startsWith("add column ")) {
            String[] tokens = action.substring("add column ".length()).split(" ", 2);
            columns.put(tokens[0], tokens.length > 1 ? tokens[1] : "");
        } else if (action.startsWith("drop column ")) {
            columns.remove(action.replace("drop column if exists ", "").replace("drop column ", "").trim());
        } else if (action.startsWith("alter column ")) {
            String[] tokens = action.substring("alter column ".length()).split(" ", 2);
            String definition = columns.get(tokens[0]);
            if (definition == null) throw new IllegalArgumentException("Unknown column " + table + "." + tokens[0]);
            String change = tokens[1];
            if (change.startsWith("type ")) {
                boolean notNull = definition.endsWith(" not null");
                columns.put(tokens[0], change.substring(5).trim() + (notNull ? " not null" : ""));
            } else if (change.equals("set not null")) {
                if (!definition.endsWith(" not null")) columns.put(tokens[0], definition + " not null");
            } else if (change.equals("drop not null")) {
                columns.put(tokens[0], definition.replaceAll(" not null$", ""));
            } else {
                throw new IllegalArgumentException("Unsupported alter column: " + action);
            }
        } else {
            throw new IllegalArgumentException("Unsupported alter table action: " + action);
        }
    }

    private static List<String> splitTopLevel(String body) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        StringBuilder current = new StringBuilder();
        for (char c : body.toCharArray()) {
            if (c == '(') depth++;
            if (c == ')') depth--;
            if (c == ',' && depth == 0) {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        if (current.toString().trim().length() > 0) parts.add(current.toString());
        return parts;
    }
}
