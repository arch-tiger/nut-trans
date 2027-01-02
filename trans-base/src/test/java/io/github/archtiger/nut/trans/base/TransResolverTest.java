package io.github.archtiger.nut.trans.base;

import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * TransResolver 静态门面与接口默认方法的测试。
 */
class TransResolverTest {

    // ========== TC-DICT-005: get(null) 抛 NPE ==========

    @Test
    void get_nullType_throwsNpe() {
        assertThrows(NullPointerException.class, () -> TransResolver.get(null));
    }

    // ========== TC-DICT-006: register(null type) 抛 NPE ==========

    @Test
    void register_nullType_throwsNpe() {
        assertThrows(NullPointerException.class,
                () -> TransResolver.register(null, () -> null));
    }

    // ========== TC-DICT-007: register(null factory) 抛 NPE ==========

    @Test
    void register_nullFactory_throwsNpe() {
        assertThrows(NullPointerException.class,
                () -> TransResolver.register(NoReverseResolver.class, null));
    }

    // ========== TC-DICT-008: register(factory 返回 null) 抛 NPE ==========

    @Test
    void register_factoryReturnsNull_throwsNpe() {
        assertThrows(NullPointerException.class,
                () -> TransResolver.register(NoReverseResolver.class, () -> null));
    }

    // ========== TC-DICT-009: 手动注册后 get 直接命中缓存 ==========

    @Test
    void get_registeredType_returnsCached() {
        final TransResolver<Integer, String> resolver = new MapResolver<>();
        TransResolver.register(MapResolver.class, () -> resolver);

        assertSame(resolver, TransResolver.get(MapResolver.class));
        // 二次取用仍返回同一实例，工厂不会被再次调用
        assertSame(resolver, TransResolver.get(MapResolver.class));
    }

    // ========== TC-DICT-010: reverseResolveAll 默认抛 UnsupportedOperationException ==========

    @Test
    void reverseResolveAll_notOverridden_throwsUoe() {
        final TransResolver<Integer, String> resolver = new NoReverseResolver<>();

        final UnsupportedOperationException ex = assertThrows(UnsupportedOperationException.class,
                () -> resolver.reverseResolveAll(Collections.singletonList("x")));
        assertTrue(ex.getMessage().contains("does not support reverse translation"));
    }

    // ========== TC-DICT-011: reverseResolveOne 默认委托 reverseResolveAll ==========

    @Test
    void reverseResolveOne_notOverridden_throwsUoe() {
        final TransResolver<Integer, String> resolver = new NoReverseResolver<>();

        assertThrows(UnsupportedOperationException.class,
                () -> resolver.reverseResolveOne("x"));
    }

    // ========== TC-DICT-012: resolveOne 默认委托 resolveAll ==========

    @Test
    void resolveOne_delegatesToResolveAll() {
        final TransResolver<Integer, String> resolver = new MapResolver<>();

        assertEquals("甲", resolver.resolveOne(1));
        assertNull(resolver.resolveOne(999)); // miss 返回 null
    }

    // ========== TC-DICT-040: resolveAll 返回 null 时 resolveOne 抛 NPE ==========

    @Test
    void resolveOne_resolveAllReturnsNull_throwsNpe() {
        final TransResolver<Integer, String> nullResolver = new TransResolver<>() {
            @Override
            public Map<Integer, String> resolveAll(Collection<Integer> codes) {
                return null;
            }
        };
        final NullPointerException ex = assertThrows(NullPointerException.class,
                () -> nullResolver.resolveOne(1));
        assertTrue(ex.getMessage().contains("resolveAll must not return null"), ex.getMessage());
    }

    // ========== TC-DICT-046: resolveOne(null) 入参 NPE，不下传 resolveAll ==========

    @Test
    @SuppressWarnings("unchecked")
    void resolveOne_nullCode_throwsNpe() {
        final TransResolver<Integer, String> resolver = new MapResolver<>();
        final NullPointerException ex = assertThrows(NullPointerException.class,
                () -> resolver.resolveOne(null));
        assertTrue(ex.getMessage().contains("code must not be null"), ex.getMessage());
    }

    // ========== TC-DICT-047: reverseResolveOne(null) 入参 NPE，不下传 reverseResolveAll ==========

    @Test
    @SuppressWarnings("unchecked")
    void reverseResolveOne_nullValue_throwsNpe() {
        final TransResolver<Integer, String> resolver = new MapResolver<>();
        final NullPointerException ex = assertThrows(NullPointerException.class,
                () -> resolver.reverseResolveOne(null));
        assertTrue(ex.getMessage().contains("value must not be null"), ex.getMessage());
    }

    // ========== TC-DICT-013: get 传带类体枚举常量的匿名子类直接报错（key 必须是声明类） ==========

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void get_anonymousEnumSubclass_rejected() {
        // 前置：带专属类体枚举常量的 getClass() 是匿名子类，本身不是 enum
        final Class<?> anonymous = DictWithBody.A.getClass();
        assertFalse(anonymous.isEnum(), "前置：匿名子类不应是 enum");

        final IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> TransResolver.get(anonymous.asSubclass(TransSource.class)));
        assertTrue(ex.getMessage().contains("must be a Dict enum or a TransResolver implementation"));
    }

    // ========== TC-DICT-037: register 传匿名枚举子类直接报错（key 必须是声明类） ==========

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void register_anonymousEnumSubclass_rejected() {
        final IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> TransResolver.register(RegisterNormDict.A.getClass().asSubclass(TransSource.class),
                        () -> new NoReverseResolver<>()));
        assertTrue(ex.getMessage().contains("must be a Dict enum or a TransResolver implementation"));
    }

    // ========== TC-DICT-038: register 传非法 key（非 Dict 也非 TransResolver）抛 IllegalStateException ==========

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void register_nonTransSourceType_throwsIllegalStateException() {
        final IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> TransResolver.register((Class) String.class, () -> new MapResolver<>()));
        assertTrue(ex.getMessage().contains("must be a Dict enum or a TransResolver implementation"));
    }

    // ========== TC-DICT-041: register 传接口 key 拒绝 ==========

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void register_interfaceKey_rejected() {
        final IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> TransResolver.register((Class) TransResolver.class, () -> new MapResolver<>()));
        assertTrue(ex.getMessage().contains("must be a Dict enum or a TransResolver implementation"));
    }

    // ========== TC-DICT-042: register 传抽象类 key 拒绝 ==========

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void register_abstractClassKey_rejected() {
        final IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> TransResolver.register((Class) AbstractResolver.class, () -> new LongStringResolver()));
        assertTrue(ex.getMessage().contains("must be a Dict enum or a TransResolver implementation"));
    }

    // ========== TC-DICT-043: get 传接口或抽象类 key 拒绝 ==========

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void get_nonConcreteResolverKey_rejected() {
        final IllegalStateException interfaceEx = assertThrows(IllegalStateException.class,
                () -> TransResolver.get((Class) TypedResolver.class));
        assertTrue(interfaceEx.getMessage().contains("Invalid resolver key"));
        final IllegalStateException abstractEx = assertThrows(IllegalStateException.class,
                () -> TransResolver.get((Class) AbstractResolver.class));
        assertTrue(abstractEx.getMessage().contains("Invalid resolver key"));
    }

    // ========== TC-DICT-039: register 传合法字典声明类 + 外部 factory 直接报错 ==========

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void register_dictEnumWithExternalFactory_rejected() {
        final IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> TransResolver.register(RegisterNormDict.class, () -> new NoReverseResolver<>()));
        assertTrue(ex.getMessage().contains("is bound internally by DictResolver"));
    }

    // ========== TC-DICT-031: 已注册类型重复 register 抛异常，工厂不执行 ==========

    @Test
    void register_duplicateType_throwsWithoutCallingFactory() {
        final TransResolver<Integer, String> first = new MapResolver<>();
        TransResolver.register(IdempotentResolver.class, () -> first);

        final AtomicInteger calls = new AtomicInteger();
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransResolver.register(IdempotentResolver.class, () -> {
                    calls.incrementAndGet();
                    return new MapResolver<>();
                }));

        assertTrue(e.getMessage().contains("already registered"), e.getMessage());
        assertTrue(e.getMessage().contains("first registered at"), e.getMessage());
        assertTrue(e.getMessage().contains("duplicate at " + TransResolverTest.class.getName()), e.getMessage());
        assertEquals(0, calls.get());
        assertSame(first, TransResolver.get(IdempotentResolver.class));
    }

    // ========== TC-DICT-051: get 未注册抛异常 ==========

    @Test
    void get_unregisteredResolver_throws() {
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransResolver.get(MultiLevelRenamedResolver.class));
        assertTrue(e.getMessage().contains("not registered"), e.getMessage());
    }

    // ========== TC-DICT-032: 桥接类沿继承链解析泛型实参 ==========

    @Test
    void keyType_bridgeClass_resolvesThroughGenericSuperclass() {
        // 具体类经抽象中间类参数化：LongStringResolver -> AbstractResolver<Long,String> -> TransResolver<K,V>
        // 泛型实参须沿继承链把 K->Long, V->String 映射，而非解析为 Object
        final TransResolver<Long, String> resolver = new LongStringResolver();

        assertEquals(Long.class, resolver.keyType());
        assertEquals(String.class, resolver.valueType());
    }

    // ========== TC-DICT-035: 多层桥接与同名类型变量 ==========

    @Test
    void keyType_multiLevelBridge_resolvesRenamedAndShadowedVariables() {
        assertEquals(Long.class, new MultiLevelRenamedResolver().keyType());
        assertEquals(String.class, new MultiLevelRenamedResolver().valueType());
        assertEquals(String.class, new MultiLevelSameNameResolver().keyType());
        assertEquals(String.class, new MultiLevelSameNameResolver().valueType());
    }

    // ========== TC-DICT-036: 接口继承链上解析泛型实参 ==========

    @Test
    void keyType_interfaceInheritance_resolvesArguments() {
        assertEquals(Integer.class, new ViaInterfaceResolver().keyType());
        assertEquals(String.class, new ViaInterfaceResolver().valueType());
    }

    // ========== 夹具 ==========

    /** 抽象中间类：保留泛型占位符，不直接参数化 TransResolver。 */
    static abstract class AbstractResolver<K, V> implements TransResolver<K, V> {
    }

    /** 具体类：经抽象中间类参数化 K=Long, V=String。 */
    static class LongStringResolver extends AbstractResolver<Long, String> {
        @Override
        public Map<Long, String> resolveAll(java.util.Collection<Long> codes) {
            return Collections.emptyMap();
        }
    }

    /** 多层桥接：变量名 T 与上层 K 不同，需逐级递归替换。 */
    static abstract class RenamedMid<T> extends AbstractResolver<T, String> {
    }

    static class MultiLevelRenamedResolver extends RenamedMid<Long> {
        @Override
        public Map<Long, String> resolveAll(java.util.Collection<Long> codes) {
            return Collections.emptyMap();
        }
    }

    /** 跨层同名类型变量：需按声明类身份区分绑定。 */
    static abstract class SameNameMid<K> extends AbstractResolver<K, K> {
    }

    static class MultiLevelSameNameResolver extends SameNameMid<String> {
        @Override
        public Map<String, String> resolveAll(java.util.Collection<String> codes) {
            return Collections.emptyMap();
        }
    }

    /** 接口继承链参数化。 */
    interface TypedResolver extends TransResolver<Integer, String> {
    }

    static class ViaInterfaceResolver implements TypedResolver {
        @Override
        public Map<Integer, String> resolveAll(java.util.Collection<Integer> codes) {
            return Collections.emptyMap();
        }
    }

    static class IdempotentResolver<K, V> extends MapResolver<K, V> {
    }

    enum DictWithBody implements Dict<Integer, String, DictWithBody> {
        A {
            @Override
            public Integer getKey() { return 1; }
            @Override
            public String getValue() { return "甲"; }
        }
    }

    /** 与 DictWithBody 隔离缓存槽位的字典枚举，供 register 拒绝用例使用（匿名子类 / 合法声明类外部 factory）。 */
    enum RegisterNormDict implements Dict<Integer, String, RegisterNormDict> {
        A {
            @Override
            public Integer getKey() { return 1; }
            @Override
            public String getValue() { return "甲"; }
        }
    }

    /** 完整实现正向 + 反向，工厂可生产。 */
    static class MapResolver<K, V> implements TransResolver<K, V> {
        private final Map<K, V> forward = new HashMap<>();
        private final Map<V, K> reverse = new HashMap<>();

        MapResolver() {
            forward.put((K) Integer.valueOf(1), (V) "甲");
            forward.put((K) Integer.valueOf(2), (V) "乙");
            reverse.put((V) "甲", (K) Integer.valueOf(1));
            reverse.put((V) "乙", (K) Integer.valueOf(2));
        }

        @Override
        public Map<K, V> resolveAll(java.util.Collection<K> codes) {
            final Map<K, V> result = new HashMap<>();
            for (K code : codes) {
                if (forward.containsKey(code)) {
                    result.put(code, forward.get(code));
                }
            }
            return result;
        }

        @Override
        public Map<V, K> reverseResolveAll(java.util.Collection<V> values) {
            final Map<V, K> result = new HashMap<>();
            for (V value : values) {
                if (reverse.containsKey(value)) {
                    result.put(value, reverse.get(value));
                }
            }
            return result;
        }
    }

    /** 只实现正向，未覆盖 reverse，用于验证默认行为。 */
    static class NoReverseResolver<K, V> implements TransResolver<K, V> {
        @Override
        public Map<K, V> resolveAll(java.util.Collection<K> codes) {
            return new HashMap<>();
        }
    }
}
