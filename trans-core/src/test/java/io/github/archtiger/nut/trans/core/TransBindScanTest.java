package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.MutableValue;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    // 集合容器 origin：翻译是一对一单值，字段本身为 List 即抛
    public static class CollectionOrigin implements Translatable {
        public List<Integer> code = List.of(1);
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public String text;
    }

    // 集合容器 target：标注字段本身为 List 即抛
    public static class CollectionTarget implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public List<String> text;
    }

    // 嵌套泛型 T：MutableValue<List<String>> 即抛
    public static class NestedGenericValue implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public final MutableValue<List<String>> text = new MutableValue<>();
    }

    // 抽象基类 MutableValue<T>，子类参数化为 Integer：T 应沿继承链解析成 Integer，类型校验生效
    public abstract static class AbstractBase<T> implements Translatable {
        public T code;
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public String text;
    }

    public static class IntegerChild extends AbstractBase<Integer> {
    }

    // 抽象基类 MutableValue<T>，子类参数化为 String：T 解析成 String 后与 K=Integer 不兼容即抛
    public abstract static class ContainerBase<T> implements Translatable {
        public final MutableValue<T> code = new MutableValue<>();
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public String text;
    }

    public static class StringChild extends ContainerBase<String> {
    }

    // 抽象基类 T code 经 raw 子类实现：T 未绑定，有效值类型解不出具体 Class 即抛
    public abstract static class UnboundBase<T> implements Translatable {
        public T code;
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public String text;
    }

    public static class RawChild extends UnboundBase {
    }

    // 非 MutableValue 的参数化字段不拆泛型实参：origin 类型即 AtomicReference，与 K=Integer 不兼容
    public static class ParameterizedOrigin implements Translatable {
        public AtomicReference<Integer> code = new AtomicReference<>(1);
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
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

    // TC-EXEC-074: origin 为集合容器即抛声明非法
    @Test
    void collectionOrigin_rejected() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new CollectionOrigin()));
        assertTrue(e.getMessage().contains("must not be a collection container"), e.getMessage());
    }

    // TC-EXEC-078: target 为集合容器即抛声明非法
    @Test
    void collectionTarget_rejected() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new CollectionTarget()));
        assertTrue(e.getMessage().contains("must not be a collection container"), e.getMessage());
    }

    // TC-EXEC-075: MutableValue<T> 的 T 为嵌套参数化类型即抛声明非法
    @Test
    void nestedGenericValue_rejected() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new NestedGenericValue()));
        assertTrue(e.getMessage().contains("concrete single value type"), e.getMessage());
    }

    // TC-EXEC-076: 抽象基类字段 T 沿继承链解析成实参，类型校验按实参生效
    @Test
    void abstractBaseTypeVariable_resolvedToActual() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        // IntegerChild.code = Integer，与 K=Integer 兼容，翻译生效（code=4 → text="T4"）
        final IntegerChild bean = new IntegerChild();
        bean.code = 4;
        TransKit.apply(bean);
        assertEquals("T4", bean.text);
    }

    // TC-EXEC-077: MutableValue<T> 的 T 沿继承链解析成 String，与 K=Integer 不兼容即抛
    @Test
    void containerBaseTypeVariable_mismatch_throws() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new StringChild()));
        assertTrue(e.getMessage().contains("does not match resolver key type"), e.getMessage());
    }

    // TC-EXEC-085: 非 MutableValue 的参数化字段不拆实参，origin 类型即原始类型，声明期抛类型不匹配
    @Test
    void parameterizedOrigin_keepsRawType_rejected() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new ParameterizedOrigin()));
        assertTrue(e.getMessage().contains("does not match resolver key type"), e.getMessage());
        assertTrue(e.getMessage().contains("AtomicReference"), e.getMessage());
    }

    // TC-EXEC-086: 普通类型变量字段解不出具体 Class（raw 子类）即抛声明非法
    @Test
    void unboundTypeVariable_rejected() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new RawChild()));
        assertTrue(e.getMessage().contains("without a concrete single value type"), e.getMessage());
    }
}
