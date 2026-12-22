package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.TransDeclaration;
import io.github.archtiger.nut.trans.core.internal.TransDeclarationRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 构建期声明校验的回归用例。
 */
class ExecutorValidationTest {

    public static class DupWrite implements Translatable {
        Integer code = 1;
        Integer code2 = 1;
        String text;
    }

    public static class CrossRead implements Translatable {
        Integer code = 1;
        String text = "已支付";
        String label;
    }

    public static class SameField implements Translatable {
        String text = "t";
    }

    public static class RevFinalOrigin implements Translatable {
        final Integer code = 1;
        String text = "已支付";
    }

    public static class FinalTarget implements Translatable {
        Integer code = 1;
        final String text = "";
    }

    public static class NoOrigin implements Translatable {
        Integer code = 1;
        String text;
    }

    @Test
    void duplicateWrite_rejected() {
        // 同一个 target 字段被两条声明绑定 → Registry.register 立即拒绝
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransDeclarationRegistry.register(DupWrite.class, List.of(
                        new TransDeclaration("code", "text", TestResolvers.EMPTY, TransPolicy.FORWARD),
                        new TransDeclaration("code2", "text", TestResolvers.EMPTY, TransPolicy.FORWARD))));
        assertTrue(e.getMessage().contains("more than one translation declaration"), e.getMessage());
    }

    @Test
    void crossReadAndWrite_rejected() {
        TransDeclarationRegistry.register(CrossRead.class, List.of(
                new TransDeclaration("code", "text", TestResolvers.EMPTY, TransPolicy.FORWARD),
                new TransDeclaration("text", "label", TestResolvers.EMPTY, TransPolicy.FORWARD)));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new CrossRead()));
        assertTrue(e.getMessage().contains("read by another"), e.getMessage());
    }

    @Test
    void sameOriginAndTarget_rejected() {
        TransDeclarationRegistry.register(SameField.class, List.of(
                new TransDeclaration("text", "text", TestResolvers.STRING_KEY, TransPolicy.FORWARD)));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new SameField()));
        assertTrue(e.getMessage().contains("Origin and target must differ"), e.getMessage());
    }

    @Test
    void reverseWithFinalOrigin_rejected() {
        TransDeclarationRegistry.register(RevFinalOrigin.class, List.of(
                new TransDeclaration("code", "text", TestResolvers.EMPTY, TransPolicy.REVERSE)));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new RevFinalOrigin()));
        assertTrue(e.getMessage().contains("Origin field code not writable"), e.getMessage());
    }

    @Test
    void finalTarget_rejected() {
        TransDeclarationRegistry.register(FinalTarget.class, List.of(
                new TransDeclaration("code", "text", TestResolvers.EMPTY, TransPolicy.FORWARD)));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new FinalTarget()));
        assertTrue(e.getMessage().contains("Target field text not writable"), e.getMessage());
    }

    @Test
    void missingOrigin_rejected() {
        TransDeclarationRegistry.register(NoOrigin.class, List.of(
                new TransDeclaration("missing", "text", TestResolvers.EMPTY, TransPolicy.FORWARD)));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new NoOrigin()));
        assertTrue(e.getMessage().contains("not found"), e.getMessage());
    }

    @Test
    void nullResolver_rejected() {
        final NullPointerException e = assertThrows(NullPointerException.class,
                () -> new TransDeclaration("code", "text", null, TransPolicy.FORWARD));
        assertTrue(e.getMessage().contains("resolver must not be null"), e.getMessage());
    }
}
