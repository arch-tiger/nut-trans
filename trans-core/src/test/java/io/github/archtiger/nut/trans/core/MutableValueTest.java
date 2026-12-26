package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.MutableValue;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MutableValue 值容器的回归用例：原地回填、泛型 T 类型校验与空值跳过。
 */
class MutableValueTest {

    @BeforeAll
    static void register() {
        TestResolvers.ensureRegistered();
        TransResolver.register(TransKitBatchTest.RawResolver.class, TransKitBatchTest.RawResolver::new);
    }

    public static class ForwardContainer implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public final MutableValue<String> text = new MutableValue<>();
    }

    public static class ReverseContainer implements Translatable {
        public final MutableValue<Integer> code = new MutableValue<>();
        @TransBind(from = "code", resolver = TestResolvers.Reverse.class, forward = false)
        public String text = "已支付";
    }

    public static class OriginContainer implements Translatable {
        public final MutableValue<Integer> code = new MutableValue<>();
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public String text;
    }

    public static class TypeMismatchContainer implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public final MutableValue<Long> text = new MutableValue<>();
    }

    public static class NullContainer implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public final MutableValue<String> text = null;
    }

    public static class NullInnerValue implements Translatable {
        public Integer code = null;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public final MutableValue<String> text = new MutableValue<>();
    }

    public static class ContainerCrossRead implements Translatable {
        public final MutableValue<Integer> code = new MutableValue<>();
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public final MutableValue<String> text = new MutableValue<>();
        @TransBind(from = "text", resolver = TestResolvers.StringKey.class)
        public String label;
    }

    // TC-EXEC-069: raw type 裸用 MutableValue 即抛声明非法（T 未声明为具体单值类型）
    @SuppressWarnings("rawtypes")
    public static class RawContainer implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TransKitBatchTest.RawResolver.class)
        public final MutableValue text = new MutableValue();
    }

    // TC-EXEC-051: final MutableValue 译文字段原地回填
    @Test
    void forwardContainer_backfillsInPlace() {
        final ForwardContainer bean = new ForwardContainer();
        final MutableValue<String> container = bean.text;

        TransKit.apply(bean);

        assertEquals("已支付", bean.text.get());
        assertSame(container, bean.text);
    }

    // TC-EXEC-052: final MutableValue 码值字段反向原地回填
    @Test
    void reverseContainer_backfillsCodeInPlace() {
        final ReverseContainer bean = new ReverseContainer();
        final MutableValue<Integer> container = bean.code;

        TransKit.apply(bean);

        assertEquals(1, bean.code.get());
        assertSame(container, bean.code);
    }

    // TC-EXEC-053: MutableValue 码值字段读 get() 聚键
    @Test
    void originContainer_readsInnerValueForKey() {
        final OriginContainer bean = new OriginContainer();
        bean.code.set(1);

        TransKit.apply(bean);

        assertEquals("已支付", bean.text);
    }

    // TC-EXEC-054: 类型兼容按 T 校验
    @Test
    void containerTypeMismatch_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new TypeMismatchContainer()));
        assertTrue(e.getMessage().contains("not assignable to resolver value type java.lang.String"), e.getMessage());
        assertTrue(e.getMessage().contains("text"), e.getMessage());
    }

    // TC-EXEC-055: 空容器与空内值跳过
    @Test
    void nullContainerAndNullInnerValue_skip() {
        final TestResolvers.Counting resolver = TestResolvers.of(TestResolvers.FORWARD);
        final int before = resolver.forwardCalls.get();

        TransKit.apply(new NullContainer());
        assertEquals(before + 1, resolver.forwardCalls.get(), "空容器仍聚键，但回填跳过且不报错");

        final NullInnerValue bean = new NullInnerValue();
        TransKit.apply(bean);
        assertNull(bean.text.get());
        assertEquals(before + 1, resolver.forwardCalls.get(), "空内值不调用 resolver");
    }

    // TC-EXEC-056: 容器字段读写交叉仍被拒绝
    @Test
    void containerCrossRead_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new ContainerCrossRead()));
        assertTrue(e.getMessage().contains("read by another"), e.getMessage());
    }

    // TC-EXEC-069: raw type 裸用 MutableValue 即抛声明非法（T 未声明为具体单值类型）
    @Test
    void rawContainerType_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new RawContainer()));
        assertTrue(e.getMessage().contains("concrete single value type"), e.getMessage());
    }
}
