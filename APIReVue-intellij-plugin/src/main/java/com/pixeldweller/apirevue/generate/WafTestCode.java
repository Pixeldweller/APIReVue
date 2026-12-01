package com.pixeldweller.apirevue.generate;

import com.pixeldweller.apirevue.model.Backend;
import com.pixeldweller.apirevue.model.TsKind;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Source code of the WAF training tests: one JUnit 5 class per controller that calls every endpoint once,
 * a shared base class (target URL, logins) and its properties file. Pure text generation, no IDE access.
 */
public final class WafTestCode {

    public static final String BASE_CLASS = "WafTrainingTestBase";
    public static final String RUNNER_CLASS = "WafTrainingRunner";
    public static final String CONFIG_FILE = "waf-training.properties";

    // T(com.x.RoleType).ADMIN.name() → 'ADMIN'
    private static final Pattern NAME_CALL = Pattern.compile(
            "T\\(\\s*[\\w.$]+\\s*\\)\\s*\\.\\s*(\\w+)\\s*\\.\\s*(?:name|toString)\\s*\\(\\s*\\)");
    // hasRole(...), hasAnyRole(...), hasAuthority(...), hasAnyAuthority(...) — group 1 = argument list
    private static final Pattern ROLE_CALL = Pattern.compile("has(?:Any)?(?:Role|Authority)\\s*\\(([^)]*)\\)");
    private static final Pattern QUOTED = Pattern.compile("['\"]([^'\"]+)['\"]");
    private static final Pattern ENUM_LITERAL = Pattern.compile("^'([^']*)'");
    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{([A-Za-z_$][\\w$]*)(:[^}]*)?}");
    // static methods of the base class — a test method with the same signature would not compile
    private static final Set<String> RESERVED_METHODS = Set.of("baseUrl", "requireTarget", "printReport");
    private static final String INDENT = "        ";
    private static final List<String> METHOD_ORDER = List.of("GET", "ANY", "POST", "PUT", "PATCH", "DELETE");

    private final boolean textBlocks;

    /** {@code textBlocks}: the test module's language level is Java 15+ (JSON bodies as text blocks). */
    public WafTestCode(boolean textBlocks) {
        this.textBlocks = textBlocks;
    }

    // ── Logins ──────────────────────────────────────────────────────────────────

    /**
     * Who may call an endpoint: login keys in the order of the access rule (the test uses the first one that is
     * configured), anonymous, or — no keys — the default login (no access annotation).
     */
    public record Login(List<String> keys, boolean anonymous) {
        static final Login DEFAULT = new Login(List.of(), false);
        static final Login ANONYMOUS = new Login(List.of(), true);

        static Login of(List<String> keys) {
            return new Login(List.copyOf(new LinkedHashSet<>(keys)), false);
        }
    }

    /**
     * Every role the rule accepts becomes a candidate login:
     * {@code hasAnyRole('ADMIN', 'USER')} / {@code hasRole('A') or hasRole('B')} → [ADMIN, USER] / [A, B],
     * {@code hasAnyRole(T(x.RoleType).ADMIN.name(), ...)} likewise, {@code @Secured({"ROLE_A", "ROLE_B"})} → [A, B];
     * {@code isAuthenticated()} or anything not role-based → [AUTHENTICATED]; permitAll / {@code @PermitAll} → anonymous.
     */
    public static Login loginFor(Backend.Security security) {
        if (security == null) return Login.DEFAULT;
        var values = security.resolvedValues().stream()
                .map(v -> NAME_CALL.matcher(v).replaceAll("'$1'")) // fallback if the scanner could not resolve T(...)
                .toList();
        switch (security.annotation()) {
            case "PermitAll", "DenyAll" -> { return Login.ANONYMOUS; }
            case "Secured", "RolesAllowed" -> {
                var keys = new ArrayList<String>();
                for (var value : values) {
                    if (value.equals("IS_AUTHENTICATED_ANONYMOUSLY")) return Login.ANONYMOUS;
                    keys.add(value.startsWith("IS_AUTHENTICATED") ? "AUTHENTICATED" : loginKey(value));
                }
                return Login.of(keys.isEmpty() ? List.of("AUTHENTICATED") : keys);
            }
            default -> { // PreAuthorize
                var expression = String.join(" ", values);
                var keys = new ArrayList<String>();
                var call = ROLE_CALL.matcher(expression);
                while (call.find()) {
                    var quoted = QUOTED.matcher(call.group(1));
                    while (quoted.find()) keys.add(loginKey(quoted.group(1)));
                }
                if (!keys.isEmpty()) return Login.of(keys);
                var compact = expression.replaceAll("\\s+", "");
                if (compact.equals("permitAll()") || compact.equals("isAnonymous()") || compact.contains("permitAll()")) {
                    return Login.ANONYMOUS;
                }
                return Login.of(List.of("AUTHENTICATED"));
            }
        }
    }

    /** ROLE_ADMIN → ADMIN; characters that do not fit into a property key / env variable become "_". */
    static String loginKey(String role) {
        var key = role.trim();
        if (key.startsWith("ROLE_") && key.length() > 5) key = key.substring(5);
        key = key.replaceAll("[^A-Za-z0-9_-]", "_");
        return key.isEmpty() ? "AUTHENTICATED" : key;
    }

    // ── Base class ──────────────────────────────────────────────────────────────

    public static String baseClass(String packageName) {
        return template(BASE_CLASS, packageName);
    }

    private static final Pattern BASE_URL_CONSTANT =
            Pattern.compile("(protected\\s+static\\s+final\\s+String\\s+BASE_URL\\s*=\\s*)(\"(?:[^\"\\\\]|\\\\.)*\")");

    /** Carries the BASE_URL literal of {@code previous} (an older base class) over into {@code next}. */
    public static String withBaseUrlOf(String previous, String next) {
        if (previous == null) return next;
        var old = BASE_URL_CONSTANT.matcher(previous);
        if (!old.find()) return next;
        var literal = old.group(2);
        return BASE_URL_CONSTANT.matcher(next).replaceFirst(m -> java.util.regex.Matcher.quoteReplacement(m.group(1) + literal));
    }

    /** main() that runs all *WafTest classes via the JUnit Platform Launcher — no unit test itself. */
    public static String runnerClass(String packageName) {
        return template(RUNNER_CLASS, packageName);
    }

    private static String template(String className, String packageName) {
        try (InputStream in = WafTestCode.class.getResourceAsStream("/templates/waf/" + className + ".java.txt")) {
            if (in == null) throw new IllegalStateException("Template " + className + " missing in the plugin");
            var template = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            template = template.replace("__PACKAGE_PREFIX__", packageName.isEmpty() ? "" : packageName + ".");
            return packageName.isEmpty()
                    ? template.replace("package __PACKAGE__;\n\n", "")
                    : template.replace("__PACKAGE__", packageName);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ── Test class per controller ───────────────────────────────────────────────

    public String testClass(String packageName, String className, Backend.Controller controller) {
        var code = new StringBuilder();
        if (!packageName.isEmpty()) code.append("package ").append(packageName).append(";\n\n");
        code.append("import org.junit.jupiter.api.DisplayName;\n");
        code.append("import org.junit.jupiter.api.Order;\n");
        code.append("import org.junit.jupiter.api.Test;\n\n");
        code.append("/**\n");
        code.append(" * Generated by APIReVue from {@link ").append(controller.qualifiedName()).append("}:\n");
        code.append(" * calls each of its ").append(controller.endpoints().size())
                .append(" endpoint(s) once to train the WAF. Target URL and logins: {@link ").append(BASE_CLASS).append("}.\n");
        code.append(" */\n");
        code.append("class ").append(className).append(" extends ").append(BASE_CLASS).append(" {\n");

        // read → create → update → delete, so nothing is deleted before it was read / updated
        var ordered = new ArrayList<>(controller.endpoints());
        ordered.sort(Comparator.comparingInt(e -> METHOD_ORDER.indexOf(e.httpMethod())));
        var usedNames = new HashSet<String>();
        for (var endpoint : controller.endpoints()) {
            code.append("\n").append(testMethod(endpoint, uniqueName(endpoint, usedNames), ordered.indexOf(endpoint) + 1));
        }
        return code.append("}\n").toString();
    }

    private static String uniqueName(Backend.Endpoint endpoint, Set<String> used) {
        var base = endpoint.javaMethodName();
        if (RESERVED_METHODS.contains(base)) base += "Endpoint";
        var name = base;
        if (used.contains(name)) name = base + capitalize(endpoint.httpMethod().toLowerCase(Locale.ROOT));
        for (int i = 2; used.contains(name); i++) name = base + i;
        used.add(name);
        return name;
    }

    private String testMethod(Backend.Endpoint endpoint, String methodName, int order) {
        var httpMethod = endpoint.httpMethod().equals("ANY") ? "GET" : endpoint.httpMethod();
        var path = PATH_VARIABLE.matcher(endpoint.path()).replaceAll("{$1}"); // drop {id:\d+} regexes
        var login = loginFor(endpoint.security());

        var code = new StringBuilder();
        code.append("    @Test\n");
        code.append("    @Order(").append(order).append(")\n");
        code.append("    @DisplayName(").append(literal(httpMethod + " " + path)).append(")\n");
        code.append("    void ").append(methodName).append("() {\n");
        if (endpoint.security() != null) code.append(INDENT).append("// ").append(endpoint.security().display()).append("\n");
        boolean loginEndpoint = isLoginEndpoint(endpoint);
        if (loginEndpoint) {
            code.append(INDENT).append("// login endpoint: real credentials (login.default or the first configured login), else the sample\n");
        }
        code.append(INDENT).append("request(").append(literal(httpMethod)).append(", ").append(literal(path)).append(")\n");

        if (login.anonymous() || loginEndpoint) code.append(INDENT).append("        .anonymous()\n");
        else if (!login.keys().isEmpty()) {
            // first configured login wins (waf.eachLogin=true: every configured one)
            var keys = login.keys().stream().map(WafTestCode::literal).toList();
            code.append(INDENT).append("        .as(").append(String.join(", ", keys)).append(")\n");
        }

        for (var variable : endpoint.pathVariables()) {
            code.append(INDENT).append("        .pathVar(").append(literal(variable.name())).append(", ")
                    .append(paramValue(variable)).append(")\n");
        }
        for (var query : endpoint.queryParams()) {
            code.append(INDENT).append("        .query(").append(literal(query.name())).append(", ")
                    .append(paramValue(query)).append(")\n");
        }
        if (endpoint.requestType() != null) {
            var json = jsonLiteral(sampleBody(endpoint.requestType()));
            code.append(INDENT).append("        .json(").append(loginEndpoint ? "loginJson(" + json + ")" : json).append(")\n");
        }
        code.append(INDENT).append("        .send();\n");
        return code.append("    }\n").toString();
    }

    /** param("id", 1) — overridable via param.id in the properties file. */
    private static String paramValue(Backend.Param param) {
        var sample = sample(param.type(), param.javaType(), param.name(), new HashSet<>(), 0);
        var value = sample.startsWith("[") ? firstArrayElement(sample) : sample; // List<Long> ids → ?ids=1
        if (value.startsWith("\"")) value = literal(unquoteJson(value));
        else if (value.equals("null") || value.startsWith("{")) value = literal("test");
        return "param(" + literal(param.name()) + ", " + value + ")";
    }

    private static String firstArrayElement(String array) {
        var inner = array.substring(1, array.length() - 1).trim();
        if (inner.isEmpty()) return "\"test\"";
        var comma = inner.indexOf(',');
        return (comma < 0 ? inner : inner.substring(0, comma)).trim();
    }

    // ── Sample JSON ─────────────────────────────────────────────────────────────

    /** Realistic-looking request body derived from the DTO, pretty-printed. */
    public static String sampleBody(Backend.TsType type) {
        if (type.kind() == TsKind.ANY && type.ref() == null) return "{}";
        return sample(type, type.text(), "", new HashSet<>(), 0);
    }

    private static String sample(Backend.TsType type, String javaType, String name, Set<Backend.Dto> visiting, int depth) {
        var text = type.text();
        switch (type.kind()) {
            case BOOLEAN -> { return "true"; }
            case NUMBER -> { return javaType != null && javaType.matches(".*\\b(BigDecimal|Double|double|Float|float)\\b.*") ? "9.99" : "1"; }
            case STRING -> { return "\"" + jsonEscape(sampleString(text, javaType, name)) + "\""; }
            case ARRAY -> {
                if (type.ref() != null) {
                    var element = object(type.ref(), visiting, depth + 1);
                    if (element.equals("null")) return "[]";
                    return "[\n" + "  ".repeat(depth + 1) + element + "\n" + "  ".repeat(depth) + "]";
                }
                var elementText = text.replaceAll("\\[]$", "").replaceAll("^\\((.*)\\)$", "$1");
                var element = sample(new Backend.TsType(TsKind.ofTypeScript(elementText, Set.of()), elementText, null),
                        javaType, name, visiting, depth + 1);
                return element.equals("null") ? "[]" : "[" + element + "]";
            }
            case OBJECT -> {
                if (type.ref() != null && !text.startsWith("Record<")) return object(type.ref(), visiting, depth);
                return "{}";
            }
            default -> { return "null"; }
        }
    }

    private static String object(Backend.Dto dto, Set<Backend.Dto> visiting, int depth) {
        if (depth > 6 || !visiting.add(dto)) return "null"; // cyclic DTOs
        try {
            if (dto.fields().isEmpty()) return "{}";
            var pad = "  ".repeat(depth + 1);
            var fields = new StringJoiner(",\n", "{\n", "\n" + "  ".repeat(depth) + "}");
            for (var field : dto.fields()) {
                fields.add(pad + "\"" + jsonEscape(field.name()) + "\": "
                        + sample(field.type(), field.javaType(), field.name(), visiting, depth + 1));
            }
            return fields.toString();
        } finally {
            visiting.remove(dto);
        }
    }

    private static String sampleString(String tsText, String javaType, String name) {
        var literal = ENUM_LITERAL.matcher(tsText);
        if (literal.find()) return literal.group(1);
        var java = javaType == null ? "" : javaType;
        if (java.contains("LocalDateTime")) return "2026-01-15T10:30:00";
        if (java.contains("LocalDate")) return "2026-01-15";
        if (java.contains("LocalTime")) return "10:30:00";
        if (java.matches(".*\\b(OffsetDateTime|ZonedDateTime|Instant|Date|Timestamp)\\b.*")) return "2026-01-15T10:30:00Z";
        if (java.contains("YearMonth")) return "2026-01";
        if (java.contains("Duration")) return "PT1H";
        if (java.contains("Period")) return "P1D";
        if (java.contains("UUID")) return "3fa85f64-5717-4562-b3fc-2c963f66afa6";
        if (java.matches(".*\\b(URI|URL)\\b.*")) return "https://example.com";
        if (java.matches(".*\\b(Character|char)\\b.*")) return "A";

        var lower = name.toLowerCase(Locale.ROOT);
        if (lower.contains("mail")) return "waf.training@example.com";
        if (lower.contains("phone") || lower.contains("mobile")) return "+49301234567";
        if (lower.contains("password")) return "Waf-Training-1!";
        if (lower.contains("url") || lower.contains("link")) return "https://example.com";
        if (lower.equals("username") || lower.equals("login")) return "waf.training";
        return "test";
    }

    // ── Properties file ─────────────────────────────────────────────────────────

    /** One login key: the endpoints that accept it, and those where it is the first candidate. */
    public record LoginUsage(String key, List<String> endpoints, List<String> firstChoice) {}

    /** Every login key that occurs in any access rule, in first-seen order. */
    public static List<LoginUsage> logins(List<Backend.Controller> controllers) {
        var endpoints = new LinkedHashMap<String, LinkedHashSet<String>>();
        var firstChoice = new LinkedHashMap<String, LinkedHashSet<String>>();
        for (var controller : controllers) {
            for (var endpoint : controller.endpoints()) {
                var login = loginFor(endpoint.security());
                var name = controller.name() + "." + endpoint.javaMethodName() + "()";
                for (int i = 0; i < login.keys().size(); i++) {
                    var key = login.keys().get(i);
                    endpoints.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(name);
                    firstChoice.computeIfAbsent(key, k -> new LinkedHashSet<>());
                    if (i == 0) firstChoice.get(key).add(name);
                }
            }
        }
        var result = new ArrayList<LoginUsage>();
        endpoints.forEach((key, names) -> result.add(
                new LoginUsage(key, List.copyOf(names), List.copyOf(firstChoice.get(key)))));
        return result;
    }

    public static String properties(List<Backend.Controller> controllers) {
        var loginEndpoint = loginEndpoint(controllers);
        var out = new StringBuilder();
        out.append("""
                # Generated by APIReVue - configuration of the WAF training tests (%s).
                # The target URL is set in %s.BASE_URL (or -Dwaf.baseUrl=..., env WAF_BASE_URL).
                # Every key can also be passed as -Dkey=value or as environment variable:
                #   login.ADMIN.password -> LOGIN_ADMIN_PASSWORD
                # Keep passwords out of the repository: leave them empty here and use environment variables.

                # How logins are performed: basic | form (session cookie) | token (bearer from the login response) | none
                waf.auth.mode=%s
                # form / token: login endpoint relative to the base URL, its field names and the token field of the JSON response
                waf.auth.loginPath=%s
                waf.auth.usernameField=username
                waf.auth.passwordField=password
                waf.auth.tokenField=token

                # Fail a test on these statuses (e.g. 403,406 once the WAF blocks); empty = only network errors fail
                waf.failOnStatus=
                # The calls are real and change data on the target - leave out e.g. DELETE (comma-separated)
                waf.skipMethods=
                # An endpoint that accepts several roles is called with the first configured login of them;
                # true = once with every configured login it accepts (the WAF sees the traffic of all roles)
                waf.eachLogin=false
                # Pause between requests (ms), timeout (s), trust a self-signed staging certificate
                waf.delayMillis=0
                waf.timeoutSeconds=30
                waf.insecureTls=false
                # Extra header on every request, e.g. to mark the training traffic
                #waf.header.X-WAF-Training=true

                """.formatted(BASE_CLASS, BASE_CLASS,
                loginEndpoint == null ? "basic" : "token",
                loginEndpoint == null ? "/login" : loginEndpoint));

        var params = new TreeMap<String, String>();
        for (var controller : controllers) {
            for (var endpoint : controller.endpoints()) {
                for (var p : endpoint.pathVariables()) params.putIfAbsent(p.name(), "path variable");
                for (var p : endpoint.queryParams()) params.putIfAbsent(p.name(), "query parameter");
            }
        }
        if (!params.isEmpty()) {
            out.append("# Values for path variables / query parameters, e.g. IDs that exist on staging\n");
            out.append("# (otherwise the defaults in the tests are used)\n");
            params.forEach((name, kind) -> out.append("#param.").append(name).append("=\n"));
            out.append("\n");
        }

        out.append("# -- Logins -----------------------------------------------------------------\n");
        out.append("# Configure at least one login per role you want to cover; an endpoint uses the first\n");
        out.append("# configured login among the roles its rule accepts (skipped if none is configured).\n\n");
        out.append("# Endpoints without @PreAuthorize / @Secured / @RolesAllowed (empty = anonymous);\n");
        out.append("# also the fallback for endpoints none of whose role logins is configured\n");
        out.append("login.default.username=\n");
        out.append("login.default.password=\n\n");
        out.append(loginBlocks(logins(controllers), Set.of()));
        return out.toString();
    }

    /** Login blocks for keys not configured in {@code existing} yet — appended on regeneration. */
    public static String missingLogins(List<Backend.Controller> controllers, String existing) {
        var properties = new Properties();
        try {
            properties.load(new StringReader(existing));
        } catch (IOException e) {
            return "";
        }
        var known = new HashSet<String>();
        for (var name : properties.stringPropertyNames()) {
            if (name.startsWith("login.")) known.add(name.substring(6).replaceFirst("\\.(username|password|token)$", ""));
        }
        // commented-out keys count as known, too
        for (var line : existing.split("\\R")) {
            var m = Pattern.compile("^#?\\s*login\\.([A-Za-z0-9_-]+)\\.(username|password|token)").matcher(line.trim());
            if (m.find()) known.add(m.group(1));
        }
        return loginBlocks(logins(controllers), known);
    }

    /** ASCII only: IntelliJ opens .properties as ISO-8859-1 by default. */
    private static String loginBlocks(List<LoginUsage> logins, Set<String> skip) {
        var out = new StringBuilder();
        for (var usage : logins) {
            var key = usage.key();
            if (skip.contains(key)) continue;
            var title = key.equals("AUTHENTICATED") ? "Any logged-in user (isAuthenticated() and other non-role rules)" : "Role " + key;
            out.append("# ").append(title).append(": accepted by ").append(usage.endpoints().size()).append(" endpoint(s)");
            if (usage.firstChoice().size() != usage.endpoints().size()) {
                out.append(", first choice for ").append(usage.firstChoice().size());
            }
            out.append("\n");
            var shown = usage.endpoints().subList(0, Math.min(4, usage.endpoints().size()));
            out.append("#   e.g. ").append(String.join(", ", shown))
                    .append(usage.endpoints().size() > shown.size() ? " ... (+" + (usage.endpoints().size() - shown.size()) + ")" : "")
                    .append("\n");
            out.append("login.").append(key).append(".username=\n");
            out.append("login.").append(key).append(".password=\n");
            out.append("#login.").append(key).append(".token=\n\n");
        }
        return out.toString();
    }

    /** The first login endpoint → token mode with that login path. */
    private static String loginEndpoint(List<Backend.Controller> controllers) {
        for (var controller : controllers) {
            for (var endpoint : controller.endpoints()) {
                if (isLoginEndpoint(endpoint)) return endpoint.path();
            }
        }
        return null;
    }

    /** POST .../login, .../signin, .../token with a JSON body → probably a token login. */
    static boolean isLoginEndpoint(Backend.Endpoint endpoint) {
        return endpoint.httpMethod().equals("POST") && endpoint.requestType() != null
                && endpoint.path().toLowerCase(Locale.ROOT).matches(".*/(login|signin|sign-in|authenticate|token)$");
    }

    // ── Java literals ───────────────────────────────────────────────────────────

    static String literal(String value) {
        var escaped = new StringBuilder("\"");
        for (var c : value.toCharArray()) {
            switch (c) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> escaped.append(c);
            }
        }
        return escaped.append('"').toString();
    }

    /** Multi-line JSON as text block (Java 15+), otherwise as a single-line string literal. */
    private String jsonLiteral(String json) {
        if (!json.contains("\n")) return literal(json);
        if (!textBlocks) return literal(json.replaceAll("\\n\\s*", " "));
        var pad = INDENT + "                ";
        var body = new StringBuilder("\"\"\"\n");
        for (var line : json.split("\n")) {
            body.append(pad).append(line.replace("\\", "\\\\").replace("\"\"\"", "\\\"\"\"")).append("\n");
        }
        return body.append(pad).append("\"\"\"").toString();
    }

    private static String jsonEscape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String unquoteJson(String value) {
        return value.substring(1, value.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
