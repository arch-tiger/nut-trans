package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.TransDeclaration;
import io.github.archtiger.nut.trans.core.internal.TransDeclarationRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 批量入口的回归用例：解析次数、空值处理、未注册类型、同类复用与多解析器隔离。
 */
class TransKitBatchTest {

    public static class BatchBean implements Translatable {
        Integer code;
        String text;
    }

    public static class Unregistered implements Translatable {
        Integer code = 1;
        String text;
    }

    public static class RepeatBean implements Translatable {
        Integer code;
        String text;
    }

    public static class TwoFieldBean implements Translatable {
        Integer code = 1;
        Integer other = 2;
        String text;
        String label;
    }

    @BeforeAll
    static void register() {
        TransDeclarationRegistry.register(BatchBean.class, List.of(
                new TransDeclaration("code", "text", TestResolvers.BATCH, TransPolicy.FORWARD)));
        TransDeclarationRegistry.register(RepeatBean.class, List.of(
                new TransDeclaration("code", "text", TestResolvers.BATCH, TransPolicy.FORWARD)));
        TransDeclarationRegistry.register(TwoFieldBean.class, List.of(
                new TransDeclaration("code", "text", TestResolvers.BATCH, TransPolicy.FORWARD),
                new TransDeclaration("other", "label", TestResolvers.SECOND, TransPolicy.FORWARD)));
    }

    private static BatchBean bean(int code) {
        final BatchBean bean = new BatchBean();
        bean.code = code;
        return bean;
    }

    @Test
    void batch_resolvesOncePerDirection() {
        final List<BatchBean> beans = Arrays.asList(bean(1), bean(2), bean(2));
        final TestResolvers.Counting resolver = TestResolvers.of(TestResolvers.BATCH);
        final int beforeCalls = resolver.forwardCalls.get();
        final int beforeKeys = resolver.forwardKeys.get();

        TransKit.applyAll(beans);

        assertEquals(beforeCalls + 1, resolver.forwardCalls.get(), "一批任务只应调用一次 resolveAll");
        assertEquals(beforeKeys + 2, resolver.forwardKeys.get(), "待解析键应按 equals 去重");
        assertEquals("已支付", beans.get(0).text);
        assertEquals("未知", beans.get(1).text);
        assertEquals("未知", beans.get(2).text);
    }

    @Test
    void emptyOrNullCollection_zeroAction() {
        TransKit.applyAll(Collections.<Translatable>emptyList());
        TransKit.applyAll((List<Translatable>) null);
    }

    @Test
    void nullElement_skipped() {
        final BatchBean bean = bean(1);

        TransKit.applyAll(Arrays.asList(null, bean));

        assertEquals("已支付", bean.text);
    }

    @Test
    void singleEntry_equalsBatchOfOne() {
        final BatchBean single = bean(1);
        final BatchBean batched = bean(2);

        TransKit.apply(single);
        TransKit.applyAll(List.of(batched));

        assertEquals("已支付", single.text);
        assertEquals("未知", batched.text);
    }

    @Test
    void unregisteredType_zeroAction() {
        final Unregistered bean = new Unregistered();

        TransKit.apply(bean);

        assertNull(bean.text);
    }

    @Test
    void sameClassBatch_eachTranslatedByOwnValue() {
        final RepeatBean first = new RepeatBean();
        first.code = 1;
        final RepeatBean second = new RepeatBean();
        second.code = 2;
        final RepeatBean third = new RepeatBean();
        third.code = 1;

        TransKit.applyAll(Arrays.asList(first, second, third));

        assertEquals("已支付", first.text);
        assertEquals("未知", second.text);
        assertEquals("已支付", third.text, "连续同类对象复用执行器后仍按各自码值取值");
    }

    @Test
    void twoResolversInOneTask_keepOwnTables() {
        final TwoFieldBean bean = new TwoFieldBean();

        TransKit.apply(bean);

        assertEquals("已支付", bean.text, "码值 1 由第一个解析器翻译");
        assertEquals("乙", bean.label, "码值 2 由第二个解析器翻译，互不串表");
    }
}
