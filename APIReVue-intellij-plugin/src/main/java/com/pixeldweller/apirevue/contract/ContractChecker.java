package com.pixeldweller.apirevue.contract;

import com.pixeldweller.apirevue.model.*;
import com.pixeldweller.apirevue.model.CheckNode.Kind;
import com.pixeldweller.apirevue.model.GenerateRequest.MethodFor;
import com.pixeldweller.apirevue.model.GenerateRequest.ModelFor;
import com.pixeldweller.apirevue.model.GenerateRequest.ServiceFor;
import com.pixeldweller.apirevue.settings.ApiReVueSettings;
import com.pixeldweller.apirevue.util.PathUtil;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Compares backend controllers with the frontend index and builds the report tree. */
public final class ContractChecker {

    private final ApiReVueSettings.State settings;
    private final Frontend.Index frontend;
    private final Set<String> prefixes = new LinkedHashSet<>();
    private final Set<Frontend.Call> matchedCalls = new HashSet<>();

    public ContractChecker(ApiReVueSettings.State settings, Frontend.Index frontend) {
        this.settings = settings;
        this.frontend = frontend;
        prefixes.add("");
        if (settings.apiPrefix != null && !settings.apiPrefix.isBlank()) prefixes.add(settings.apiPrefix.trim());
        if (frontend != null) prefixes.addAll(frontend.baseUrls());
    }

    public List<CheckNode> check(List<Backend.Controller> controllers) {
        var nodes = new ArrayList<CheckNode>();
        if (frontend == null) {
            nodes.add(new CheckNode(Kind.INFO, "No Vue.js frontend found", Status.MISSING,
                    "configure the folder in Settings | Tools | APIReVue"));
        }
        for (var controller : controllers) nodes.add(controllerNode(controller));
        if (frontend != null) {
            var unmatched = unmatchedCallsNode();
            if (unmatched != null) nodes.add(unmatched);
        }
        nodes.forEach(CheckNode::aggregate);
        return nodes;
    }

    // ── Controller / service ────────────────────────────────────────────────────

    private CheckNode controllerNode(Backend.Controller controller) {
        // one name per configured suffix, in configured order (AuthService, AuthApi, ...)
        var expectedNames = settings.serviceSuffixes().stream().map(suffix -> controller.baseName() + suffix).toList();
        var expected = frontend == null ? null : expectedNames.stream()
                .flatMap(name -> frontend.services().stream().filter(s -> sameName(s.name(), name)))
                .findFirst().orElse(null);

        var callsByEndpoint = new LinkedHashMap<Backend.Endpoint, List<Frontend.Call>>();
        var consumers = new LinkedHashSet<Frontend.Service>();
        for (var endpoint : controller.endpoints()) {
            var calls = callsFor(endpoint);
            callsByEndpoint.put(endpoint, calls);
            for (var call : calls) {
                var service = frontend.serviceOf(call.file());
                if (service != null) consumers.add(service);
            }
        }

        // "multiple services allowed": other services may call the controller, but only next to the correctly named one
        boolean multiple = settings.allowsMultipleServices(controller.qualifiedName());
        var serviceNode = serviceNode(controller, expectedNames, expected, consumers, multiple)
                .controller(controller.qualifiedName());
        var node = new CheckNode(Kind.CONTROLLER, controller.name(), Status.OK,
                "→ " + (expected != null ? expected.name() : joinNames(expectedNames))
                        + (multiple ? "  (multiple services allowed)" : ""))
                .backend(NavTarget.psi(controller.pointer()))
                .frontend(serviceNode.frontend())
                .controller(controller.qualifiedName());
        node.add(serviceNode);

        var target = expected != null ? expected : consumers.stream().findFirst().orElse(null);
        for (var entry : callsByEndpoint.entrySet()) {
            node.add(endpointNode(controller, entry.getKey(), entry.getValue(), expectedNames, expected, target, multiple));
        }
        return node;
    }

    /** The first expected name is the one generated services get. */
    private CheckNode serviceNode(Backend.Controller controller, List<String> expectedNames,
                                  Frontend.Service expected, Set<Frontend.Service> consumers, boolean multiple) {
        var expectedName = expectedNames.getFirst();
        if (expected != null) {
            boolean consumes = consumers.contains(expected);
            var others = consumers.stream().filter(s -> !s.equals(expected)).map(Frontend.Service::name).toList();
            String detail = relativePath(expected);
            Status status = Status.OK;
            if (!consumes) {
                status = Status.DEVIATION;
                detail += " — calls none of the controller's endpoints";
            } else if (!others.isEmpty() && multiple) {
                detail += " — also used by " + String.join(", ", others) + " (allowed)";
            } else if (!others.isEmpty()) {
                status = Status.DEVIATION;
                detail += " — some endpoints are consumed by " + String.join(", ", others);
            }
            return new CheckNode(Kind.SERVICE, "Service " + expected.name(), status, detail)
                    .frontend(NavTarget.file(expected.file(), 0));
        }
        if (!consumers.isEmpty()) {
            var first = consumers.iterator().next();
            var names = consumers.stream().map(Frontend.Service::name).collect(Collectors.joining(", "));
            return new CheckNode(Kind.SERVICE, "Service " + expectedName, Status.DEVIATION,
                    "naming — API is consumed by " + names + ", expected " + joinNames(expectedNames)
                            + (multiple ? " (multiple services are allowed, but one of them must be named like this)" : ""))
                    .frontend(NavTarget.file(first.file(), 0));
        }
        return new CheckNode(Kind.SERVICE, "Service " + expectedName, Status.MISSING,
                frontend == null ? "no frontend"
                        : expectedNames.size() == 1 ? "not found in the frontend"
                        : "none of " + joinNames(expectedNames) + " found in the frontend")
                .generate(frontend == null ? null : new ServiceFor(controller, expectedName));
    }

    // ── Endpoint ────────────────────────────────────────────────────────────────

    private CheckNode endpointNode(Backend.Controller controller, Backend.Endpoint endpoint, List<Frontend.Call> calls,
                                  List<String> expectedNames, Frontend.Service expected, Frontend.Service target,
                                  boolean multiple) {
        var expectedLabel = expected != null ? expected.name() : joinNames(expectedNames);
        var node = new CheckNode(Kind.ENDPOINT, endpoint.httpMethod() + " " + endpoint.path(), Status.OK,
                endpoint.javaMethodName() + "()" + (endpoint.security() == null ? "" : "  🔒 " + endpoint.security().display()))
                .backend(NavTarget.psi(endpoint.pointer()));

        if (calls.isEmpty()) {
            node.add(new CheckNode(Kind.CALL, "No frontend call", Status.MISSING,
                    target == null ? null : "expected in " + target.name())
                    .generate(frontend == null ? null : new MethodFor(controller, endpoint, target)));
        }
        for (var call : calls) {
            var service = frontend.serviceOf(call.file());
            Status status = Status.OK;
            String detail = null;
            if (service == null) {
                status = Status.DEVIATION;
                detail = "called outside a service — expected via " + expectedLabel;
            } else if (expected != null ? !service.equals(expected)
                    : expectedNames.stream().noneMatch(name -> sameName(service.name(), name))) {
                if (multiple && expected != null) {
                    detail = "via " + service.name() + " (multiple services allowed)";
                } else {
                    status = Status.DEVIATION;
                    detail = "called from " + service.name() + ", expected " + expectedLabel;
                }
            }
            var callNode = node.add(new CheckNode(Kind.CALL, call.location(), status, detail)
                    .frontend(NavTarget.file(call.file(), call.offset())));
            if (node.frontend() == null) node.frontend(callNode.frontend());
            checkTypeHint(call, endpoint, callNode);
        }

        if (endpoint.requestType() != null && endpoint.requestType().ref() != null) {
            node.add(dtoNode("Request", endpoint.requestType()));
        }
        if (endpoint.responseType().ref() != null) {
            node.add(dtoNode("Response", endpoint.responseType()));
        }
        return node;
    }

    /** api.get<Foo>(...) while the backend returns UserDto → deviation. */
    private void checkTypeHint(Frontend.Call call, Backend.Endpoint endpoint, CheckNode callNode) {
        var dto = endpoint.responseType().ref();
        if (call.typeHint() == null || dto == null) return;
        for (var name : dto.frontendNameCandidates()) {
            if (Pattern.compile("\\b" + Pattern.quote(name) + "\\b").matcher(call.typeHint()).find()) return;
        }
        callNode.add(new CheckNode(Kind.INFO, "typed as <" + call.typeHint() + ">", Status.DEVIATION,
                "backend returns " + endpoint.responseType().text())
                .frontend(callNode.frontend()));
    }

    private List<Frontend.Call> callsFor(Backend.Endpoint endpoint) {
        if (frontend == null) return List.of();
        var target = PathUtil.normalize(endpoint.path());
        var result = new ArrayList<Frontend.Call>();
        for (var call : frontend.calls()) {
            if (!endpoint.httpMethod().equals("ANY") && !endpoint.httpMethod().equals(call.httpMethod())) continue;
            for (var prefix : prefixes) {
                if (PathUtil.matches(target, PathUtil.join(prefix, call.path()))) {
                    result.add(call);
                    matchedCalls.add(call);
                    break;
                }
            }
        }
        return result;
    }

    // ── DTO ─────────────────────────────────────────────────────────────────────

    private CheckNode dtoNode(String label, Backend.TsType type) {
        var dto = type.ref();
        var backendTarget = NavTarget.psi(dto.pointer());
        var title = label + ": " + type.text();
        if (frontend == null) return new CheckNode(Kind.DTO, title, Status.MISSING, null).backend(backendTarget);

        var model = frontend.findModel(dto);
        if (model == null) {
            return new CheckNode(Kind.DTO, title, Status.MISSING,
                    "no frontend interface/type " + String.join(" / ", dto.frontendNameCandidates()))
                    .backend(backendTarget)
                    .generate(new ModelFor(dto));
        }

        var frontendTarget = NavTarget.file(model.file(), model.offset());
        var node = new CheckNode(Kind.DTO, title, Status.OK, "↔ " + model.name() + " (" + model.file().getName() + ")")
                .backend(backendTarget)
                .frontend(frontendTarget);

        var remaining = new LinkedHashMap<String, Frontend.ModelField>();
        for (var field : model.fields()) remaining.put(field.name(), field);
        var knownModels = frontend.models().keySet();

        for (var field : dto.fields()) {
            var frontendField = remaining.remove(field.name());
            if (frontendField == null) {
                node.add(new CheckNode(Kind.FIELD, field.name(), Status.DEVIATION,
                        "missing in frontend (backend: " + field.type().text() + ")")
                        .backend(backendTarget).frontend(frontendTarget));
                continue;
            }
            var frontendKind = TsKind.ofTypeScript(frontendField.tsType(), knownModels);
            if (!field.type().kind().compatibleWith(frontendKind)) {
                node.add(new CheckNode(Kind.FIELD, field.name(), Status.DEVIATION,
                        "type mismatch — backend " + field.javaType() + " (" + field.type().text() + "), frontend " + frontendField.tsType())
                        .backend(backendTarget).frontend(frontendTarget));
            }
        }
        for (var extra : remaining.values()) {
            node.add(new CheckNode(Kind.FIELD, extra.name(), Status.DEVIATION,
                    "only in frontend (" + extra.tsType() + ")")
                    .backend(backendTarget).frontend(frontendTarget));
        }
        return node;
    }

    // ── Frontend calls without backend ──────────────────────────────────────────

    private CheckNode unmatchedCallsNode() {
        var unmatched = frontend.calls().stream().filter(c -> !matchedCalls.contains(c)).toList();
        if (unmatched.isEmpty()) return null;
        var node = new CheckNode(Kind.INFO, "Frontend calls without backend endpoint", Status.OK,
                unmatched.size() + " call(s)");
        for (var call : unmatched) {
            node.add(new CheckNode(Kind.CALL, call.httpMethod() + " " + call.path(), Status.DEVIATION, call.location())
                    .frontend(NavTarget.file(call.file(), call.offset())));
        }
        return node;
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────

    /** AuthService == auth.service == auth-service */
    static boolean sameName(String a, String b) {
        return normalizeName(a).equals(normalizeName(b));
    }

    private static String normalizeName(String name) {
        return name.replaceAll("[._-]", "").toLowerCase(Locale.ROOT);
    }

    /** [AuthService, AuthApi] → "AuthService / AuthApi" */
    private static String joinNames(List<String> names) {
        return String.join(" / ", names);
    }

    private String relativePath(Frontend.Service service) {
        var root = frontend.root().getPath();
        var path = service.file().getPath();
        return path.startsWith(root + "/") ? path.substring(root.length() + 1) : path;
    }

    public static String summary(List<Backend.Controller> controllers, List<CheckNode> nodes) {
        int ok = 0, deviation = 0, missing = 0;
        for (var controllerNode : nodes) {
            if (controllerNode.kind() != Kind.CONTROLLER) continue;
            for (var child : controllerNode.children()) {
                if (child.kind() != Kind.ENDPOINT) continue;
                switch (child.status()) {
                    case OK, INFO -> ok++;
                    case DEVIATION -> deviation++;
                    case MISSING -> missing++;
                }
            }
        }
        int endpoints = controllers.stream().mapToInt(c -> c.endpoints().size()).sum();
        return controllers.size() + " controllers · " + endpoints + " endpoints — "
                + ok + " ok, " + deviation + " deviating, " + missing + " missing";
    }
}
