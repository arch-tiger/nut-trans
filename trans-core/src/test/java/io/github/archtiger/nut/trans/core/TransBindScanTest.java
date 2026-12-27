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
    // 注解恒标在被写入的字段上（正向为译文字段）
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

    // MutableValue 的 T 为数组：字段类型是 MutableValue，但有效值类型是数组，仍属集合容器
    public static class MutableValueArrayValue implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public final MutableValue<String[]> text = new MutableValue<>();
    }

    // 类型变量字段 T 归一为数组或参数化 List，有效值类型均为集合容器
    public abstract static class TypeVariableBase<T> implements Translatable {
        public T code;
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public String text;
    }

    public static class ArrayBoundChild extends TypeVariableBase<String[]> {
    }

    public static class ListBoundChild extends TypeVariableBase<List<Integer>> {
    }

    // 抽象基类类型变量字段 T code，子类参数化为 Integer：T 应沿继承链解析成 Integer，类型校验生效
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

    // 普通 final 译文字段：非 MutableValue 容器，final 不可写，构建期取 setter 索引为 -1 即抛
    public static class FinalTarget implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public final String text = "final";
    }

    // 父类有可写同名字段、子类 final 遮蔽它：按声明 Field 取 setter 索引为 -1 即抛，
    // 不再回退写到父类可写同名槽位（原「读子类、写父类」静默写错字段场景）
    public static class ShadowParentTarget {
        public Integer code = 1;
        public String text = "父类原值";
    }

    public static class ShadowChildTarget extends ShadowParentTarget implements Translatable {
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public final String text = "子类原值";
    }

    // 父类声明带注解，子类仅以无注解同名字段遮蔽 target：父类声明仍生效
    public static class PlainShadowParent {
        public Integer code = 5;
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public String text;
    }

    public static class PlainShadowChild extends PlainShadowParent implements Translatable {
        public String text = "子类原值";
    }

    // 父类声明的 from 指向子类字段：只沿声明类向上查找，不下沉到子类
    public static class ParentFromChildBase implements Translatable {
        @TransBind(from = "childCode", resolver = AnnotatedResolver.class)
        public String text;
    }

    public static class ParentFromChildChild extends ParentFromChildBase {
        public Integer childCode = 7;
    }

    // 子类 static 同名字段不参与扫描与遮蔽，父类实例字段的 @TransBind 声明仍生效
    public static class StaticShadowParent {
        public Integer code = 5;
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public String text;
    }

    public static class StaticShadowChild extends StaticShadowParent implements Translatable {
        static Integer code = 7;
        static String text = "子类静态原值";
    }

    // 子类 static code 遮蔽父类实例 code，注解标在子类实例字段上：from 跳过 static 命中父类实例字段
    public static class StaticOriginShadowParent {
        public Integer code = 5;
    }

    public static class StaticOriginShadowChild extends StaticOriginShadowParent implements Translatable {
        static Integer code = 7;
        @TransBind(from = "code", resolver = AnnotatedResolver.class)
        public String text;
    }

    // final 码值字段（origin）：final 字段可读不可写，正向翻译只读 origin 不写它，应正常生效
    public static class FinalOrigin implements Translatable {
        public final Integer code = 1;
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

    // TC-EXEC-040: 子类同名字段遮蔽，声明期 from 从标注字段声明类向上命中哪个 Field 运行期就读哪个
    @Test
    void scan_childField_shadowsParent() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);

        final ShadowChild instance = new ShadowChild();
        TransKit.apply(instance);
        // childText 注解标在 ShadowChild：from=code 从 ShadowChild 向上命中子类自己的 code=6 → 读 6
        // baseText 注解标在 ShadowBase：from=code 从 ShadowBase 向上命中父类的 code=5 → 读 5
        // 运行期按声明 Field 精确取索引，不再按名回退到子类遮蔽槽位
        assertEquals("T6", instance.childText);
        assertEquals("T5", instance.baseText);   // 继承来的 target 注解也生效，但读父类 code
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

    // TC-EXEC-087: 普通 final 译文字段不可写，按声明 Field 取 setter 索引为 -1 即抛
    @Test
    void finalTarget_notWritable_rejected() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new FinalTarget()));
        assertTrue(e.getMessage().contains("not writable"), e.getMessage());
        assertTrue(e.getMessage().contains("text"), e.getMessage());
    }

    // TC-EXEC-089: 子类 final 译文字段遮蔽父类可写同名字段——抛不可写，不回退写到父类槽位
    @Test
    void shadowedFinalTarget_notWritable_rejected() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final ShadowChildTarget bean = new ShadowChildTarget();
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(bean));
        assertTrue(e.getMessage().contains("not writable"), e.getMessage());
        // 关键：父类可写同名字段未被写入，仍保持原值
        assertEquals("父类原值", ((ShadowParentTarget) bean).text);
        assertEquals("子类原值", bean.text);
    }

    // TC-EXEC-088: final 码值字段（origin）正向只读不写，翻译正常生效
    @Test
    void finalOrigin_readsNormally() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final FinalOrigin bean = new FinalOrigin();
        TransKit.apply(bean);
        assertEquals("T1", bean.text);
    }

    // TC-EXEC-097: 子类无注解同名字段不遮蔽父类 @TransBind 声明
    @Test
    void scan_unannotatedChildSameNameTarget_parentDeclarationApplies() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final PlainShadowChild bean = new PlainShadowChild();
        TransKit.apply(bean);
        assertEquals("T5", ((PlainShadowParent) bean).text);
        assertEquals("子类原值", bean.text);
    }

    // TC-EXEC-098: 父类声明的 from 不下沉到子类字段
    @Test
    void scan_fromInChildNotReachableFromParent_throws() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new ParentFromChildChild()));
        assertTrue(e.getMessage().contains("not reachable"), e.getMessage());
    }

    // TC-EXEC-099: MutableValue<T> 的 T 为数组即抛（有效值类型为集合容器）
    @Test
    void mutableValueArrayValue_rejected() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new MutableValueArrayValue()));
        assertTrue(e.getMessage().contains("must not be a collection container"), e.getMessage());
    }

    // TC-EXEC-100: 类型变量字段归一为数组即抛
    @Test
    void typeVariableArrayBound_rejected() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new ArrayBoundChild()));
        assertTrue(e.getMessage().contains("must not be a collection container"), e.getMessage());
    }

    // TC-EXEC-101: 类型变量字段归一为参数化 List（原始类型 List）即抛
    @Test
    void typeVariableListBound_rejected() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new ListBoundChild()));
        assertTrue(e.getMessage().contains("must not be a collection container"), e.getMessage());
    }

    // TC-EXEC-103: 子类 static 同名字段不参与扫描与遮蔽，父类实例字段声明仍生效
    @Test
    void scan_staticChildSameNameFields_ignored() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final StaticShadowChild bean = new StaticShadowChild();
        TransKit.apply(bean);
        assertEquals("T5", ((StaticShadowParent) bean).text);
        assertEquals("子类静态原值", StaticShadowChild.text);
    }

    // TC-EXEC-104: from 查找跳过子类 static 同名字段，命中父类实例字段
    @Test
    void scan_fromSkipsStaticField() {
        TransResolver.register(AnnotatedResolver.class, AnnotatedResolver::new);
        final StaticOriginShadowChild bean = new StaticOriginShadowChild();
        TransKit.apply(bean);
        assertEquals("T5", bean.text);
    }
}
