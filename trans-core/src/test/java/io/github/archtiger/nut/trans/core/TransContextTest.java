package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.internal.TransContext;
import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TC-EXEC-029 ~ 030：上下文的解析器违约检测与关闭语义。
 */
class TransContextTest {

    public static class SharedMapBean implements Translatable {
        Integer code = 1;
        Integer code2 = 2;
        String text;
        String text2 = "已支付";
    }

    /** 正反两个方向返回同一个非空 Map 实例，违反规则 6 */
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
        final SharedMapResolver resolver = new SharedMapResolver();
        TransRegistry.register(SharedMapBean.class, List.of(new TransMeta<Integer, String>("code", "text", resolver, TransPolicy.FORWARD), new TransMeta<Integer, String>("code2", "text2", resolver, TransPolicy.REVERSE)));

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.apply(new SharedMapBean()));
        assertTrue(e.getMessage().contains("same Map"), e.getMessage());
    }

    @Test
    void close_isIdempotentAndClearsLookup() {
        final TransResolver<Integer, String> resolver = TestResolvers.forwardOnly(Map.of());
        final Map<TransResolver<?, ?>, Map<Object, Object>> forward = new IdentityHashMap<>();
        final Map<Object, Object> table = new HashMap<>();
        table.put(1, "已支付");
        forward.put(resolver, table);

        final TransContext context = TransContext.of(forward, new IdentityHashMap<>());
        assertEquals("已支付", context.getValueByKey(resolver, 1));

        context.close();
        context.close();

        assertNull(context.getValueByKey(resolver, 1));
    }
}
