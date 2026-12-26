package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.Translatable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 构建期声明校验的回归用例。
 */
class ExecutorValidationTest {

    @BeforeAll
    static void register() {
        TestResolvers.ensureRegistered();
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
        @TransBind(from = "code", resolver = TestResolvers.Empty.class, forward = false)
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
        @TransBind(from = "text", resolver = TestResolvers.StringKey.class, forward = false)
        public String other;
    }

    // @TransBind 标在 static 字段
    public static class StaticTarget implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Empty.class)
        static String text;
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
        @TransBind(from = "code", resolver = TestResolvers.Forward.class, forward = false)
        public String text = "已支付";
    }

    // 反向写 boolean 基本类型码值字段：译文 text → boolean active，回填时把装箱 Boolean 拆箱
    public static class BooleanReverseOrigin implements Translatable {
        public boolean active;
        @TransBind(from = "active", resolver = TestResolvers.BoolReverse.class, forward = false)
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
        assertTrue(e.getMessage().contains("not assignable to resolver key type java.lang.String"), e.getMessage());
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
}
