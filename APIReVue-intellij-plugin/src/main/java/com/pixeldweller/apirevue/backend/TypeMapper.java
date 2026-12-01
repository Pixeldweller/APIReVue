package com.pixeldweller.apirevue.backend;

import com.intellij.psi.*;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PsiUtil;
import com.pixeldweller.apirevue.model.Backend.Dto;
import com.pixeldweller.apirevue.model.Backend.DtoField;
import com.pixeldweller.apirevue.model.Backend.TsType;
import com.pixeldweller.apirevue.model.TsKind;

import java.util.*;
import java.util.stream.Collectors;

/** Maps Java types to their JSON / TypeScript representation and collects DTO structures. */
final class TypeMapper {

    private static final Set<String> STRING_TYPES = Set.of(
            "java.lang.String", "java.lang.Character", "java.lang.CharSequence", "java.util.UUID",
            "java.time.LocalDate", "java.time.LocalDateTime", "java.time.LocalTime", "java.time.Instant",
            "java.time.OffsetDateTime", "java.time.ZonedDateTime", "java.time.Duration", "java.time.Period",
            "java.time.YearMonth", "java.util.Date", "java.sql.Date", "java.sql.Timestamp",
            "java.net.URI", "java.net.URL");

    private static final Set<String> NUMBER_TYPES = Set.of(
            "java.lang.Integer", "java.lang.Long", "java.lang.Short", "java.lang.Byte", "java.lang.Double",
            "java.lang.Float", "java.lang.Number", "java.math.BigDecimal", "java.math.BigInteger",
            "java.util.concurrent.atomic.AtomicInteger", "java.util.concurrent.atomic.AtomicLong");

    // single-value wrappers around the actual response body
    private static final Set<String> RESPONSE_WRAPPERS = Set.of(
            "org.springframework.http.ResponseEntity", "org.springframework.http.HttpEntity",
            "java.util.Optional", "java.util.concurrent.CompletableFuture", "java.util.concurrent.CompletionStage",
            "java.util.concurrent.Callable", "reactor.core.publisher.Mono",
            "org.springframework.web.context.request.async.DeferredResult");

    private static final List<String> FOREIGN_PACKAGES = List.of(
            "java.", "javax.", "jakarta.", "org.springframework.", "com.fasterxml.", "reactor.");

    private final Map<String, Dto> dtos = new HashMap<>();

    TsType mapReturn(PsiType type) {
        while (type instanceof PsiClassType classType) {
            var cls = classType.resolve();
            var name = cls == null ? null : cls.getQualifiedName();
            if ("java.lang.Void".equals(name)) return TsType.VOID;
            if ("reactor.core.publisher.Flux".equals(name)) return arrayOf(map(firstParameter(classType)));
            if (name == null || !RESPONSE_WRAPPERS.contains(name)) break; // Set.of rejects null
            type = firstParameter(classType);
            if (type == null) return TsType.UNKNOWN;
        }
        if (type == null || PsiTypes.voidType().equals(type)) return TsType.VOID;
        return map(type);
    }

    TsType map(PsiType type) {
        if (type == null) return TsType.UNKNOWN;
        if (type instanceof PsiWildcardType wildcard) return map(wildcard.getBound());
        if (type instanceof PsiPrimitiveType primitive) {
            return switch (primitive.getCanonicalText()) {
                case "boolean" -> TsType.BOOLEAN;
                case "char" -> TsType.STRING;
                case "void" -> TsType.VOID;
                default -> TsType.NUMBER;
            };
        }
        if (type instanceof PsiArrayType array) {
            // byte[] is serialized as a base64 string by Jackson
            if (PsiTypes.byteType().equals(array.getComponentType())) return TsType.STRING;
            return arrayOf(map(array.getComponentType()));
        }
        if (!(type instanceof PsiClassType classType)) return TsType.UNKNOWN;

        var cls = classType.resolve();
        if (cls == null || cls instanceof PsiTypeParameter) return TsType.UNKNOWN;
        var name = Objects.requireNonNullElse(cls.getQualifiedName(), "");

        if (cls.isEnum()) return enumType(cls);
        if (STRING_TYPES.contains(name)) return TsType.STRING;
        if (NUMBER_TYPES.contains(name)) return TsType.NUMBER;
        if (name.equals("java.lang.Boolean")) return TsType.BOOLEAN;
        if (InheritanceUtil.isInheritor(cls, CommonClassNames.JAVA_UTIL_MAP)) {
            var value = map(PsiUtil.substituteTypeParameter(type, CommonClassNames.JAVA_UTIL_MAP, 1, false));
            return new TsType(TsKind.OBJECT, "Record<string, " + value.text() + ">", value.ref());
        }
        if (InheritanceUtil.isInheritor(cls, CommonClassNames.JAVA_LANG_ITERABLE)) {
            return arrayOf(map(PsiUtil.substituteTypeParameter(type, CommonClassNames.JAVA_LANG_ITERABLE, 0, false)));
        }
        if (isDto(cls)) {
            var dto = dto(cls);
            return new TsType(TsKind.OBJECT, dto.name(), dto);
        }
        return TsType.UNKNOWN;
    }

    private Dto dto(PsiClass cls) {
        var key = cls.getQualifiedName();
        var cached = dtos.get(key);
        if (cached != null) return cached;

        var dto = new Dto(cls.getName(), key, SmartPointerManager.createPointer(cls));
        dtos.put(key, dto); // register before resolving fields → cycles terminate

        if (cls.isRecord()) {
            for (var component : cls.getRecordComponents()) {
                if (isJsonIgnored(component)) continue;
                dto.fields().add(field(component, component.getType()));
            }
        } else {
            for (var field : cls.getAllFields()) {
                if (field.hasModifierProperty(PsiModifier.STATIC) || field.hasModifierProperty(PsiModifier.TRANSIENT)) continue;
                if (isJsonIgnored(field)) continue;
                var owner = field.getContainingClass();
                if (owner != null && !isDto(owner)) continue;
                dto.fields().add(field(field, field.getType()));
            }
        }
        return dto;
    }

    private DtoField field(PsiModifierListOwner owner, PsiType type) {
        var name = ((PsiNamedElement) owner).getName();
        var jsonProperty = owner.getAnnotation("com.fasterxml.jackson.annotation.JsonProperty");
        if (jsonProperty != null) {
            var renamed = Annotations.stringValue(jsonProperty.findDeclaredAttributeValue("value"));
            if (renamed != null && !renamed.isEmpty()) name = renamed;
        }
        return new DtoField(name, type.getPresentableText(), map(type));
    }

    private static boolean isJsonIgnored(PsiModifierListOwner owner) {
        return owner.hasAnnotation("com.fasterxml.jackson.annotation.JsonIgnore");
    }

    private static boolean isDto(PsiClass cls) {
        if (cls instanceof PsiTypeParameter || cls instanceof PsiCompiledElement) return false;
        if (cls.isEnum() || cls.isAnnotationType()) return false;
        var name = cls.getQualifiedName();
        return name != null && FOREIGN_PACKAGES.stream().noneMatch(name::startsWith);
    }

    private static TsType enumType(PsiClass cls) {
        var constants = Arrays.stream(cls.getFields())
                .filter(PsiEnumConstant.class::isInstance)
                .map(f -> "'" + f.getName() + "'")
                .toList();
        if (constants.isEmpty() || constants.size() > 12) return TsType.STRING;
        return new TsType(TsKind.STRING, constants.stream().collect(Collectors.joining(" | ")), null);
    }

    private static TsType arrayOf(TsType element) {
        var text = element.text().contains(" ") ? "(" + element.text() + ")[]" : element.text() + "[]";
        return new TsType(TsKind.ARRAY, text, element.ref());
    }

    private static PsiType firstParameter(PsiClassType type) {
        var parameters = type.getParameters();
        if (parameters.length == 0) return null;
        return parameters[0] instanceof PsiWildcardType wildcard ? wildcard.getBound() : parameters[0];
    }
}
