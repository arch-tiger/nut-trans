package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.TransSource;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 测试用解析器：按键值表解析并记录调用次数，便于断言"每方向每 resolver 只解析一次"。
 * 每种数据对应一个 Class 并在此注册，供 @TransBind 以 Class 声明时复用同一实例。
 */
final class TestResolvers {

    private TestResolvers() {
    }

    static class Counting implements TransResolver<Integer, String> {

        private final Map<Integer, String> forward;
        private final Map<String, Integer> reverse;
        public final AtomicInteger forwardCalls = new AtomicInteger();
        public final AtomicInteger reverseCalls = new AtomicInteger();
        public final AtomicInteger forwardKeys = new AtomicInteger();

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

    static final class Forward extends Counting {
        Forward() {
            super(Map.of(1, "已支付"), Map.of("已支付", 1));
        }
    }

    static final class Reverse extends Counting {
        Reverse() {
            super(Map.of(), Map.of("已支付", 1));
        }
    }

    static final class ShadowReverse extends Counting {
        ShadowReverse() {
            super(Map.of(), Map.of("子类值", 42, "父类值", 99));
        }
    }

    static final class Batch extends Counting {
        Batch() {
            super(Map.of(1, "已支付", 2, "未知"), Map.of());
        }
    }

    static final class Second extends Counting {
        Second() {
            super(Map.of(2, "乙"), Map.of());
        }
    }

    static final class Empty extends Counting {
        Empty() {
            super(Map.of(), Map.of());
        }
    }

    static final class One extends Counting {
        One() {
            super(Map.of(1, "一"), Map.of());
        }
    }

    static final class Three extends Counting {
        Three() {
            super(Map.of(3, "手动"), Map.of());
        }
    }

    static final class StringKey implements TransResolver<String, String> {
        @Override
        public Map<String, String> resolveAll(Collection<String> codes) {
            return Map.of();
        }
    }

    // 反向解析：译文 String → 码值 Boolean，用于验证写 boolean 基本类型字段时的拆箱
    static final class BoolReverse implements TransResolver<Boolean, String> {
        @Override
        public Map<Boolean, String> resolveAll(Collection<Boolean> codes) {
            return Map.of();
        }

        @Override
        public Map<String, Boolean> reverseResolveAll(Collection<String> values) {
            final Map<String, Boolean> resolved = new HashMap<>();
            for (String value : values) {
                if ("yes".equals(value)) {
                    resolved.put(value, Boolean.TRUE);
                } else if ("no".equals(value)) {
                    resolved.put(value, Boolean.FALSE);
                }
            }
            return resolved;
        }
    }

    static {
        TransResolver.register(Forward.class, Forward::new);
        TransResolver.register(Reverse.class, Reverse::new);
        TransResolver.register(ShadowReverse.class, ShadowReverse::new);
        TransResolver.register(Batch.class, Batch::new);
        TransResolver.register(Second.class, Second::new);
        TransResolver.register(Empty.class, Empty::new);
        TransResolver.register(One.class, One::new);
        TransResolver.register(Three.class, Three::new);
        TransResolver.register(StringKey.class, StringKey::new);
        TransResolver.register(BoolReverse.class, BoolReverse::new);
    }

    static final Class<? extends Counting> FORWARD = Forward.class;
    static final Class<? extends Counting> REVERSE = Reverse.class;
    static final Class<? extends Counting> SHADOW_REVERSE = ShadowReverse.class;
    static final Class<? extends Counting> BATCH = Batch.class;
    static final Class<? extends Counting> SECOND = Second.class;
    static final Class<? extends Counting> EMPTY = Empty.class;
    static final Class<? extends Counting> ONE = One.class;
    static final Class<? extends Counting> THREE = Three.class;
    static final Class<? extends TransSource> STRING_KEY = StringKey.class;

    /**
     * 确保测试解析器已注册；注解里的 Class 字面量不会触发本类静态初始化，需显式调用。
     */
    static void ensureRegistered() {
        // 调用静态方法即触发上面的静态注册块
    }

    static Counting of(Class<? extends Counting> key) {
        return TransResolver.<Counting>get(key);
    }
}
