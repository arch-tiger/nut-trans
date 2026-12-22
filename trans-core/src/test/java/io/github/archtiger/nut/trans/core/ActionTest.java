package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.TransDeclaration;
import io.github.archtiger.nut.trans.core.internal.TransDeclarationRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 单对象回填的回归用例：空字段、未命中与写入异常。
 */
class ActionTest {

    public static class FwdHit implements Translatable {
        Integer code = 1;
        String text;
    }

    public static class FwdMiss implements Translatable {
        Integer code = 9;
        String text = "原值";
    }

    public static class FwdNullCode implements Translatable {
        Integer code = null;
        String text = "原值";
    }

    public static class RevHit implements Translatable {
        Integer code;
        String text = "已支付";
    }

    public static class RevMiss implements Translatable {
        Integer code = 5;
        String text = "未知";
    }

    public static class RevNullTarget implements Translatable {
        Integer code = 5;
        String text = null;
    }

    public static class TypeMismatch implements Translatable {
        Integer code = 1;
        Long number;
    }

    // TC-EXEC-043: REVERSE 的 target 只需可读，final 字段不应被要求可写
    public static class RevFinalTarget implements Translatable {
        Integer code = 5;
        final String text = "已支付";
    }

    // TC-EXEC-044: 子类 final 字段遮蔽父类同名字段，REVERSE 读子类槽、写另一个码值字段
    public static class ShadowParent implements Translatable {
        Integer code;
        String text = "父类值";
    }

    public static class ShadowChild extends ShadowParent {
        final String text = "子类值";
    }

    @Test
    void forwardHit_writesTranslation() {
        TransDeclarationRegistry.register(FwdHit.class, List.of(new TransDeclaration("code", "text",
                TestResolvers.FORWARD, TransPolicy.FORWARD)));

        final FwdHit bean = new FwdHit();
        TransKit.apply(bean);

        assertEquals("已支付", bean.text);
    }

    @Test
    void forwardMiss_keepsOriginalValue() {
        TransDeclarationRegistry.register(FwdMiss.class, List.of(new TransDeclaration("code", "text",
                TestResolvers.FORWARD, TransPolicy.FORWARD)));

        final FwdMiss bean = new FwdMiss();
        TransKit.apply(bean);

        assertEquals("原值", bean.text);
    }

    @Test
    void forwardNullCode_skipsResolverAndValue() {
        final TestResolvers.Counting resolver = TestResolvers.of(TestResolvers.FORWARD);
        final int before = resolver.forwardCalls.get();
        TransDeclarationRegistry.register(FwdNullCode.class, List.of(new TransDeclaration("code", "text",
                TestResolvers.FORWARD, TransPolicy.FORWARD)));

        final FwdNullCode bean = new FwdNullCode();
        TransKit.apply(bean);

        assertEquals("原值", bean.text);
        assertEquals(before, resolver.forwardCalls.get(), "码值为 null 时不应调用 resolver");
    }

    @Test
    void reverseHit_writesCode() {
        TransDeclarationRegistry.register(RevHit.class, List.of(new TransDeclaration("code", "text",
                TestResolvers.REVERSE, TransPolicy.REVERSE)));

        final RevHit bean = new RevHit();
        TransKit.apply(bean);

        assertEquals(1, bean.code);
    }

    @Test
    void reverseMiss_keepsOriginalCode() {
        TransDeclarationRegistry.register(RevMiss.class, List.of(new TransDeclaration("code", "text",
                TestResolvers.REVERSE, TransPolicy.REVERSE)));

        final RevMiss bean = new RevMiss();
        TransKit.apply(bean);

        assertEquals(5, bean.code);
    }

    @Test
    void reverseNullTarget_skipsResolverAndCode() {
        final TestResolvers.Counting resolver = TestResolvers.of(TestResolvers.REVERSE);
        final int before = resolver.reverseCalls.get();
        TransDeclarationRegistry.register(RevNullTarget.class, List.of(new TransDeclaration("code", "text",
                TestResolvers.REVERSE, TransPolicy.REVERSE)));

        final RevNullTarget bean = new RevNullTarget();
        TransKit.apply(bean);

        assertEquals(5, bean.code);
        assertEquals(before, resolver.reverseCalls.get(), "目标字段为 null 时不应调用 resolver");
    }

    @Test
    void writeTypeMismatch_reportsFieldName() {
        TransDeclarationRegistry.register(TypeMismatch.class, List.of(new TransDeclaration("code", "number",
                TestResolvers.FORWARD, TransPolicy.FORWARD)));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new TypeMismatch()));
        assertTrue(e.getMessage().contains("number"), e.getMessage());
    }

    // TC-EXEC-043: REVERSE 的 target 为 final 仍可读
    @Test
    void reverseFinalTarget_readsViaGetter() {
        TransDeclarationRegistry.register(RevFinalTarget.class, List.of(new TransDeclaration("code", "text",
                TestResolvers.REVERSE, TransPolicy.REVERSE)));

        final RevFinalTarget bean = new RevFinalTarget();
        TransKit.apply(bean);

        assertEquals(1, bean.code);
    }

    // TC-EXEC-044: 父子同名字段遮蔽，REVERSE 读子类 final 槽、写码值字段
    @Test
    void reverseShadowedTarget_readsSubclassSlot() {
        TransDeclarationRegistry.register(ShadowChild.class, List.of(new TransDeclaration("code", "text",
                TestResolvers.SHADOW_REVERSE, TransPolicy.REVERSE)));

        final ShadowChild bean = new ShadowChild();
        TransKit.apply(bean);

        assertEquals(42, bean.code, "应读子类 final 字段的值，而非父类同名字段");
        assertEquals("父类值", ((ShadowParent) bean).text, "父类字段不被读取也不被写入");
    }
}
