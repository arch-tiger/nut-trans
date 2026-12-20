package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.TransBinding;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * TC-EXEC-036 ~ 042：类级注册语义与注解扫描。
 */
class TransBindingScanTest {

    static class AnnotatedResolver implements TransResolver<Integer, String> {

        @Override
        public Map<Integer, String> resolveAll(Collection<Integer> codes) {
            final Map<Integer, String> resolved = new HashMap<>();
            for (Integer code : codes) {
                resolved.put(code, "T" + code);
            }
            return resolved;
        }

        @Override
        public Map<String, Integer> reverseResolveAll(Collection<String> values) {
            return Map.of();
        }
    }

    static class UnregisteredResolver implements TransResolver<Integer, String> {

        @Override
        public Map<Integer, String> resolveAll(Collection<Integer> codes) {
            return Map.of();
        }

        @Override
        public Map<String, Integer> reverseResolveAll(Collection<String> values) {
            return Map.of();
        }
    }

    public static class ManualDuplicate implements Translatable {
        Integer code = 1;
        String text;
    }

    public static class ManualConflict implements Translatable {
        Integer code = 1;
        String text;
        String other;
    }

    public static class MixedDeclared implements Translatable {
        @TransBinding(into = "annotatedText", resolver = AnnotatedResolver.class)
        Integer annotatedCode = 2;
        Integer manualCode = 3;
        String annotatedText;
        String manualText;
    }

    public static class AnnotatedBase {
        @TransBinding(into = "baseText", resolver = AnnotatedResolver.class)
        Integer baseCode = 4;
        String baseText;
    }

    public static class AnnotatedChild extends AnnotatedBase implements Translatable {
    }

    public static class ShadowBase {
        @TransBinding(into = "baseText", resolver = AnnotatedResolver.class)
        Integer code = 5;
        String baseText;
    }

    public static class ShadowChild extends ShadowBase implements Translatable {
        @TransBinding(into = "childText", resolver = AnnotatedResolver.class)
        Integer code = 6;
        String childText;
    }

    public static class ManualOverAnnotation implements Translatable {
        @TransBinding(into = "text", resolver = AnnotatedResolver.class)
        Integer code = 1;
        String text;
    }

    public static class MissingResolver implements Translatable {
        @TransBinding(into = "text", resolver = UnregisteredResolver.class)
        Integer code = 1;
        String text;
    }

    @Test
    void register_duplicateOriginInList_throws() {
        final TransMeta<Integer, String> meta = new TransMeta<>(
                "code", "text", TestResolvers.forwardOnly(Map.of(1, "一")), TransPolicy.FORWARD);
        assertThrows(IllegalStateException.class,
                () -> TransRegistry.register(ManualDuplicate.class, List.of(meta, meta)));
    }

    @Test
    void register_secondTime_throws() {
        final TestResolvers.Counting resolver = TestResolvers.forwardOnly(Map.of(1, "一"));
        TransRegistry.register(ManualConflict.class, List.of(
                new TransMeta<>("code", "text", resolver, TransPolicy.FORWARD)));
        assertThrows(IllegalStateException.class, () -> TransRegistry.register(ManualConflict.class, List.of(
                new TransMeta<>("code", "other", resolver, TransPolicy.FORWARD))));
    }

    @Test
    void scan_manualRegisteredClass_skipsAnnotations() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        TransRegistry.register(MixedDeclared.class, List.of(new TransMeta<>(
                "manualCode", "manualText", TestResolvers.forwardOnly(Map.of(3, "手动")), TransPolicy.FORWARD)));

        final MixedDeclared instance = new MixedDeclared();
        TransKit.apply(instance);
        assertEquals("手动", instance.manualText);
        assertNull(instance.annotatedText);
    }

    @Test
    void scan_parentField_applies() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);

        final AnnotatedChild instance = new AnnotatedChild();
        TransKit.apply(instance);
        assertEquals("T4", instance.baseText);
    }

    @Test
    void scan_childField_shadowsParent() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);

        final ShadowChild instance = new ShadowChild();
        TransKit.apply(instance);
        assertEquals("T6", instance.childText);
        assertNull(instance.baseText);
    }

    @Test
    void scan_manualRegisteredClass_annotationIgnored() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        TransRegistry.register(ManualOverAnnotation.class, List.of(new TransMeta<>(
                "code", "text", TestResolvers.forwardOnly(Map.of(1, "一")), TransPolicy.FORWARD)));

        final ManualOverAnnotation instance = new ManualOverAnnotation();
        TransKit.apply(instance);
        assertEquals("一", instance.text);
    }

    @Test
    void scan_resolverNotRegistered_throws() {
        assertThrows(IllegalStateException.class, () -> TransKit.apply(new MissingResolver()));
    }
}
