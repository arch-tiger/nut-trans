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
        Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Empty.class)
        String text = "已支付";
        @TransBind(from = "text", resolver = TestResolvers.StringKey.class)
        String label;
    }

    public static class SameField implements Translatable {
        @TransBind(from = "text", resolver = TestResolvers.StringKey.class)
        String text = "t";
    }

    public static class RevFinalOrigin implements Translatable {
        final Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Empty.class, forward = false)
        String text = "已支付";
    }

    public static class FinalTarget implements Translatable {
        Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Empty.class)
        final String text = "";
    }

    public static class NoOrigin implements Translatable {
        Integer code = 1;
        @TransBind(from = "missing", resolver = TestResolvers.Empty.class)
        String text;
    }

    public static class EmptyFrom implements Translatable {
        Integer code = 1;
        @TransBind(from = "", resolver = TestResolvers.Empty.class)
        String text;
    }

    public static class BlankFrom implements Translatable {
        Integer code = 1;
        @TransBind(from = "   ", resolver = TestResolvers.Empty.class)
        String text;
    }

    @Test
    void crossReadAndWrite_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new CrossRead()));
        assertTrue(e.getMessage().contains("read by another"), e.getMessage());
    }

    @Test
    void sameOriginAndTarget_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new SameField()));
        assertTrue(e.getMessage().contains("Origin and target must differ"), e.getMessage());
    }

    @Test
    void reverseWithFinalOrigin_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new RevFinalOrigin()));
        assertTrue(e.getMessage().contains("Origin field code not writable"), e.getMessage());
    }

    @Test
    void finalTarget_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new FinalTarget()));
        assertTrue(e.getMessage().contains("Target field text not writable"), e.getMessage());
    }

    @Test
    void missingOrigin_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new NoOrigin()));
        assertTrue(e.getMessage().contains("not reachable"), e.getMessage());
    }

    @Test
    void emptyFrom_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new EmptyFrom()));
        assertTrue(e.getMessage().contains("from must not be blank"), e.getMessage());
    }

    @Test
    void blankFrom_rejected() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new BlankFrom()));
        assertTrue(e.getMessage().contains("from must not be blank"), e.getMessage());
    }
}
