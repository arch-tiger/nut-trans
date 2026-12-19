package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.policy.TransPolicy;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TC-EXEC-001 ~ 007：构建期声明校验。
 */
class TransExecutorValidationTest {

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
        TransRegistry.register(DupWrite.class,
                new TransMeta<Integer, String>("code", "text", TestResolvers.forwardOnly(Map.of()), TransPolicy.FORWARD));
        TransRegistry.register(DupWrite.class,
                new TransMeta<Integer, String>("code2", "text", TestResolvers.forwardOnly(Map.of()), TransPolicy.FORWARD));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new DupWrite()));
        assertTrue(e.getMessage().contains("written by more than one declaration"), e.getMessage());
    }

    @Test
    void crossReadAndWrite_rejected() {
        TransRegistry.register(CrossRead.class,
                new TransMeta<Integer, String>("code", "text", TestResolvers.forwardOnly(Map.of()), TransPolicy.FORWARD));
        TransRegistry.register(CrossRead.class,
                new TransMeta<Integer, String>("text", "label", TestResolvers.forwardOnly(Map.of()), TransPolicy.FORWARD));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new CrossRead()));
        assertTrue(e.getMessage().contains("read by another"), e.getMessage());
    }

    @Test
    void sameOriginAndTarget_rejected() {
        final TransResolver<String, String> resolver = new TransResolver<>() {
            @Override
            public Map<String, String> resolveAll(java.util.Collection<String> codes) {
                return Map.of();
            }
        };
        TransRegistry.register(SameField.class,
                new TransMeta<String, String>("text", "text", resolver, TransPolicy.FORWARD));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new SameField()));
        assertTrue(e.getMessage().contains("Origin and target must differ"), e.getMessage());
    }

    @Test
    void reverseWithFinalOrigin_rejected() {
        TransRegistry.register(RevFinalOrigin.class,
                new TransMeta<Integer, String>("code", "text", TestResolvers.forwardOnly(Map.of()), TransPolicy.REVERSE));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new RevFinalOrigin()));
        assertTrue(e.getMessage().contains("Origin field code not writable"), e.getMessage());
    }

    @Test
    void finalTarget_rejected() {
        TransRegistry.register(FinalTarget.class,
                new TransMeta<Integer, String>("code", "text", TestResolvers.forwardOnly(Map.of()), TransPolicy.FORWARD));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new FinalTarget()));
        assertTrue(e.getMessage().contains("Target field text not writable"), e.getMessage());
    }

    @Test
    void missingOrigin_rejected() {
        TransRegistry.register(NoOrigin.class,
                new TransMeta<Integer, String>("missing", "text", TestResolvers.forwardOnly(Map.of()), TransPolicy.FORWARD));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new NoOrigin()));
        assertTrue(e.getMessage().contains("not found"), e.getMessage());
    }

    @Test
    void nullResolver_rejected() {
        final NullPointerException e = assertThrows(NullPointerException.class,
                () -> new TransMeta<Integer, String>("code", "text", null, TransPolicy.FORWARD));
        assertTrue(e.getMessage().contains("resolver must not be null"), e.getMessage());
    }
}
