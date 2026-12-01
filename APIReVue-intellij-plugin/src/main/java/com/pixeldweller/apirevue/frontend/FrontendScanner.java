package com.pixeldweller.apirevue.frontend;

import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileVisitor;
import com.pixeldweller.apirevue.model.Frontend;
import com.pixeldweller.apirevue.util.PathUtil;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Text-based scanner for Vue.js frontends (JS / TS / .vue). Deliberately independent of the JavaScript
 * plugin so it also works in IntelliJ IDEA Community. Must run inside a read action.
 */
public final class FrontendScanner {

    // "node" is where frontend-maven-plugin / gradle-node-plugin install Node.js
    private static final Set<String> EXCLUDED_DIRS = Set.of(
            "node_modules", "node", "dist", "build", "target", "coverage", "public",
            "__tests__", "tests", "test", "e2e", "cypress");
    private static final Set<String> EXTENSIONS = Set.of("vue", "ts", "tsx", "mts", "js", "jsx", "mjs");
    private static final long MAX_FILE_SIZE = 1024 * 1024;

    // receivers whose .get()/.delete() are not HTTP calls
    private static final Set<String> NON_HTTP_RECEIVERS = Set.of(
            "map", "set", "params", "searchparams", "urlparams", "headers", "formdata", "cache", "store",
            "storage", "localstorage", "sessionstorage", "route", "router", "query", "weakmap", "registry",
            "reflect", "object", "cookies", "i18n", "this", "app", "express", "server");
    private static final Pattern HTTP_LIKE_RECEIVER =
            Pattern.compile("(?i).*(axios|api|http|client|request|backend|instance|fetcher).*");
    private static final Set<String> NON_SERVICE_NAMES = Set.of(
            "api", "http", "client", "service", "services", "index", "axios", "request", "httpclient", "apiclient");

    private static final Pattern CALL = Pattern.compile("([A-Za-z_$][\\w$]*)\\s*\\??\\.\\s*(get|post|put|delete|patch)\\b");
    private static final Pattern FETCH = Pattern.compile("\\bfetch\\s*\\(");
    private static final Pattern URL_PROPERTY = Pattern.compile("\\burl\\s*:\\s*");
    private static final Pattern METHOD_PROPERTY = Pattern.compile("\\bmethod\\s*:\\s*['\"`](\\w+)['\"`]");
    private static final Pattern BASE_URL = Pattern.compile("\\bbaseURL\\s*:\\s*");
    private static final Pattern AXIOS_CREATE = Pattern.compile(
            "(?:(export\\s+default\\s+)|(export\\s+)?(?:const|let|var)\\s+([A-Za-z_$][\\w$]*)\\s*=\\s*)axios\\.create\\s*\\(");
    private static final Pattern VUE_TS = Pattern.compile("<script\\b[^>]*lang=[\"']tsx?[\"']");

    private static final Pattern INTERFACE = Pattern.compile(
            "\\binterface\\s+([A-Za-z_$][\\w$]*)\\s*(?:<[^{]*?>)?\\s*(?:extends\\s+([A-Za-z_$][\\w$.]*)[^{]*)?\\{");
    private static final Pattern TYPE_ALIAS = Pattern.compile(
            "\\btype\\s+([A-Za-z_$][\\w$]*)\\s*(?:<[^=]*?>)?\\s*=\\s*\\{");
    private static final Pattern CLASS = Pattern.compile("\\bclass\\s+([A-Za-z_$][\\w$]*)[^{;]*?\\{");
    private static final Pattern TYPEDEF = Pattern.compile("@typedef\\s*\\{\\s*Object\\s*}\\s*([A-Za-z_$][\\w$]*)");
    private static final Pattern PROPERTY = Pattern.compile("@property\\s*\\{([^}]*)}\\s*(\\[)?([A-Za-z_$][\\w$]*)");
    private static final Pattern MEMBER = Pattern.compile(
            "^(?:(?:public|private|protected|readonly|declare)\\s+)*['\"]?([A-Za-z_$][\\w$]*)['\"]?\\s*([?!])?\\s*(?::\\s*(.+?))?\\s*(?:=\\s*(.*))?$",
            Pattern.DOTALL);

    private final VirtualFile root;
    private final ScanExclusions exclusions;

    public FrontendScanner(VirtualFile root) {
        this(root, new ScanExclusions(List.of()));
    }

    public FrontendScanner(VirtualFile root, ScanExclusions exclusions) {
        this.root = root;
        this.exclusions = exclusions;
    }

    public Frontend.Index scan() {
        var originals = new LinkedHashMap<VirtualFile, String>();
        var sources = new LinkedHashMap<VirtualFile, String>();
        boolean typescript = root.findChild("tsconfig.json") != null;

        for (var file : collectFiles()) {
            var text = load(file);
            if (text == null || looksMinified(file, text)) continue; // build output copied into the sources
            var ext = file.getExtension();
            boolean vue = "vue".equals(ext);
            originals.put(file, text);
            sources.put(file, SourceText.stripComments(vue ? SourceText.scriptOnly(text) : text));
            if ("ts".equals(ext) || "tsx".equals(ext) || "mts".equals(ext) || (vue && VUE_TS.matcher(text).find())) {
                typescript = true;
            }
        }

        Frontend.HttpClient client = null;
        var baseUrls = new LinkedHashSet<String>();
        for (var entry : sources.entrySet()) {
            var code = entry.getValue();
            var m = BASE_URL.matcher(code);
            while (m.find()) {
                var base = basePath(SourceText.firstLiteral(SourceText.expressionAt(code, m.end())));
                if (base != null) baseUrls.add(base);
            }
            if (client == null) client = httpClient(entry.getKey(), code);
        }

        var services = new ArrayList<Frontend.Service>();
        var calls = new ArrayList<Frontend.Call>();
        var models = new LinkedHashMap<String, Frontend.Model>();
        for (var entry : sources.entrySet()) {
            var file = entry.getKey();
            var code = entry.getValue();
            if (client == null || !file.equals(client.file())) {
                var service = asService(file);
                if (service != null) services.add(service);
            }
            scanCalls(file, code, calls);
            scanModels(file, code, models);
            scanTypedefs(file, originals.get(file), models);
        }

        var packageJson = root.findChild("package.json");
        var hasAxios = packageJson != null && Objects.requireNonNullElse(load(packageJson), "").contains("\"axios\"");

        return new Frontend.Index(root, typescript, hasAxios, services, calls, resolveExtends(models), baseUrls, client);
    }

    // ── Files ───────────────────────────────────────────────────────────────────

    private List<VirtualFile> collectFiles() {
        var files = new ArrayList<VirtualFile>();
        VfsUtilCore.visitChildrenRecursively(root, new VirtualFileVisitor<Void>() {
            @Override
            public boolean visitFile(@NotNull VirtualFile file) {
                if (file.equals(root)) return true;
                if (isExcluded(file)) return false;
                if (file.isDirectory()) {
                    return !EXCLUDED_DIRS.contains(file.getName()) && !file.getName().startsWith(".");
                }
                var ext = file.getExtension(); // null for LICENSE, npm, ... — Set.of rejects null
                if (ext != null && EXTENSIONS.contains(ext) && !file.getName().endsWith(".d.ts")
                        && file.getLength() < MAX_FILE_SIZE) {
                    files.add(file);
                }
                return true;
            }
        });
        return files;
    }

    private boolean isExcluded(VirtualFile file) {
        if (exclusions.isEmpty()) return false;
        return exclusions.excludes(file.getName(), VfsUtilCore.getRelativePath(file, root, '/'), file.getPath());
    }

    /** *.min.js, or bundler output: few, extremely long lines. */
    static boolean looksMinified(VirtualFile file, String text) {
        var name = file.getName();
        if (name.contains(".min.")) return true;
        if (text.length() < 4000) return false;
        int lines = 1;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') lines++;
        return text.length() / lines > 300;
    }

    static String load(VirtualFile file) {
        var document = FileDocumentManager.getInstance().getCachedDocument(file);
        if (document != null) return document.getText();
        try {
            // documents use \n — keep offsets compatible for navigation
            return StringUtil.convertLineSeparators(VfsUtilCore.loadText(file));
        } catch (IOException e) {
            return null;
        }
    }

    // ── Services & HTTP client ──────────────────────────────────────────────────

    /** auth.service.ts / AuthService.ts / userApi.js or any module inside a services/ or api/ folder. */
    private static Frontend.Service asService(VirtualFile file) {
        if ("vue".equals(file.getExtension())) return null;
        var name = file.getNameWithoutExtension();
        var normalized = name.replaceAll("[._-]", "").toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || NON_SERVICE_NAMES.contains(normalized)) return null;

        boolean namedLikeService = normalized.matches(".+(service|api|client|resource)");
        var parent = file.getParent() == null ? "" : file.getParent().getName().toLowerCase(Locale.ROOT);
        boolean inServiceDir = Set.of("services", "service", "api", "apis").contains(parent);
        return namedLikeService || inServiceDir ? new Frontend.Service(name, file) : null;
    }

    private static Frontend.HttpClient httpClient(VirtualFile file, String code) {
        var m = AXIOS_CREATE.matcher(code);
        if (!m.find()) return null;
        var name = m.group(3);
        boolean defaultExport = m.group(1) != null
                || (name != null && Pattern.compile("export\\s+default\\s+" + Pattern.quote(name) + "\\b").matcher(code).find());
        if (!defaultExport && m.group(2) == null) return null; // local instance, not shareable

        String baseUrl = null;
        var config = SourceText.expressionAt(code, m.end());
        var b = BASE_URL.matcher(config);
        if (b.find()) baseUrl = basePath(SourceText.firstLiteral(SourceText.expressionAt(config, b.end())));
        return new Frontend.HttpClient(file, name != null ? name : "api", defaultExport, baseUrl);
    }

    /** "http://localhost:8080/api/" → "/api"; returns null if there is no path prefix. */
    private static String basePath(String literal) {
        if (literal == null) return null;
        var path = literal.replaceFirst("^https?://[^/]+", "");
        if (!path.startsWith("/")) return null;
        path = PathUtil.normalize(path);
        return path.equals("/") ? null : path;
    }

    // ── HTTP calls ──────────────────────────────────────────────────────────────

    private static void scanCalls(VirtualFile file, String code, List<Frontend.Call> calls) {
        // api.get<UserDto>('/users'), axios.post(`/users/${id}`, body), this.$http.delete(...)
        var m = CALL.matcher(code);
        while (m.find()) {
            var receiver = m.group(1);
            if (NON_HTTP_RECEIVERS.contains(receiver.toLowerCase(Locale.ROOT))) continue;

            int i = SourceText.skipWhitespace(code, m.end());
            String typeHint = null;
            if (i < code.length() && code.charAt(i) == '<') {
                int close = SourceText.matching(code, i, '<', '>');
                if (close < 0) continue;
                typeHint = code.substring(i + 1, close).trim();
                i = SourceText.skipWhitespace(code, close + 1);
            }
            if (i >= code.length() || code.charAt(i) != '(') continue;

            var path = toPath(SourceText.expressionAt(code, i + 1), HTTP_LIKE_RECEIVER.matcher(receiver).matches());
            if (path == null) continue;
            calls.add(new Frontend.Call(m.group(2).toUpperCase(Locale.ROOT), path, receiver, typeHint,
                    file, m.start(), SourceText.lineOf(code, m.start())));
        }

        // fetch('/api/users', { method: 'POST' })
        m = FETCH.matcher(code);
        while (m.find()) {
            var path = toPath(SourceText.expressionAt(code, m.end()), true);
            if (path == null) continue;
            var window = code.substring(m.end(), Math.min(code.length(), m.end() + 400));
            int next = window.indexOf("fetch(");
            if (next > 0) window = window.substring(0, next);
            calls.add(new Frontend.Call(methodIn(window), path, null, null, file, m.start(), SourceText.lineOf(code, m.start())));
        }

        // axios({ method: 'post', url: '/api/users' })
        m = URL_PROPERTY.matcher(code);
        while (m.find()) {
            var path = toPath(SourceText.expressionAt(code, m.end()), true);
            if (path == null) continue;
            var window = code.substring(Math.max(0, m.start() - 200), Math.min(code.length(), m.end() + 200));
            calls.add(new Frontend.Call(methodIn(window), path, null, null, file, m.start(), SourceText.lineOf(code, m.start())));
        }
    }

    private static String methodIn(String window) {
        var m = METHOD_PROPERTY.matcher(window);
        return m.find() ? m.group(1).toUpperCase(Locale.ROOT) : "GET";
    }

    /** Converts a URL argument into a normalized path, or null if it does not look like an API path. */
    static String toPath(String expression, boolean httpLikeReceiver) {
        var t = expression.trim();
        if (t.isEmpty()) return null;
        char first = t.charAt(0);
        // a plain variable (api.get(url)) cannot be resolved
        if (first != '\'' && first != '"' && first != '`' && !t.contains("+")) return null;

        var path = SourceText.pathTemplate(t);
        int query = path.indexOf('?');
        if (query >= 0) path = path.substring(0, query);
        path = path.replaceFirst("^https?://[^/]+", "");
        path = path.replaceFirst("^(\\{})+", ""); // ${API_BASE}/users → /users
        if (!path.startsWith("/")) {
            if (!httpLikeReceiver || !path.matches("[\\w{}][\\w{}\\-./]*")) return null;
            path = "/" + path;
        }
        if (!path.matches(".*[A-Za-z].*") || path.contains(" ")) return null;
        return PathUtil.normalize(path);
    }

    // ── Models ──────────────────────────────────────────────────────────────────

    private static void scanModels(VirtualFile file, String code, Map<String, Frontend.Model> models) {
        for (var pattern : List.of(INTERFACE, TYPE_ALIAS, CLASS)) {
            var m = pattern.matcher(code);
            while (m.find()) {
                int open = m.end() - 1;
                int close = SourceText.matching(code, open, '{', '}');
                if (close < 0) continue;
                boolean isClass = pattern == CLASS;
                var fields = parseMembers(code.substring(open + 1, close), isClass);
                if (isClass && fields.isEmpty()) continue; // services, components, ...
                var parent = pattern == INTERFACE ? m.group(2) : null;
                if (parent != null) parent = parent.substring(parent.lastIndexOf('.') + 1);
                models.putIfAbsent(m.group(1), new Frontend.Model(m.group(1), file, m.start(1), fields, parent));
            }
        }
    }

    /** JSDoc models for plain JS projects: {@code @typedef {Object} User} + {@code @property {number} id}. */
    private static void scanTypedefs(VirtualFile file, String text, Map<String, Frontend.Model> models) {
        var m = TYPEDEF.matcher(text);
        while (m.find()) {
            int end = text.indexOf("*/", m.end());
            var block = text.substring(m.end(), end < 0 ? text.length() : end);
            var fields = new ArrayList<Frontend.ModelField>();
            var p = PROPERTY.matcher(block);
            while (p.find()) fields.add(new Frontend.ModelField(p.group(3), p.group(1).trim(), p.group(2) != null));
            models.putIfAbsent(m.group(1), new Frontend.Model(m.group(1), file, m.start(1), fields, null));
        }
    }

    private static List<Frontend.ModelField> parseMembers(String body, boolean isClass) {
        var fields = new ArrayList<Frontend.ModelField>();
        for (var member : splitMembers(body)) {
            if (member.startsWith("static ") || member.startsWith("constructor") || member.startsWith("[")) continue;
            int paren = member.indexOf('(');
            int colon = member.indexOf(':');
            int assign = member.indexOf('=');
            int declarationEnd = Math.min(colon < 0 ? Integer.MAX_VALUE : colon, assign < 0 ? Integer.MAX_VALUE : assign);
            if (paren >= 0 && paren < declarationEnd) continue; // method

            var m = MEMBER.matcher(member);
            if (!m.matches()) continue;
            var type = m.group(3);
            if (type == null) {
                if (!isClass || m.group(4) == null) continue;
                type = inferType(m.group(4).trim());
            }
            fields.add(new Frontend.ModelField(m.group(1), type.trim(), "?".equals(m.group(2))));
        }
        return fields;
    }

    /** Splits a type body at top-level ; , and line breaks, re-joining multi-line union types. */
    private static List<String> splitMembers(String body) {
        var raw = new ArrayList<String>();
        int depth = 0, start = 0;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\'' || c == '"' || c == '`') { i = SourceText.skipString(body, i) - 1; continue; }
            if (c == '{' || c == '(' || c == '[' || c == '<') depth++;
            else if (c == '}' || c == ')' || c == ']') depth--;
            else if (c == '>' && depth > 0 && (i == 0 || body.charAt(i - 1) != '=')) depth--;
            else if (depth == 0 && (c == ';' || c == ',' || c == '\n')) {
                raw.add(body.substring(start, i));
                start = i + 1;
            }
        }
        raw.add(body.substring(start));

        var merged = new ArrayList<String>();
        for (var part : raw) {
            var s = part.trim();
            if (s.isEmpty()) continue;
            if (!merged.isEmpty()) {
                var last = merged.getLast();
                if (s.startsWith("|") || s.startsWith("&") || last.endsWith(":") || last.endsWith("|") || last.endsWith("&")) {
                    merged.set(merged.size() - 1, last + " " + s);
                    continue;
                }
            }
            merged.add(s);
        }
        return merged;
    }

    private static String inferType(String initializer) {
        if (initializer.startsWith("'") || initializer.startsWith("\"") || initializer.startsWith("`")) return "string";
        if (initializer.matches("-?\\d+(\\.\\d+)?")) return "number";
        if (initializer.equals("true") || initializer.equals("false")) return "boolean";
        if (initializer.startsWith("[")) return "unknown[]";
        return "unknown";
    }

    private static Map<String, Frontend.Model> resolveExtends(Map<String, Frontend.Model> models) {
        var resolved = new LinkedHashMap<String, Frontend.Model>();
        for (var model : models.values()) resolved.put(model.name(), withParents(model, models, new HashSet<>()));
        return resolved;
    }

    private static Frontend.Model withParents(Frontend.Model model, Map<String, Frontend.Model> all, Set<String> seen) {
        if (model.extendsName() == null || !seen.add(model.name())) return model;
        var parent = all.get(model.extendsName());
        if (parent == null) return model;
        var fields = new ArrayList<>(withParents(parent, all, seen).fields());
        var own = model.fields().stream().map(Frontend.ModelField::name).toList();
        fields.removeIf(f -> own.contains(f.name()));
        fields.addAll(model.fields());
        return new Frontend.Model(model.name(), model.file(), model.offset(), fields, model.extendsName());
    }
}
