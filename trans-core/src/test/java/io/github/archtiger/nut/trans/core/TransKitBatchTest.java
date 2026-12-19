package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.policy.TransPolicy;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * TC-EXEC-015 ~ 019：批量入口的解析次数、空值处理与未注册类型。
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

    private static final TestResolvers.Counting RESOLVER =
            new TestResolvers.Counting(Map.of(1, "已支付", 2, "未知"), Map.of());

    @BeforeAll
    static void register() {
        TransRegistry.register(BatchBean.class,
                new TransMeta<Integer, String>("code", "text", RESOLVER, TransPolicy.FORWARD));
    }

    private static BatchBean bean(int code) {
        final BatchBean bean = new BatchBean();
        bean.code = code;
        return bean;
    }

    @Test
    void batch_resolvesOncePerDirection() {
        final List<BatchBean> beans = Arrays.asList(bean(1), bean(2), bean(2));
        RESOLVER.forwardCalls.set(0);
        RESOLVER.forwardKeys.set(0);

        TransKit.applyAll(beans);

        assertEquals(1, RESOLVER.forwardCalls.get(), "一批任务只应调用一次 resolveAll");
        assertEquals(2, RESOLVER.forwardKeys.get(), "待解析键应按 equals 去重");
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
}
