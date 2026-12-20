package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransResolver;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 测试用解析器：按键值表解析并记录调用次数，便于断言"每方向每 resolver 只解析一次"。
 */
final class TestResolvers {

    private TestResolvers() {
    }

    static class Counting implements TransResolver<Integer, String> {

        private final Map<Integer, String> forward;
        private final Map<String, Integer> reverse;
        final AtomicInteger forwardCalls = new AtomicInteger();
        final AtomicInteger reverseCalls = new AtomicInteger();
        final AtomicInteger forwardKeys = new AtomicInteger();

        Counting(Map<Integer, String> forward, Map<String, Integer> reverse) {
            this.forward = forward;
            this.reverse = reverse;
        }

        @Override
        public Map<Integer, String> resolveAll(Collection<Integer> codes) {
            forwardCalls.incrementAndGet();
            forwardKeys.addAndGet(codes.size());
            final Map<Integer, String> resolved = new HashMap<>();
            for (Integer code : codes) {
                if (forward.containsKey(code)) {
                    resolved.put(code, forward.get(code));
                }
            }
            return resolved;
        }

        @Override
        public Map<String, Integer> reverseResolveAll(Collection<String> values) {
            reverseCalls.incrementAndGet();
            final Map<String, Integer> resolved = new HashMap<>();
            for (String value : values) {
                if (reverse.containsKey(value)) {
                    resolved.put(value, reverse.get(value));
                }
            }
            return resolved;
        }
    }

    static Counting forwardOnly(Map<Integer, String> forward) {
        return new Counting(forward, Map.of());
    }
}
