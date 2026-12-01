package com.pixeldweller.apirevue.backend;

import com.intellij.openapi.project.Project;
import com.intellij.psi.*;
import com.intellij.psi.impl.java.stubs.index.JavaStubIndexKeys;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.GlobalSearchScopesCore;
import com.intellij.psi.stubs.StubIndex;
import com.pixeldweller.apirevue.model.Backend;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Collects all Spring MVC controllers with their endpoints and DTOs. Must run inside a read action. */
public final class SpringControllerScanner {

    // annotation short name → HTTP method ("" = taken from @RequestMapping(method = ...))
    private static final Map<String, String> MAPPINGS = Map.of(
            "GetMapping", "GET",
            "PostMapping", "POST",
            "PutMapping", "PUT",
            "DeleteMapping", "DELETE",
            "PatchMapping", "PATCH",
            "RequestMapping", "");

    // Spring Security / Jakarta annotations that decide who may call an endpoint (first match wins)
    private static final List<String> SECURITY_ANNOTATIONS = List.of(
            "PreAuthorize", "Secured", "RolesAllowed", "PermitAll", "DenyAll");

    // SpEL: T(com.x.RoleType).ADMIN, optionally followed by .name() / .toString()
    private static final Pattern TYPE_REFERENCE = Pattern.compile(
            "T\\(\\s*([\\w.$]+)\\s*\\)\\s*\\.\\s*(\\w+)(\\s*\\.\\s*(?:name|toString)\\s*\\(\\s*\\))?");

    private final Project project;
    private final TypeMapper types = new TypeMapper();

    public SpringControllerScanner(Project project) {
        this.project = project;
    }

    public List<Backend.Controller> scan() {
        var scope = GlobalSearchScopesCore.projectProductionScope(project);
        var classes = new LinkedHashSet<PsiClass>();
        for (var name : List.of("RestController", "Controller")) {
            for (var annotation : StubIndex.getElements(JavaStubIndexKeys.ANNOTATIONS, name, project, scope, PsiAnnotation.class)) {
                if (annotation.getParent() instanceof PsiModifierList modifiers
                        && modifiers.getParent() instanceof PsiClass cls) {
                    classes.add(cls);
                }
            }
        }

        var result = new ArrayList<Backend.Controller>();
        for (var cls : classes) {
            // plain @Controller methods render views unless they are @ResponseBody
            boolean rest = Annotations.has(cls, "RestController") || Annotations.has(cls, "ResponseBody");
            var basePaths = Annotations.paths(Annotations.find(cls, "RequestMapping"));
            var basePath = basePaths.isEmpty() ? "" : basePaths.getFirst();

            var classSecurity = security(cls);
            var endpoints = new ArrayList<Backend.Endpoint>();
            for (var method : cls.getMethods()) {
                if (rest || Annotations.has(method, "ResponseBody")) {
                    var methodSecurity = security(method);
                    endpoints.addAll(endpoints(method, basePath, methodSecurity != null ? methodSecurity : classSecurity));
                }
            }
            if (!endpoints.isEmpty()) {
                result.add(new Backend.Controller(cls.getName(), cls.getQualifiedName(), basePath,
                        SmartPointerManager.createPointer(cls), endpoints));
            }
        }
        result.sort(Comparator.comparing(Backend.Controller::name));
        return result;
    }

    private List<Backend.Endpoint> endpoints(PsiMethod method, String basePath, Backend.Security security) {
        var result = new ArrayList<Backend.Endpoint>();
        for (var annotation : method.getAnnotations()) {
            var httpMethod = MAPPINGS.get(Annotations.shortName(annotation));
            if (httpMethod == null) continue;
            if (httpMethod.isEmpty()) httpMethod = requestMethod(annotation);

            var paths = Annotations.paths(annotation);
            if (paths.isEmpty()) paths = List.of("");
            for (var path : paths) {
                result.add(endpoint(method, httpMethod, join(basePath, path), security));
            }
        }
        return result;
    }

    /**
     * Access annotation directly on the element, or on one of its annotations (meta-annotation such as
     * {@code @IsAdmin} that is itself annotated with {@code @PreAuthorize}).
     */
    private static Backend.Security security(PsiModifierListOwner owner) {
        var direct = securityOf(owner);
        if (direct != null) return direct;
        var modifiers = owner.getModifierList();
        if (modifiers == null) return null;
        for (var annotation : modifiers.getAnnotations()) {
            var type = annotation.resolveAnnotationType();
            if (type == null || type.getQualifiedName() == null || type.getQualifiedName().startsWith("java.")) continue;
            var meta = securityOf(type);
            if (meta != null) return meta;
        }
        return null;
    }

    private static Backend.Security securityOf(PsiModifierListOwner owner) {
        for (var name : SECURITY_ANNOTATIONS) {
            var annotation = Annotations.find(owner, name);
            if (annotation == null) continue;
            var raw = annotation.findDeclaredAttributeValue("value");
            var values = Annotations.stringValues(raw);
            if (values.isEmpty() && raw != null) values = List.of(raw.getText()); // not constant-evaluable → source text
            var resolved = values.stream().map(v -> resolveTypeReferences(v, owner)).toList();
            return new Backend.Security(name, values, resolved);
        }
        return null;
    }

    /**
     * SpEL type references → literals, so the roles become visible:
     * {@code T(com.x.RoleType).ADMIN.name()} / {@code .toString()} / an enum constant → {@code 'ADMIN'};
     * {@code T(com.x.Roles).ADMIN} with {@code static final String ADMIN = "ROLE_ADMIN"} → {@code 'ROLE_ADMIN'}.
     * Unresolvable references are kept as they are.
     */
    static String resolveTypeReferences(String expression, PsiElement context) {
        var matcher = TYPE_REFERENCE.matcher(expression);
        var result = new StringBuilder();
        var facade = JavaPsiFacade.getInstance(context.getProject());
        var scope = GlobalSearchScope.allScope(context.getProject());
        while (matcher.find()) {
            var className = matcher.group(1).replace('$', '.'); // T(com.x.Outer$Inner)
            var fieldName = matcher.group(2);
            boolean nameCall = matcher.group(3) != null;
            String value = null;

            var cls = facade.findClass(className, scope);
            if (cls == null && !className.contains(".")) cls = facade.findClass("java.lang." + className, scope);
            var field = cls == null ? null : cls.findFieldByName(fieldName, true);
            if (field instanceof PsiEnumConstant) {
                value = fieldName;
            } else if (field != null && !nameCall && field.computeConstantValue() instanceof String constant) {
                value = constant;
            } else if (nameCall) {
                value = fieldName; // enum not resolvable (e.g. not indexed yet): name() is the constant's name
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(
                    value == null ? matcher.group() : "'" + value.replace("'", "''") + "'"));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private Backend.Endpoint endpoint(PsiMethod method, String httpMethod, String path, Backend.Security security) {
        var pathVariables = new ArrayList<Backend.Param>();
        var queryParams = new ArrayList<Backend.Param>();
        Backend.TsType requestType = null;

        for (var parameter : method.getParameterList().getParameters()) {
            if (Annotations.has(parameter, "RequestBody")) {
                requestType = types.map(parameter.getType());
            } else if (Annotations.find(parameter, "PathVariable") instanceof PsiAnnotation pathVariable) {
                pathVariables.add(new Backend.Param(parameterName(pathVariable, parameter), types.map(parameter.getType()), true,
                        parameter.getType().getPresentableText()));
            } else if (Annotations.find(parameter, "RequestParam") instanceof PsiAnnotation requestParam) {
                queryParams.add(new Backend.Param(parameterName(requestParam, parameter), types.map(parameter.getType()),
                        isRequired(requestParam), parameter.getType().getPresentableText()));
            }
        }

        return new Backend.Endpoint(httpMethod, path, method.getName(), SmartPointerManager.createPointer(method),
                pathVariables, queryParams, requestType, types.mapReturn(method.getReturnType()), security);
    }

    private static String parameterName(PsiAnnotation annotation, PsiParameter parameter) {
        var name = Annotations.attribute(annotation, "value", "name");
        return name != null ? name : parameter.getName();
    }

    private static boolean isRequired(PsiAnnotation requestParam) {
        var required = requestParam.findDeclaredAttributeValue("required");
        if (required != null && required.getText().equals("false")) return false;
        return requestParam.findDeclaredAttributeValue("defaultValue") == null;
    }

    private static String requestMethod(PsiAnnotation requestMapping) {
        var method = requestMapping.findDeclaredAttributeValue("method");
        if (method == null) return "ANY";
        var text = method.getText().toUpperCase(Locale.ROOT);
        for (var candidate : List.of("GET", "POST", "PUT", "DELETE", "PATCH")) {
            if (text.contains(candidate)) return candidate;
        }
        return "ANY";
    }

    private static String join(String basePath, String path) {
        var joined = ("/" + basePath + "/" + path).replaceAll("/+", "/");
        return joined.length() > 1 && joined.endsWith("/") ? joined.substring(0, joined.length() - 1) : joined;
    }
}
