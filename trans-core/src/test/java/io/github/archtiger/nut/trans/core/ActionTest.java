package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.Translatable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 单对象回填的回归用例：空字段、未命中与写入异常。
 */
class ActionTest {

    @BeforeAll
    static void register() {
        TestResolvers.ensureRegistered();
    }

    public static class FwdHit implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public String text;
    }

    public static class FwdMiss implements Translatable {
        public Integer code = 9;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public String text = "原值";
    }

    public static class FwdNullCode implements Translatable {
        public Integer code = null;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public String text = "原值";
    }

    public static class RevHit implements Translatable {
        @TransBind(from = "text", resolver = TestResolvers.Reverse.class, reverse = true)
        public Integer code;
        public String text = "已支付";
    }

    public static class RevMiss implements Translatable {
        @TransBind(from = "text", resolver = TestResolvers.Reverse.class, reverse = true)
        public Integer code = 5;
        public String text = "未知";
    }

    public static class RevNullOrigin implements Translatable {
        @TransBind(from = "text", resolver = TestResolvers.Reverse.class, reverse = true)
        public Integer code = 5;
        public String text = null;
    }

    public static class TypeMismatch implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public Long number;
    }

    // 反向的读取字段（from）只需可读，final 字段不应被要求可写
    public static class RevFinalOrigin implements Translatable {
        @TransBind(from = "text", resolver = TestResolvers.Reverse.class, reverse = true)
        public Integer code;
        public final String text = "已支付";
    }

    // 子类 final 字段遮蔽父类同名字段，反向读子类槽、写码值字段
    public static class ShadowParent implements Translatable {
        public Integer code;
        public String text = "父类值";
    }

    public static class ShadowChild extends ShadowParent {
        @TransBind(from = "text", resolver = TestResolvers.ShadowReverse.class, reverse = true)
        public Integer code;
        public final String text = "子类值";
    }

    // 反向声明使用未覆盖 reverseResolveAll 的解析器
    public static class RevUnsupported implements Translatable {
        @TransBind(from = "text", resolver = TestResolvers.StringKey.class, reverse = true)
        public String code = "甲";
        public String text = "甲";
    }

    // TC-EXEC-008: 正向命中
    @Test
    void forwardHit_writesTranslation() {
        final FwdHit bean = new FwdHit();
        TransKit.apply(bean);

        assertEquals("已支付", bean.text);
    }

    // TC-EXEC-009: 正向未命中保留原值
    @Test
    void forwardMiss_keepsOriginalValue() {
        final FwdMiss bean = new FwdMiss();
        TransKit.apply(bean);

        assertEquals("原值", bean.text);
    }

    // TC-EXEC-010: 正向码值为 null
    @Test
    void forwardNullCode_skipsResolverAndValue() {
        final TestResolvers.Counting resolver = TestResolvers.of(TestResolvers.FORWARD);
        final int before = resolver.forwardCalls.get();

        final FwdNullCode bean = new FwdNullCode();
        TransKit.apply(bean);

        assertEquals("原值", bean.text);
        assertEquals(before, resolver.forwardCalls.get(), "码值为 null 时不应调用 resolver");
    }

    // TC-EXEC-011: 反向命中
    @Test
    void reverseHit_writesCode() {
        final RevHit bean = new RevHit();
        TransKit.apply(bean);

        assertEquals(1, bean.code);
    }

    // TC-EXEC-012: 反向未命中保留原码值
    @Test
    void reverseMiss_keepsOriginalCode() {
        final RevMiss bean = new RevMiss();
        TransKit.apply(bean);

        assertEquals(5, bean.code);
    }

    // TC-EXEC-013: 反向读取字段为 null
    @Test
    void reverseNullOrigin_skipsResolverAndCode() {
        final TestResolvers.Counting resolver = TestResolvers.of(TestResolvers.REVERSE);
        final int before = resolver.reverseCalls.get();

        final RevNullOrigin bean = new RevNullOrigin();
        TransKit.apply(bean);

        assertEquals(5, bean.code);
        assertEquals(before, resolver.reverseCalls.get(), "读取字段为 null 时不应调用 resolver");
    }

    // TC-EXEC-014: 写入类型不匹配
    @Test
    void writeTypeMismatch_reportsFieldName() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new TypeMismatch()));
        assertTrue(e.getMessage().contains("number"), e.getMessage());
    }

    // TC-EXEC-043: 反向的读取字段（from）为 final 仍可读
    @Test
    void reverseFinalOrigin_readsViaGetter() {
        final RevFinalOrigin bean = new RevFinalOrigin();
        TransKit.apply(bean);

        assertEquals(1, bean.code);
    }

    // TC-EXEC-044: 父子同名字段遮蔽，反向读子类 final 槽、写码值字段
    @Test
    void reverseShadowedOrigin_readsSubclassSlot() {
        final ShadowChild bean = new ShadowChild();
        TransKit.apply(bean);

        assertEquals(42, bean.code, "应读子类 final 字段的值，而非父类同名字段");
        assertEquals("父类值", ((ShadowParent) bean).text, "父类字段不被读取");
    }

    // TC-EXEC-063: 反向翻译时解析器未覆盖 reverseResolveAll
    @Test
    void reverseUnsupportedResolver_throwsUoe() {
        assertThrows(UnsupportedOperationException.class,
                () -> TransKit.apply(new RevUnsupported()));
    }
}
