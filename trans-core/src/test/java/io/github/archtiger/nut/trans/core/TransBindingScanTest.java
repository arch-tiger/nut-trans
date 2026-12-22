package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.TransBinding;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.TransDeclaration;
import io.github.archtiger.nut.trans.core.internal.TransDeclarationRegistry;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 类级注册语义与注解扫描。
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

    // 注解标在译文字段（target）上，from 指向码值来源
    public static class MixedDeclared implements Translatable {
        Integer annotatedCode = 2;
        Integer manualCode = 3;
        @TransBinding(from = "annotatedCode", resolver = AnnotatedResolver.class)
        String annotatedText;
        String manualText;
    }

    // 码值和译文都在基类，子类继承 Translatable，翻译应生效
    public static class AnnotatedBase {
        Integer baseCode = 4;
        @TransBinding(from = "baseCode", resolver = AnnotatedResolver.class)
        String baseText;
    }

    public static class AnnotatedChild extends AnnotatedBase implements Translatable {
    }

    // 基类有自己的码值+译文，子类遮蔽码值且有自己的译文
    // 注解永远标在译文字段（target）上
    public static class ShadowBase {
        Integer code = 5;
        @TransBinding(from = "code", resolver = AnnotatedResolver.class)
        String baseText;
    }

    public static class ShadowChild extends ShadowBase implements Translatable {
        Integer code = 6;   // 遮蔽基类 code
        @TransBinding(from = "code", resolver = AnnotatedResolver.class)
        String childText;   // 自己的译文目标
    }

    public static class ManualOverAnnotation implements Translatable {
        Integer code = 1;
        @TransBinding(from = "code", resolver = AnnotatedResolver.class)
        String text;
    }

    public static class MissingResolver implements Translatable {
        Integer code = 1;
        @TransBinding(from = "code", resolver = UnregisteredResolver.class)
        String text;
    }

    // 测试 from 字段不在继承链上：应快速失败
    public static class MissingFromField implements Translatable {
        @TransBinding(from = "nonExistent", resolver = AnnotatedResolver.class)
        String text;
    }

    @Test
    void register_duplicateOriginInList_throws() {
        final TransDeclaration meta = new TransDeclaration(
                "code", "text", TestResolvers.ONE, TransPolicy.FORWARD);
        assertThrows(IllegalStateException.class,
                () -> TransDeclarationRegistry.register(ManualDuplicate.class, List.of(meta, meta)));
    }

    @Test
    void register_secondTime_throws() {
        TransDeclarationRegistry.register(ManualConflict.class, List.of(
                new TransDeclaration("code", "text", TestResolvers.ONE, TransPolicy.FORWARD)));
        assertThrows(IllegalStateException.class, () -> TransDeclarationRegistry.register(ManualConflict.class, List.of(
                new TransDeclaration("code", "other", TestResolvers.ONE, TransPolicy.FORWARD))));
    }

    @Test
    void scan_manualRegisteredClass_skipsAnnotations() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        TransDeclarationRegistry.register(MixedDeclared.class, List.of(new TransDeclaration(
                "manualCode", "manualText", TestResolvers.THREE, TransPolicy.FORWARD)));

        final MixedDeclared instance = new MixedDeclared();
        TransKit.apply(instance);
        assertEquals("手动", instance.manualText);
        assertNull(instance.annotatedText); // 有手动注册时跳过注解扫描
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
        // ShadowChild declared: code(遮蔽基类), childText(target) → 收 childText 注解
        // ShadowBase declared: code(被 shadow 跳过), baseText(target, 没被遮蔽) → 收 baseText 注解
        // 两条声明 from 都是 "code"，运行时都解析到 ShadowChild.code = 6
        assertEquals("T6", instance.childText);
        assertEquals("T6", instance.baseText);   // 继承来的 target 注解也生效
    }

    @Test
    void scan_manualRegisteredClass_annotationIgnored() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        TransDeclarationRegistry.register(ManualOverAnnotation.class, List.of(new TransDeclaration(
                "code", "text", TestResolvers.ONE, TransPolicy.FORWARD)));

        final ManualOverAnnotation instance = new ManualOverAnnotation();
        TransKit.apply(instance);
        assertEquals("一", instance.text);
    }

    @Test
    void scan_resolverNotRegistered_throws() {
        assertThrows(IllegalStateException.class, () -> TransKit.apply(new MissingResolver()));
    }

    @Test
    void scan_fromFieldMissingInHierarchy_throws() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        assertThrows(IllegalStateException.class, () -> TransKit.apply(new MissingFromField()));
    }
}
