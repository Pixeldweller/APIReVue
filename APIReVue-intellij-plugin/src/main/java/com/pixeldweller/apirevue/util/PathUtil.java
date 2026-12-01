package com.pixeldweller.apirevue.util;

public final class PathUtil {

    private PathUtil() {}

    /** "/api/users/{id}/" → "/api/users/{}" — variable segments of both sides become "{}". */
    public static String normalize(String path) {
        if (path == null) return "/";
        var p = path.trim().replaceAll("\\{[^}]*}", "{}");
        p = ("/" + p).replaceAll("/+", "/");
        return p.length() > 1 && p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }

    /** Compares two normalized paths segment by segment; "{}" matches any segment. */
    public static boolean matches(String a, String b) {
        var left = a.split("/");
        var right = b.split("/");
        if (left.length != right.length) return false;
        for (int i = 0; i < left.length; i++) {
            if (!left[i].equals(right[i]) && !left[i].equals("{}") && !right[i].equals("{}")) return false;
        }
        return true;
    }

    /** Joins a base URL path ("/api") with a request path ("/users"). */
    public static String join(String base, String path) {
        return normalize((base == null ? "" : base) + "/" + path);
    }
}
