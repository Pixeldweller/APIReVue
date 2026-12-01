package com.pixeldweller.apirevue.backend;

import com.intellij.psi.*;

import java.util.ArrayList;
import java.util.List;

/** Annotation helpers that match by short name, so they work even if Spring is not resolvable. */
final class Annotations {

    private Annotations() {}

    static PsiAnnotation find(PsiModifierListOwner owner, String shortName) {
        var modifiers = owner.getModifierList();
        if (modifiers == null) return null;
        for (var annotation : modifiers.getAnnotations()) {
            if (shortName.equals(shortName(annotation))) return annotation;
        }
        return null;
    }

    static boolean has(PsiModifierListOwner owner, String shortName) {
        return find(owner, shortName) != null;
    }

    static String shortName(PsiAnnotation annotation) {
        var ref = annotation.getNameReferenceElement();
        return ref == null ? null : ref.getReferenceName();
    }

    /** Values of {@code value} / {@code path}; constants are evaluated. */
    static List<String> paths(PsiAnnotation annotation) {
        if (annotation == null) return List.of();
        for (var attribute : List.of("value", "path")) {
            var values = stringValues(annotation.findDeclaredAttributeValue(attribute));
            if (!values.isEmpty()) return values;
        }
        return List.of();
    }

    static String attribute(PsiAnnotation annotation, String... names) {
        for (var name : names) {
            var value = stringValue(annotation.findDeclaredAttributeValue(name));
            if (value != null && !value.isEmpty()) return value;
        }
        return null;
    }

    static List<String> stringValues(PsiAnnotationMemberValue value) {
        var result = new ArrayList<String>();
        if (value instanceof PsiArrayInitializerMemberValue array) {
            for (var initializer : array.getInitializers()) {
                var s = stringValue(initializer);
                if (s != null) result.add(s);
            }
        } else {
            var s = stringValue(value);
            if (s != null) result.add(s);
        }
        return result;
    }

    static String stringValue(PsiAnnotationMemberValue value) {
        if (!(value instanceof PsiExpression expression)) return null;
        var constant = JavaPsiFacade.getInstance(expression.getProject())
                .getConstantEvaluationHelper()
                .computeConstantExpression(expression);
        return constant instanceof String s ? s : null;
    }
}
