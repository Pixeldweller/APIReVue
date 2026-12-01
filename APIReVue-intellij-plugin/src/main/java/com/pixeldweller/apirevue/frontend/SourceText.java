package com.pixeldweller.apirevue.frontend;

import java.util.regex.Pattern;

/**
 * Small lexical helpers for JS/TS sources. All transformations keep the text length intact so that
 * offsets found in the cleaned text are valid in the original file.
 */
final class SourceText {

    private static final Pattern SCRIPT_BLOCK =
            Pattern.compile("<script\\b[^>]*>(.*?)</script>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private SourceText() {}

    /** Blanks out comments, keeping strings and line breaks. */
    static String stripComments(String s) {
        var out = s.toCharArray();
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                while (i < n && s.charAt(i) != '\n') out[i++] = ' ';
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int end = s.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                for (; i < end; i++) if (out[i] != '\n') out[i] = ' ';
            } else if (c == '\'' || c == '"' || c == '`') {
                i = skipString(s, i);
            } else {
                i++;
            }
        }
        return new String(out);
    }

    /** For .vue files: blanks out everything outside {@code <script>} blocks. */
    static String scriptOnly(String s) {
        var out = new char[s.length()];
        for (int i = 0; i < out.length; i++) out[i] = s.charAt(i) == '\n' ? '\n' : ' ';
        var m = SCRIPT_BLOCK.matcher(s);
        while (m.find()) s.getChars(m.start(1), m.end(1), out, m.start(1));
        return new String(out);
    }

    /** {@code i} points at the opening quote; returns the index after the closing quote. */
    static int skipString(String s, int i) {
        char quote = s.charAt(i++);
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\') { i += 2; continue; }
            if (c == quote) return i + 1;
            if (quote != '`' && c == '\n') return i + 1;
            i++;
        }
        return i;
    }

    static int skipWhitespace(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }

    /** {@code open} points at an opening bracket; returns the index of the matching close or -1. */
    static int matching(String s, int open, char openChar, char closeChar) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'' || c == '"' || c == '`') { i = skipString(s, i) - 1; continue; }
            if (c == openChar) depth++;
            else if (c == closeChar && --depth == 0) return i;
        }
        return -1;
    }

    /** Text of the call argument / property value starting at {@code start}, up to the next top-level , ) or }. */
    static String expressionAt(String s, int start) {
        int depth = 0, i = start;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\'' || c == '"' || c == '`') { i = skipString(s, i); continue; }
            if (c == '(' || c == '[' || c == '{') depth++;
            else if (c == ')' || c == ']' || c == '}') { if (depth == 0) break; depth--; }
            else if (c == ',' && depth == 0) break;
            i++;
        }
        return s.substring(start, i);
    }

    /**
     * Turns a URL expression into a path template: string parts are kept, everything dynamic becomes "{}".
     * {@code `/users/${id}`} → "/users/{}", {@code '/users/' + id} → "/users/{}".
     */
    static String pathTemplate(String expression) {
        var sb = new StringBuilder();
        int i = 0, n = expression.length();
        while (i < n) {
            char c = expression.charAt(i);
            if (c == '\'' || c == '"') {
                int end = skipString(expression, i);
                sb.append(expression, i + 1, Math.max(i + 1, end - 1));
                i = end;
            } else if (c == '`') {
                int end = skipString(expression, i);
                sb.append(expression.substring(i + 1, Math.max(i + 1, end - 1)).replaceAll("\\$\\{[^}]*}", "{}"));
                i = end;
            } else if (c == '+' || Character.isWhitespace(c)) {
                i++;
            } else {
                // dynamic operand: consume up to the next top-level '+'
                int depth = 0;
                while (i < n) {
                    char ch = expression.charAt(i);
                    if (ch == '\'' || ch == '"' || ch == '`') { i = skipString(expression, i); continue; }
                    if (ch == '(' || ch == '[' || ch == '{') depth++;
                    else if (ch == ')' || ch == ']' || ch == '}') depth--;
                    else if (ch == '+' && depth <= 0) break;
                    i++;
                }
                sb.append("{}");
            }
        }
        return sb.toString();
    }

    /** First string literal in the expression, without quotes, or null. */
    static String firstLiteral(String expression) {
        for (int i = 0; i < expression.length(); i++) {
            char c = expression.charAt(i);
            if (c == '\'' || c == '"' || c == '`') {
                int end = skipString(expression, i);
                return expression.substring(i + 1, Math.max(i + 1, end - 1));
            }
        }
        return null;
    }

    static int lineOf(String s, int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < s.length(); i++) if (s.charAt(i) == '\n') line++;
        return line;
    }
}
