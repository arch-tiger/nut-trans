package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.decl.TransDeclaration;
import io.github.archtiger.nut.trans.core.internal.decl.TransDeclarationRegistry;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 上下文的解析器违约检测。
 */
class ContextTest {

    public static class SharedMapBean implements Translatable {
        Integer code = 1;
        Integer code2 = 2;
        String text;
        String text2 = "已支付";
    }

    /** 正反两个方向返回同一个非空 Map 实例，解析器违反契约 */
    static class SharedMapResolver implements TransResolver<Integer, String> {

        private final Map<Object, Object> shared = new HashMap<>();

        SharedMapResolver() {
            shared.put(1, "x");
        }

        @Override
        @SuppressWarnings("unchecked")
        public Map<Integer, String> resolveAll(Collection<Integer> codes) {
            return (Map<Integer, String>) (Map<?, ?>) shared;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Map<String, Integer> reverseResolveAll(Collection<String> values) {
            return (Map<String, Integer>) (Map<?, ?>) shared;
        }
    }

    @Test
    void sharedMapBetweenDirections_rejected() {
        TransResolver.register(SharedMapResolver.class, SharedMapResolver::new);
        TransDeclarationRegistry.register(SharedMapBean.class, List.of(
                new TransDeclaration("code", "text", SharedMapResolver.class, true),
                new TransDeclaration("code2", "text2", SharedMapResolver.class, false)));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new SharedMapBean()));
        assertTrue(e.getMessage().contains("same Map"), e.getMessage());
    }
}
