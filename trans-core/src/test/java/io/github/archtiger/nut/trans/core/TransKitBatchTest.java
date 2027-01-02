package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.MutableValue;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 批量入口的回归用例：解析次数、空值处理、未注册类型、同类复用与多解析器隔离。
 */
class TransKitBatchTest {

    public static class BatchBean implements Translatable {
        public Integer code;
        @TransBind(from = "code", resolver = TestResolvers.Batch.class)
        public String text;
    }

    public static class Unregistered implements Translatable {
        public Integer code = 1;
        public String text;
    }

    public static class RepeatBean implements Translatable {
        public Integer code;
        @TransBind(from = "code", resolver = TestResolvers.Batch.class)
        public String text;
    }

    public static class TwoFieldBean implements Translatable {
        public Integer code = 1;
        public Integer other = 2;
        @TransBind(from = "code", resolver = TestResolvers.Batch.class)
        public String text;
        @TransBind(from = "other", resolver = TestResolvers.Second.class)
        public String label;
    }

    // 未参数化解析器：K/V 为 Object，与具体字段类型不匹配
    @SuppressWarnings("rawtypes")
    public static class RawResolver implements TransResolver {
        @Override
        public Map resolveAll(Collection codes) {
            return codes.contains(1) ? Map.of(1, "已支付") : Map.of();
        }
    }

    public static class RawResolverBean implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = RawResolver.class)
        public String text;
    }

    public static class NullForwardResolver implements TransResolver<Integer, String> {
        @Override
        public Map<Integer, String> resolveAll(Collection<Integer> codes) {
            return null;
        }
    }

    public static class NullForwardBean implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = NullForwardResolver.class)
        public String text = "原值";
    }

    public static class NullReverseResolver implements TransResolver<Integer, String> {
        @Override
        public Map<Integer, String> resolveAll(Collection<Integer> codes) {
            return Map.of();
        }

        @Override
        public Map<String, Integer> reverseResolveAll(Collection<String> values) {
            return null;
        }
    }

    public static class NullReverseBean implements Translatable {
        @TransBind(from = "text", resolver = NullReverseResolver.class, reverse = true)
        public Integer code = 9;
        public String text = "已支付";
    }

    public static class EmptyForwardResolver implements TransResolver<Integer, String> {
        @Override
        public Map<Integer, String> resolveAll(Collection<Integer> codes) {
            return Map.of();
        }
    }

    public static class EmptyForwardBean implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = EmptyForwardResolver.class)
        public String text = "原值";
    }

    public record ImportDto(
            @TransBind(from = "statusText", resolver = TestResolvers.Forward.class, reverse = true)
            MutableValue<Integer> code,
            String statusText
    ) implements Translatable {
    }

    static {
        TestResolvers.ensureRegistered();
        TransResolver.register(RawResolver.class, RawResolver::new);
        TransResolver.register(NullForwardResolver.class, NullForwardResolver::new);
        TransResolver.register(NullReverseResolver.class, NullReverseResolver::new);
        TransResolver.register(EmptyForwardResolver.class, EmptyForwardResolver::new);
    }

    /**
     * 确保本类与共享夹具的解析器已注册；注解里的 Class 字面量不触发静态初始化，需显式调用。
     */
    static void ensureRegistered() {
        // 调用静态方法即触发上面的静态注册块
    }

    @BeforeAll
    static void register() {
        ensureRegistered();
    }

    private static BatchBean bean(int code) {
        final BatchBean bean = new BatchBean();
        bean.code = code;
        return bean;
    }

    // TC-EXEC-015: 每 resolver 每方向只解析一次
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

    // TC-EXEC-016: 空集合与 null 集合
    @Test
    void emptyOrNullCollection_zeroAction() {
        TransKit.applyAll(Collections.<Translatable>emptyList());
        TransKit.applyAll((List<Translatable>) null);
    }

    // TC-EXEC-017: 集合含 null 元素
    @Test
    void nullElement_skipped() {
        final BatchBean bean = bean(1);

        TransKit.applyAll(Arrays.asList(null, bean));

        assertEquals("已支付", bean.text);
    }

    // TC-EXEC-018: 单对象入口等价于单元素批量
    @Test
    void singleEntry_equalsBatchOfOne() {
        final BatchBean single = bean(1);
        final BatchBean batched = bean(2);

        TransKit.apply(single);
        TransKit.applyAll(List.of(batched));

        assertEquals("已支付", single.text);
        assertEquals("未知", batched.text);
    }

    // TC-EXEC-019: 无声明的类型
    @Test
    void unregisteredType_zeroAction() {
        final Unregistered bean = new Unregistered();

        TransKit.apply(bean);

        assertNull(bean.text);
    }

    // TC-EXEC-032: 连续同类对象各按自身码值翻译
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

    // TC-EXEC-033: 同一任务两个解析器互不串表
    @Test
    void twoResolversInOneTask_keepOwnTables() {
        final TwoFieldBean bean = new TwoFieldBean();

        TransKit.apply(bean);

        assertEquals("已支付", bean.text, "码值 1 由第一个解析器翻译");
        assertEquals("乙", bean.label, "码值 2 由第二个解析器翻译，互不串表");
    }

    // TC-EXEC-066: apply(null) 与 applyDeep(null) 零动作
    @Test
    void nullSingleAndRoot_zeroAction() {
        final TestResolvers.Counting resolver = TestResolvers.of(TestResolvers.FORWARD);
        final int before = resolver.forwardCalls.get();

        TransKit.apply(null);
        TransKit.applyDeep(null);

        assertEquals(before, resolver.forwardCalls.get());
    }

    // TC-EXEC-068: 未参数化解析器 K/V 为 Object，与具体字段类型严格匹配失败
    @Test
    void rawResolver_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new RawResolverBean()));
        assertTrue(e.getMessage().contains("does not match resolver key type java.lang.Object"), e.getMessage());
    }

    // TC-EXEC-091: resolveAll 返回 null 即抛 NPE，零写入
    @Test
    void nullResolveAll_throwsBeforeBackfill() {
        final NullForwardBean bean = new NullForwardBean();
        final NullPointerException e = assertThrows(NullPointerException.class, () -> TransKit.apply(bean));
        assertTrue(e.getMessage().contains("resolveAll must not return null"), e.getMessage());
        assertEquals("原值", bean.text);
    }

    // TC-EXEC-092: reverseResolveAll 返回 null 即抛 NPE，零写入
    @Test
    void nullReverseResolveAll_throwsBeforeBackfill() {
        final NullReverseBean bean = new NullReverseBean();
        final NullPointerException e = assertThrows(NullPointerException.class, () -> TransKit.apply(bean));
        assertTrue(e.getMessage().contains("reverseResolveAll must not return null"), e.getMessage());
        assertEquals(9, bean.code);
    }

    // TC-EXEC-093: resolveAll 返回空 Map 与 null 区分，静默跳过并保留原值
    @Test
    void emptyResolveAll_skipsWithoutException() {
        final EmptyForwardBean bean = new EmptyForwardBean();
        TransKit.apply(bean);
        assertEquals("原值", bean.text);
    }

    // TC-EXEC-094: 反向注解标在写入的码值字段，from 指向读取的译文字段
    @Test
    void reverseAnnotatedOnWrittenField_readsFromTranslatedField() {
        final ImportDto dto = new ImportDto(new MutableValue<>(), "已支付");
        TransKit.apply(dto);
        assertEquals(1, dto.code().get());
    }
}
