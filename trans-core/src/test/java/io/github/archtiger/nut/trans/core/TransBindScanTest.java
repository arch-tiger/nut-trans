package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 注解扫描语义。
 */
class TransBindScanTest {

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

    // 码值和译文都在基类，子类继承 Translatable，翻译应生效
    public static class AnnotatedBase {
        public Integer baseCode = 4;
        @TransBind(from = "baseCode", resolver = AnnotatedResolver.class)
        public String baseText;
    }

    public static class AnnotatedChild extends AnnotatedBase implements Translatable {
    }

    // 基类有自己的码值+译文，子类遮蔽码值且有自己的译文
    // 注解永远标在译文字段（target）上
    public static class ShadowBase {
        public Integer code = 5;
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public String baseText;
    }

    public static class ShadowChild extends ShadowBase implements Translatable {
        Integer code = 6;   // 遮蔽基类 code
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        String childText;   // 自己的译文目标
    }

    public static class MissingResolver implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = UnregisteredResolver.class)
        public String text;
    }

    // 测试 from 字段不在继承链上：应快速失败
    public static class MissingFromField implements Translatable {
        @TransBind(from = "nonExistent", resolver = AnnotatedResolver.class)
        public String text;
    }

    // TC-EXEC-039: 父类注解字段生效
    @Test
    void scan_parentField_applies() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);

        final AnnotatedChild instance = new AnnotatedChild();
        TransKit.apply(instance);
        assertEquals("T4", instance.baseText);
    }

    // TC-EXEC-040: 子类同名字段遮蔽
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

    // TC-EXEC-041: 注解解析器未注册即抛
    @Test
    void scan_resolverNotRegistered_throws() {
        assertThrows(IllegalStateException.class, () -> TransKit.apply(new MissingResolver()));
    }

    // TC-EXEC-070: 来源字段沿继承链不可达（注解扫描路径）
    @Test
    void scan_fromFieldMissingInHierarchy_throws() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        assertThrows(IllegalStateException.class, () -> TransKit.apply(new MissingFromField()));
    }
}
