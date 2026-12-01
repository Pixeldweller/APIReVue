package com.pixeldweller.apirevue.frontend;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * User-defined folders / files the frontend scan skips. Each entry is one of
 * <ul>
 *   <li>a name without "/" — every folder (or file) with that name, e.g. {@code assets};</li>
 *   <li>a path relative to the frontend root — that folder and everything below, e.g. {@code src/legacy};</li>
 *   <li>a glob on the relative path ({@code *}, {@code **}, {@code ?}), e.g. {@code **}{@code /static/assets} or {@code **}{@code /*.min.js};</li>
 *   <li>an absolute path.</li>
 * </ul>
 */
public final class ScanExclusions {

    private record Rule(String name, Pattern relative, Pattern absolute) {}

    private final List<Rule> rules = new ArrayList<>();

    public ScanExclusions(List<String> entries) {
        for (var raw : entries) {
            var entry = raw.trim().replace('\\', '/');
            while (entry.startsWith("./")) entry = entry.substring(2);
            while (entry.endsWith("/") && entry.length() > 1) entry = entry.substring(0, entry.length() - 1);
            if (entry.isEmpty()) continue;

            boolean absolute = entry.startsWith("/") || entry.matches("[A-Za-z]:/.*");
            if (!absolute && !entry.contains("/") && !hasWildcard(entry)) {
                rules.add(new Rule(entry, null, null));
            } else if (absolute) {
                rules.add(new Rule(null, null, globToRegex(entry)));
            } else {
                rules.add(new Rule(null, globToRegex(entry), null));
            }
        }
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }

    /**
     * @param name         file or folder name
     * @param relativePath path relative to the frontend root with "/" separators (null if outside of it)
     * @param absolutePath absolute path with "/" separators
     */
    public boolean excludes(String name, String relativePath, String absolutePath) {
        for (var rule : rules) {
            if (rule.name() != null && rule.name().equals(name)) return true;
            if (rule.relative() != null && relativePath != null && rule.relative().matcher(relativePath).matches()) return true;
            if (rule.absolute() != null && rule.absolute().matcher(absolutePath).matches()) return true;
        }
        return false;
    }

    private static boolean hasWildcard(String s) {
        return s.contains("*") || s.contains("?");
    }

    /** {@code **} = any depth, {@code *} = within one segment, {@code ?} = one character; case-insensitive on Windows. */
    private static Pattern globToRegex(String glob) {
        var regex = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*' && i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                boolean slashFollows = i + 2 < glob.length() && glob.charAt(i + 2) == '/';
                regex.append(slashFollows ? "(?:.*/)?" : ".*"); // **/x also matches x at the root
                i += slashFollows ? 2 : 1;
            } else if (c == '*') {
                regex.append("[^/]*");
            } else if (c == '?') {
                regex.append("[^/]");
            } else {
                regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        return Pattern.compile(regex.toString(), windows ? Pattern.CASE_INSENSITIVE : 0);
    }
}
