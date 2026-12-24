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
}
