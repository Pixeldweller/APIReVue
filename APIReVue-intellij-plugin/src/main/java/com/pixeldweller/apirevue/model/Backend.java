package com.pixeldweller.apirevue.model;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.SmartPsiElementPointer;

import java.util.ArrayList;
import java.util.List;

/** Spring Boot side of the contract, extracted from PSI into plain data. */
public final class Backend {

    private Backend() {}

    public record Controller(String name, String qualifiedName, String basePath,
                             SmartPsiElementPointer<PsiClass> pointer, List<Endpoint> endpoints) {

        /** AuthController → Auth */
        public String baseName() {
            return name.endsWith("Controller") && name.length() > "Controller".length()
                    ? name.substring(0, name.length() - "Controller".length())
                    : name;
        }
    }

    /**
     * {@code requestType} is null without @RequestBody; {@code responseType} is {@link TsType#VOID} for void;
     * {@code security} is null if neither the method nor the controller carries an access annotation.
     */
    public record Endpoint(String httpMethod, String path, String javaMethodName,
                           SmartPsiElementPointer<PsiMethod> pointer,
                           List<Param> pathVariables, List<Param> queryParams,
                           TsType requestType, TsType responseType, Security security) {}

    /**
     * Effective access rule of an endpoint: {@code @PreAuthorize("hasRole('ADMIN')")} → (PreAuthorize, [hasRole('ADMIN')]),
     * {@code @Secured({"ROLE_A", "ROLE_B"})} → (Secured, [ROLE_A, ROLE_B]), {@code @PermitAll} → (PermitAll, []).
     */
    public record Security(String annotation, List<String> values, List<String> resolvedValues) {

        /**
         * {@code resolvedValues}: the same expressions with SpEL type references replaced by their values,
         * e.g. {@code hasRole(T(com.x.RoleType).ADMIN.name())} → {@code hasRole('ADMIN')}.
         */
        public Security(String annotation, List<String> values) {
            this(annotation, values, values);
        }

        public String display() {
            if (values.isEmpty()) return "@" + annotation;
            var quoted = values.stream().map(v -> "\"" + v + "\"").toList();
            return "@" + annotation + "(" + (quoted.size() == 1 ? quoted.getFirst() : "{" + String.join(", ", quoted) + "}") + ")";
        }
    }

    /** {@code javaType} is the presentable Java type, e.g. "LocalDate" or "List<Long>". */
    public record Param(String name, TsType type, boolean required, String javaType) {}

    /** {@code ref} is the DTO this type refers to — directly, as array element or as map value. */
    public record TsType(TsKind kind, String text, Dto ref) {
        public static final TsType UNKNOWN = new TsType(TsKind.ANY, "unknown", null);
        public static final TsType VOID = new TsType(TsKind.ANY, "void", null);
        public static final TsType STRING = new TsType(TsKind.STRING, "string", null);
        public static final TsType NUMBER = new TsType(TsKind.NUMBER, "number", null);
        public static final TsType BOOLEAN = new TsType(TsKind.BOOLEAN, "boolean", null);

        public boolean isVoid() { return this == VOID; }
    }

    public record DtoField(String name, String javaType, TsType type) {}

    /** Identity-based on purpose: DTOs may reference each other cyclically. */
    public static final class Dto {
        private final String name;
        private final String qualifiedName;
        private final SmartPsiElementPointer<PsiClass> pointer;
        private final List<DtoField> fields = new ArrayList<>();

        public Dto(String name, String qualifiedName, SmartPsiElementPointer<PsiClass> pointer) {
            this.name = name;
            this.qualifiedName = qualifiedName;
            this.pointer = pointer;
        }

        public String name() { return name; }
        public String qualifiedName() { return qualifiedName; }
        public SmartPsiElementPointer<PsiClass> pointer() { return pointer; }
        public List<DtoField> fields() { return fields; }

        /** UserDto → [UserDto, User] */
        public List<String> frontendNameCandidates() {
            var result = new ArrayList<String>();
            result.add(name);
            for (var suffix : List.of("Dto", "DTO")) {
                if (name.endsWith(suffix) && name.length() > suffix.length()) {
                    result.add(name.substring(0, name.length() - suffix.length()));
                }
            }
            return result;
        }
    }
}
