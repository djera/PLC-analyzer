package djera.session.manager;

import java.util.*;
import djera.analyzer.models.DBValue;
import djera.analyzer.models.DataBlock;

/** Exact DB/member and global-tag lookup; names never manufacture PLC memory identities. */
public final class SignalNameResolver {
    private SignalNameResolver() { }

    public static DBValue resolve(Session session, String name) {
        List<String> path;
        try { path = parts(name); }
        catch (IllegalArgumentException invalid) {
            if (name == null || name.length() > 4096) throw invalid;
            String unescaped = unescapeQuotes(name);
            if (unescaped.equals(name)) throw invalid;
            path = parts(unescaped);
        }
        Map<String, DBValue> matches = new LinkedHashMap<>();
        synchronized (session) {
            for (DataBlock block : session.dbList) if (Objects.equals(block.name, path.get(0))) {
                if (path.size() == 1) add(session, block.memAddress, matches);
                else members(session, block.values, path, 1, matches,
                    Collections.newSetFromMap(new IdentityHashMap<DBValue, Boolean>()));
            }
            if (path.size() == 1) {
                for (DataBlock block : session.dbList) if (block.values != null) {
                    for (DBValue value : block.values)
                        if (value != null && value.controllerArea && Objects.equals(value.name, path.get(0)))
                            add(session, value.memAddress, matches);
                }
            }
        }
        if (matches.size() > 1) throw new IllegalArgumentException("Ambiguous signal name: " + name);
        return matches.isEmpty() ? null : matches.values().iterator().next();
    }

    /** Retry escaped identifier quotes only after ordinary PLC syntax is invalid. */
    private static String unescapeQuotes(String name) {
        StringBuilder result = new StringBuilder();
        for (int offset = 0; offset < name.length(); offset++) {
            if (name.charAt(offset) == '\\') {
                int end = offset;
                while (end < name.length() && name.charAt(end) == '\\') end++;
                if (end < name.length() && name.charAt(end) == '"') {
                    result.append('"'); offset = end; continue;
                }
            }
            result.append(name.charAt(offset));
        }
        return result.toString();
    }

    private static void add(Session session, String address, Map<String, DBValue> matches) {
        if (address == null) return;
        DBValue value = session.findSignal(address);
        if (value != null) matches.put(address, value);
    }

    private static void members(Session session, List<DBValue> values, List<String> path, int index,
            Map<String, DBValue> matches, Set<DBValue> visited) {
        if (values == null) return;
        for (DBValue value : values) if (value != null && visited.add(value)) {
            if (value.isInterfaceSection()) {
                if (!Arrays.asList("Temp", "Return", "Constant").contains(value.name))
                    members(session, value.children, path, index, matches, visited);
            } else if (Objects.equals(value.name, path.get(index))) {
                if (index == path.size() - 1) add(session, value.memAddress, matches);
                else members(session, value.children, path, index + 1, matches, visited);
            }
        }
    }

    private static List<String> parts(String source) {
        if (source == null || source.trim().isEmpty() || source.length() > 4096)
            throw new IllegalArgumentException("Expected a qualified DB signal name");
        String name = source.trim(); List<String> result = new ArrayList<>(); int offset = 0;
        while (offset < name.length()) {
            while (offset < name.length() && Character.isWhitespace(name.charAt(offset))) offset++;
            StringBuilder part = new StringBuilder();
            boolean quoted = offset < name.length() && name.charAt(offset) == '"';
            if (quoted) {
                offset++; boolean closed = false;
                while (offset < name.length()) {
                    char next = name.charAt(offset++);
                    if (next != '"') part.append(next);
                    else if (offset < name.length() && name.charAt(offset) == '"') { part.append('"'); offset++; }
                    else { closed = true; break; }
                }
                if (!closed) throw new IllegalArgumentException("Unclosed quoted identifier in signal name: " + source);
            } else {
                while (offset < name.length() && ".[]\"".indexOf(name.charAt(offset)) < 0) part.append(name.charAt(offset++));
            }
            String identifier = quoted ? part.toString() : part.toString().trim();
            if (identifier.isEmpty()) throw new IllegalArgumentException("Invalid signal name: " + source);
            result.add(identifier);
            while (true) {
                while (offset < name.length() && Character.isWhitespace(name.charAt(offset))) offset++;
                if (offset >= name.length() || name.charAt(offset) != '[') break;
                int end = name.indexOf(']', offset + 1);
                if (end < 0) throw new IllegalArgumentException("Invalid array index in signal name: " + source);
                try { result.add("[" + Integer.parseInt(name.substring(offset + 1, end).trim()) + "]"); }
                catch (NumberFormatException error) { throw new IllegalArgumentException("Expected a literal array index in signal name: " + source); }
                offset = end + 1;
            }
            if (result.size() > 64) throw new IllegalArgumentException("Signal name is too deeply nested");
            if (offset == name.length()) break;
            if (name.charAt(offset++) != '.' || offset == name.length()) throw new IllegalArgumentException("Invalid signal name: " + source);
        }
        return result;
    }
}
