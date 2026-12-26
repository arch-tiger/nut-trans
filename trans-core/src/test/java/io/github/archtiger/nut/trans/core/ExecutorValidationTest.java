package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.MutableValue;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.decl.TransDeclarationRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 构建期声明校验的回归用例。
 */
class ExecutorValidationTest {

    @BeforeAll
    static void register() {
        TestResolvers.ensureRegistered();
        TransResolver.register(ObjectValueResolver.class, ObjectValueResolver::new);
    }

    public static class CrossRead implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Empty.class)
        public String text = "已支付";
        @TransBind(from = "text", resolver = TestResolvers.StringKey.class)
        public String label;
    }

    public static class SameField implements Translatable {
        @TransBind(from = "text", resolver = TestResolvers.StringKey.class)
        public String text = "t";
    }

    public static class RevFinalOrigin implements Translatable {
        public final Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Empty.class, reverse = true)
        public String text = "已支付";
    }

    public static class FinalTarget implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Empty.class)
        public final String text = "";
    }

    public static class NoOrigin implements Translatable {
        public Integer code = 1;
        @TransBind(from = "missing", resolver = TestResolvers.Empty.class)
        public String text;
    }

    public static class EmptyFrom implements Translatable {
        public Integer code = 1;
        @TransBind(from = "", resolver = TestResolvers.Empty.class)
        public String text;
    }

    public static class BlankFrom implements Translatable {
        public Integer code = 1;
        @TransBind(from = "   ", resolver = TestResolvers.Empty.class)
        public String text;
    }

    // 正向与反向声明共享同一写字段
    public static class DuplicateWrite implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Empty.class)
        public String text;
        @TransBind(from = "text", resolver = TestResolvers.StringKey.class, reverse = true)
        public String other;
    }

    // @TransBind 标在 static 字段
    public static class StaticTarget implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Empty.class)
        static String text;
    }

    // from 指向 static 字段
    public static class OriginStatic implements Translatable {
        static Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Empty.class)
        public String text;
    }

    // origin 字段类型与解析器 K 不兼容
    public static class IncompatibleKey implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.StringKey.class)
        public String text;
    }

    // 基本类型字段与装箱类型解析器互认：int 码值 + Integer/String 声明正常回填
    public static class PrimitiveOrigin implements Translatable {
        public int code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public String text;
    }

    // 反向写基本类型码值字段：译文 text → int 码值 code，回填时把装箱 Integer 拆箱写入基本类型 origin
    public static class PrimitiveReverseOrigin implements Translatable {
        public int code;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class, reverse = true)
        public String text = "已支付";
    }

    // 反向写 boolean 基本类型码值字段：译文 text → boolean active，回填时把装箱 Boolean 拆箱
    public static class BooleanReverseOrigin implements Translatable {
        public boolean active;
        @TransBind(from = "active", resolver = TestResolvers.BoolReverse.class, reverse = true)
        public String text = "yes";
    }

    // TC-EXEC-002: 一条声明写、另一条读同一字段
    @Test
    void crossReadAndWrite_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new CrossRead()));
        assertTrue(e.getMessage().contains("read by another"), e.getMessage());
    }

    // TC-EXEC-003: 码值字段与目标字段相同
    @Test
    void sameOriginAndTarget_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new SameField()));
        assertTrue(e.getMessage().contains("Origin and target must differ"), e.getMessage());
    }

    // TC-EXEC-004: 反向的码值字段为 final
    @Test
    void reverseWithFinalOrigin_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new RevFinalOrigin()));
        assertTrue(e.getMessage().contains("Origin field code not writable"), e.getMessage());
    }

    // TC-EXEC-005: 目标字段为 final
    @Test
    void finalTarget_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new FinalTarget()));
        assertTrue(e.getMessage().contains("Target field text not writable"), e.getMessage());
    }

    // TC-EXEC-006: 码值字段不存在
    @Test
    void missingOrigin_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new NoOrigin()));
        assertTrue(e.getMessage().contains("not reachable"), e.getMessage());
    }

    // TC-EXEC-057: from 为空字符串
    @Test
    void emptyFrom_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new EmptyFrom()));
        assertTrue(e.getMessage().contains("from must not be blank"), e.getMessage());
    }

    // TC-EXEC-058: from 为空白字符串
    @Test
    void blankFrom_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new BlankFrom()));
        assertTrue(e.getMessage().contains("from must not be blank"), e.getMessage());
    }

    // TC-EXEC-059: @TransBind 标在 static 字段
    @Test
    void staticTarget_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new StaticTarget()));
        assertTrue(e.getMessage().contains("must not be static"), e.getMessage());
    }

    // TC-EXEC-090: from 指向 static 字段
    @Test
    void staticOrigin_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new OriginStatic()));
        assertTrue(e.getMessage().contains("Origin field code") && e.getMessage().contains("must not be static"),
                e.getMessage());
    }

    // TC-EXEC-061: 同一写字段被两条声明共享
    @Test
    void duplicateWriteTarget_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new DuplicateWrite()));
        assertTrue(e.getMessage().contains("written by more than one declaration"), e.getMessage());
    }

    // TC-EXEC-062: origin 字段类型不兼容解析器 K
    @Test
    void incompatibleOriginType_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new IncompatibleKey()));
        assertTrue(e.getMessage().contains("does not match resolver key type java.lang.String"), e.getMessage());
    }

    // TC-EXEC-071: 基本类型字段与装箱类型解析器互认
    @Test
    void primitiveOrigin_compatibleAndBackfilled() {
        final PrimitiveOrigin bean = new PrimitiveOrigin();
        TransKit.apply(bean);
        assertTrue(bean.code == 1);
        assertTrue("已支付".equals(bean.text), bean.text);
    }

    // TC-EXEC-072: 反向写基本类型码值字段，回填拆箱装箱值
    @Test
    void primitiveReverseOrigin_unboxedOnBackfill() {
        final PrimitiveReverseOrigin bean = new PrimitiveReverseOrigin();
        TransKit.apply(bean);
        assertTrue(bean.code == 1, "code should be backfilled to 1, got " + bean.code);
    }

    // TC-EXEC-073: 反向写 boolean 基本类型码值字段，回填拆箱 Boolean
    @Test
    void booleanReverseOrigin_unboxedOnBackfill() {
        final BooleanReverseOrigin bean = new BooleanReverseOrigin();
        TransKit.apply(bean);
        assertTrue(bean.active, "active should be backfilled to true, got " + bean.active);
    }

    // 严格匹配：Object 字段不放行，声明缓存首次构建即校验
    public static class ObjectOrigin implements Translatable {
        public Object code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public String text;
    }

    // 严格匹配：反向 origin 为 Object 同样不放行
    public static class ReverseObjectOrigin implements Translatable {
        public Object code;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class, reverse = true)
        public String text = "已支付";
    }

    // 严格匹配：V 为 String、target 为父类型 CharSequence 不放行
    public static class SupertypeTarget implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public CharSequence text;
    }

    // 严格匹配：解析器 K/V 为 Object 时，仅双方均为 Object 放行
    static class ObjectValueResolver implements TransResolver<Object, Object> {
        @Override
        public Map<Object, Object> resolveAll(Collection<Object> codes) {
            return Map.of(1, "已支付");
        }
    }

    public static class ObjectValueTarget implements Translatable {
        public Object code = 1;
        @TransBind(from = "code", resolver = ObjectValueResolver.class)
        public Object text;
    }

    public static class ObjectResolverStringTarget implements Translatable {
        public Object code = 1;
        @TransBind(from = "code", resolver = ObjectValueResolver.class)
        public String text;
    }

    public static class ObjectValueContainerTarget implements Translatable {
        public Object code = 1;
        @TransBind(from = "code", resolver = ObjectValueResolver.class)
        public final MutableValue<Object> text = new MutableValue<>();
    }

    static abstract class GenericContainerBase<T> implements Translatable {
        public Object code = 1;
        @TransBind(from = "code", resolver = ObjectValueResolver.class)
        public final MutableValue<T> text = new MutableValue<>();
    }

    public static class ObjectBoundContainerTarget extends GenericContainerBase<Object> {
    }

    // TC-EXEC-078: 声明缓存期即拒绝 Object 字段
    @Test
    void objectOrigin_rejectedAtDeclarationCache() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransDeclarationRegistry.get(ObjectOrigin.class));
        assertTrue(e.getMessage().contains("does not match resolver key type java.lang.Integer"), e.getMessage());
    }

    // TC-EXEC-079: 反向 origin 为 Object 同样拒绝
    @Test
    void reverseObjectOrigin_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new ReverseObjectOrigin()));
        assertTrue(e.getMessage().contains("does not match resolver key type java.lang.Integer"), e.getMessage());
    }

    // TC-EXEC-080: 目标字段为解析器 V 的父类型不放行
    @Test
    void supertypeTarget_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new SupertypeTarget()));
        assertTrue(e.getMessage().contains("does not match resolver value type java.lang.String"), e.getMessage());
    }

    // TC-EXEC-081: 解析器 K/V 为 Object 且字段同为 Object 时放行
    @Test
    void objectResolverWithObjectFields_accepted() {
        final ObjectValueTarget bean = new ObjectValueTarget();
        TransKit.apply(bean);
        assertTrue("已支付".equals(bean.text), String.valueOf(bean.text));
    }

    // TC-EXEC-082: 解析器 K/V 为 Object 但目标字段为具体类型时拒绝
    @Test
    void objectResolverWithConcreteField_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new ObjectResolverStringTarget()));
        assertTrue(e.getMessage().contains("does not match resolver value type java.lang.Object"), e.getMessage());
    }

    // TC-EXEC-083: 显式 MutableValue<Object> 与解析器 V=Object 匹配
    @Test
    void objectResolverWithObjectContainer_accepted() {
        final ObjectValueContainerTarget bean = new ObjectValueContainerTarget();
        TransKit.apply(bean);
        assertTrue("已支付".equals(bean.text.get()), String.valueOf(bean.text.get()));
    }

    // TC-EXEC-084: MutableValue<T> 的 T 绑定到 Object 时与解析器 V=Object 匹配
    @Test
    void objectBoundTypeVariableContainer_accepted() {
        final ObjectBoundContainerTarget bean = new ObjectBoundContainerTarget();
        TransKit.apply(bean);
        assertTrue("已支付".equals(bean.text.get()), String.valueOf(bean.text.get()));
    }
}
