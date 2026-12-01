package com.pixeldweller.apirevue.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** JSON-level shape of a type, used to compare Java DTO fields with TypeScript model fields. */
public enum TsKind {
    STRING, NUMBER, BOOLEAN, ARRAY, OBJECT, ANY;

    public boolean compatibleWith(TsKind other) {
        return this == ANY || other == ANY || this == other;
    }

    /** Classifies a TypeScript type expression; unknown identifiers are treated leniently as ANY. */
    public static TsKind ofTypeScript(String raw, Set<String> knownModels) {
        if (raw == null || raw.isBlank()) return ANY;
        var parts = new ArrayList<String>();
        for (var part : splitTopLevel(raw.trim(), '|')) {
            var p = part.trim();
            if (!p.isEmpty() && !p.equals("null") && !p.equals("undefined")) parts.add(p);
        }
        if (parts.isEmpty()) return ANY;
        var kinds = parts.stream().map(p -> single(p, knownModels)).collect(Collectors.toSet());
        return kinds.size() == 1 ? kinds.iterator().next() : ANY;
    }

    private static TsKind single(String t, Set<String> knownModels) {
        while (t.startsWith("(") && t.endsWith(")")) t = t.substring(1, t.length() - 1).trim();
        if (t.endsWith("[]") || t.startsWith("Array<") || t.startsWith("ReadonlyArray<") || t.startsWith("[")) return ARRAY;
        switch (t) {
            case "string", "String", "Date" -> { return STRING; }
            case "number", "Number", "bigint" -> { return NUMBER; }
            case "boolean", "Boolean", "true", "false" -> { return BOOLEAN; }
            case "any", "unknown" -> { return ANY; }
            case "object", "Object" -> { return OBJECT; }
            default -> { }
        }
        if (t.matches("'.*'|\".*\"|`.*`")) return STRING;
        if (t.matches("-?\\d+(\\.\\d+)?")) return NUMBER;
        if (t.startsWith("{") || t.startsWith("Record<") || t.startsWith("Map<") || t.startsWith("Partial<")) return OBJECT;
        var name = t.replaceAll("<.*", "").trim();
        return knownModels.contains(name) ? OBJECT : ANY;
    }

    private static List<String> splitTopLevel(String s, char separator) {
        var result = new ArrayList<String>();
        int depth = 0, start = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '<' || c == '{' || c == '(' || c == '[') depth++;
            else if ((c == '>' && i > 0 && s.charAt(i - 1) != '=') || c == '}' || c == ')' || c == ']') depth--;
            else if (c == separator && depth == 0) {
                result.add(s.substring(start, i));
                start = i + 1;
            }
        }
        result.add(s.substring(start));
        return result;
    }
}
