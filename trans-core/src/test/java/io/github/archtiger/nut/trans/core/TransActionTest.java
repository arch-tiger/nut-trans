package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.Translatable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TC-EXEC-008 ~ 014：规则 5 的空字段与未命中、写入异常。
 */
class TransActionTest {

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

    @Test
    void forwardHit_writesTranslation() {
        TransRegistry.register(FwdHit.class, List.of(new TransMeta<Integer, String>("code", "text",
                TestResolvers.forwardOnly(Map.of(1, "已支付")), TransPolicy.FORWARD)));

        final FwdHit bean = new FwdHit();
        TransKit.apply(bean);

        assertEquals("已支付", bean.text);
    }

    @Test
    void forwardMiss_keepsOriginalValue() {
        TransRegistry.register(FwdMiss.class, List.of(new TransMeta<Integer, String>("code", "text",
                TestResolvers.forwardOnly(Map.of(1, "已支付")), TransPolicy.FORWARD)));

        final FwdMiss bean = new FwdMiss();
        TransKit.apply(bean);

        assertEquals("原值", bean.text);
    }

    @Test
    void forwardNullCode_skipsResolverAndValue() {
        final TestResolvers.Counting resolver = TestResolvers.forwardOnly(Map.of(1, "已支付"));
        TransRegistry.register(FwdNullCode.class, List.of(new TransMeta<Integer, String>("code", "text", resolver, TransPolicy.FORWARD)));

        final FwdNullCode bean = new FwdNullCode();
        TransKit.apply(bean);

        assertEquals("原值", bean.text);
        assertEquals(0, resolver.forwardCalls.get(), "码值为 null 时不应调用 resolver");
    }

    @Test
    void reverseHit_writesCode() {
        TransRegistry.register(RevHit.class, List.of(new TransMeta<Integer, String>("code", "text",
                new TestResolvers.Counting(Map.of(), Map.of("已支付", 1)), TransPolicy.REVERSE)));

        final RevHit bean = new RevHit();
        TransKit.apply(bean);

        assertEquals(1, bean.code);
    }

    @Test
    void reverseMiss_keepsOriginalCode() {
        TransRegistry.register(RevMiss.class, List.of(new TransMeta<Integer, String>("code", "text",
                new TestResolvers.Counting(Map.of(), Map.of("已支付", 1)), TransPolicy.REVERSE)));

        final RevMiss bean = new RevMiss();
        TransKit.apply(bean);

        assertEquals(5, bean.code);
    }

    @Test
    void reverseNullTarget_skipsResolverAndCode() {
        final TestResolvers.Counting resolver = new TestResolvers.Counting(Map.of(), Map.of("已支付", 1));
        TransRegistry.register(RevNullTarget.class, List.of(new TransMeta<Integer, String>("code", "text", resolver, TransPolicy.REVERSE)));

        final RevNullTarget bean = new RevNullTarget();
        TransKit.apply(bean);

        assertEquals(5, bean.code);
        assertEquals(0, resolver.reverseCalls.get(), "目标字段为 null 时不应调用 resolver");
    }

    @Test
    void writeTypeMismatch_reportsFieldName() {
        TransRegistry.register(TypeMismatch.class, List.of(new TransMeta<Integer, String>("code", "number", TestResolvers.forwardOnly(Map.of(1, "已支付")),
                        TransPolicy.FORWARD)));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new TypeMismatch()));
        assertTrue(e.getMessage().contains("number"), e.getMessage());
    }
}
