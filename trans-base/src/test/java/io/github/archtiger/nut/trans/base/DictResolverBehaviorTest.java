package io.github.archtiger.nut.trans.base;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 字典解析器的批量解析、miss、解析器缓存等场景测试。
 */
class DictResolverBehaviorTest {

    private static <K, V> TransResolver<K, V> resolver(Class<? extends TransSource> key) {
        return TransResolver.get(key);
    }

    enum CodeDict implements Dict<Integer, String, CodeDict> {
        A(1, "甲"),
        B(2, "乙"),
        C(3, "丙");

        private final int code;
        private final String text;

        CodeDict(int code, String text) {
            this.code = code;
            this.text = text;
        }

        @Override public Integer getKey() { return code; }
        @Override public String getValue() { return text; }
    }

    enum DictWithBody implements Dict<Integer, String, DictWithBody> {
        A {
            @Override public Integer getKey() { return 1; }
            @Override public String getValue() { return "甲"; }
        },
        B {
            @Override public Integer getKey() { return 2; }
            @Override public String getValue() { return "乙"; }
        }
    }

    // ========== TC-DICT-014: resolveAll 批量 + 部分 miss 不出现在结果中 ==========

    @Test
    void resolveAll_partialMiss_missOmitted() {
        final Map<Integer, String> result = DictResolverBehaviorTest.<Integer, String>resolver(CodeDict.class).resolveAll(Arrays.asList(1, 99, 2));

        assertEquals(2, result.size());
        assertEquals("甲", result.get(1));
        assertEquals("乙", result.get(2));
        assertFalse(result.containsKey(99));
    }

    // ========== TC-DICT-015: resolveAll 空集合返回空 Map ==========

    @Test
    void resolveAll_emptyCodes_returnsEmptyMap() {
        final Map<Integer, String> result = DictResolverBehaviorTest.<Integer, String>resolver(CodeDict.class).resolveAll(java.util.Collections.emptyList());

        assertTrue(result.isEmpty());
    }

    // ========== TC-DICT-016: resolveOne 码值不存在返回 null ==========

    @Test
    void resolveOne_missingCode_returnsNull() {
        assertNull(DictResolverBehaviorTest.<Integer, String>resolver(CodeDict.class).resolveOne(999));
    }

    // ========== TC-DICT-017: reverseResolveAll 批量 + 部分 miss ==========

    @Test
    void reverseResolveAll_partialMiss_missOmitted() {
        final Map<String, Integer> result = DictResolverBehaviorTest.<Integer, String>resolver(CodeDict.class).reverseResolveAll(Arrays.asList("甲", "不存在", "丙"));

        assertEquals(2, result.size());
        assertEquals(Integer.valueOf(1), result.get("甲"));
        assertEquals(Integer.valueOf(3), result.get("丙"));
        assertFalse(result.containsKey("不存在"));
    }

    // ========== TC-DICT-018: reverseResolveOne 译文不存在返回 null ==========

    @Test
    void reverseResolveOne_missingValue_returnsNull() {
        assertNull(DictResolverBehaviorTest.<Integer, String>resolver(CodeDict.class).reverseResolveOne("不存在"));
    }

    // ========== TC-DICT-019: reverseResolveAll 空集合返回空 Map ==========

    @Test
    void reverseResolveAll_emptyValues_returnsEmptyMap() {
        final Map<String, Integer> result = DictResolverBehaviorTest.<Integer, String>resolver(CodeDict.class).reverseResolveAll(java.util.Collections.emptyList());

        assertTrue(result.isEmpty());
    }

    // ========== TC-DICT-020: 常量带专属类体的枚举经 TransResolver.get 可正常解析 ==========

    @Test
    void dictWithBody_viaResolver_resolvesNormally() {
        assertEquals("甲", DictResolverBehaviorTest.<Integer, String>resolver(DictWithBody.class).resolveOne(1));
        assertEquals(Integer.valueOf(1), DictResolverBehaviorTest.<Integer, String>resolver(DictWithBody.class).reverseResolveOne("甲"));

        final TransResolver<Integer, String> instance = DictResolverBehaviorTest.<Integer, String>resolver(DictWithBody.class);
        assertSame(instance, DictResolverBehaviorTest.<Integer, String>resolver(DictWithBody.class));
    }

    // ========== TC-DICT-021: resolveAll 每次返回新 Map 实例 ==========

    @Test
    void resolveAll_eachCall_returnsNewMapInstance() {
        final Map<Integer, String> first = DictResolverBehaviorTest.<Integer, String>resolver(CodeDict.class).resolveAll(Arrays.asList(1, 2));
        final Map<Integer, String> second = DictResolverBehaviorTest.<Integer, String>resolver(CodeDict.class).resolveAll(Arrays.asList(1, 2));

        assertNotSame(first, second);
        assertEquals(first, second);
    }

    // ========== TC-DICT-022: 重复 value 在首次解析时抛异常 ==========

    @Test
    void duplicateValue_throwsOnIndexBuild() {
        assertThrows(IllegalStateException.class,
                () -> DictResolverBehaviorTest.<Integer, String>resolver(DuplicateValueDict.class).resolveOne(1));
    }

    // ========== TC-DICT-023: 重复 key 在首次解析时抛异常 ==========

    @Test
    void duplicateKey_throwsOnIndexBuild() {
        assertThrows(IllegalStateException.class,
                () -> DictResolverBehaviorTest.<Integer, String>resolver(DuplicateKeyDict.class).resolveOne(1));
        assertThrows(IllegalStateException.class,
                () -> TransResolver.get(DuplicateKeyDict.class));
    }

    // ========== TC-DICT-024: enum 但不实现 Dict，get 抛 IllegalStateException ==========

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void get_plainEnum_throwsUnregistered() {
        assertThrows(IllegalStateException.class,
                () -> TransResolver.get((Class) PlainEnum.class));
    }

    // ========== TC-DICT-029: 字典枚举 key 为 null 在首次取用时抛 NPE ==========

    @Test
    void nullKeyInDict_throwsOnIndexBuild() {
        assertThrows(NullPointerException.class,
                () -> TransResolver.get(NullKeyDict.class));
    }

    // ========== TC-DICT-030: 字典枚举 value 为 null 在首次取用时抛 NPE ==========

    @Test
    void nullValueInDict_throwsOnIndexBuild() {
        assertThrows(NullPointerException.class,
                () -> TransResolver.get(NullValueDict.class));
    }

    // ========== TC-DICT-033: Dict.getByKey 按 key 查枚举 ==========

    @Test
    void getByKey_returnsEnumConstant() {
        assertSame(CodeDict.B, Dict.getByKey(CodeDict.class, 2));
        assertNull(Dict.getByKey(CodeDict.class, 999)); // miss 返回 null
    }

    // ========== TC-DICT-034: Dict.getByValue 按 value 查枚举 ==========

    @Test
    void getByValue_returnsEnumConstant() {
        assertSame(CodeDict.A, Dict.getByValue(CodeDict.class, "甲"));
        assertNull(Dict.getByValue(CodeDict.class, "不存在")); // miss 返回 null
    }

    // ========== TC-DICT-044: Dict.getByKey / getByValue 传 null clazz 抛 NPE ==========

    @Test
    void getByKeyAndGetByValue_nullClass_throwsNpe() {
        final NullPointerException keyEx = assertThrows(NullPointerException.class,
                () -> Dict.getByKey(null, 1));
        assertEquals("clazz must not be null", keyEx.getMessage());
        final NullPointerException valueEx = assertThrows(NullPointerException.class,
                () -> Dict.getByValue(null, "甲"));
        assertEquals("clazz must not be null", valueEx.getMessage());
    }

    // ========== TC-DICT-045: Dict.getByKey / getByValue 传非字典枚举类抛 ISE ==========

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void getByKeyAndGetByValue_plainEnum_throwsIllegalState() {
        final IllegalStateException keyEx = assertThrows(IllegalStateException.class,
                () -> Dict.getByKey((Class) PlainEnum.class, 1));
        assertTrue(keyEx.getMessage().contains("must be a Dict enum declaration class"));
        final IllegalStateException valueEx = assertThrows(IllegalStateException.class,
                () -> Dict.getByValue((Class) PlainEnum.class, "甲"));
        assertTrue(valueEx.getMessage().contains("must be a Dict enum declaration class"));
    }

    // ========== TC-DICT-048: 字典解析器 resolveOne(null) 入参 NPE ==========

    @Test
    void resolveOne_nullCode_throwsNpe() {
        final NullPointerException ex = assertThrows(NullPointerException.class,
                () -> DictResolverBehaviorTest.<Integer, String>resolver(CodeDict.class).resolveOne(null));
        assertEquals("code must not be null", ex.getMessage());
    }

    // ========== TC-DICT-049: 字典解析器 reverseResolveOne(null) 入参 NPE ==========

    @Test
    void reverseResolveOne_nullValue_throwsNpe() {
        final NullPointerException ex = assertThrows(NullPointerException.class,
                () -> DictResolverBehaviorTest.<Integer, String>resolver(CodeDict.class).reverseResolveOne(null));
        assertEquals("value must not be null", ex.getMessage());
    }

    // ========== TC-DICT-052: 并发首取同一字典，不触发重复登记报错，全线程拿到同一实例 ==========

    @Test
    void concurrentFirstAccess_sameDict_allThreadsSucceed() throws Exception {
        final int threads = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            final CountDownLatch start = new CountDownLatch(1);
            final List<Future<TransResolver<?, ?>>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return TransResolver.get(ConcurrentDict.class);
                }));
            }
            start.countDown();

            final TransResolver<?, ?> first = futures.get(0).get();
            for (Future<TransResolver<?, ?>> future : futures) {
                assertSame(first, future.get());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    enum ConcurrentDict implements Dict<Integer, String, ConcurrentDict> {
        A(1, "甲");

        private final int code;
        private final String text;

        ConcurrentDict(int code, String text) {
            this.code = code;
            this.text = text;
        }

        @Override public Integer getKey() { return code; }
        @Override public String getValue() { return text; }
    }

    enum NullKeyDict implements Dict<Integer, String, NullKeyDict> {
        A(null, "甲");

        private final Integer key;
        private final String value;

        NullKeyDict(Integer key, String value) {
            this.key = key;
            this.value = value;
        }

        @Override public Integer getKey() { return key; }
        @Override public String getValue() { return value; }
    }

    enum NullValueDict implements Dict<Integer, String, NullValueDict> {
        A(1, null);

        private final Integer key;
        private final String value;

        NullValueDict(Integer key, String value) {
            this.key = key;
            this.value = value;
        }

        @Override public Integer getKey() { return key; }
        @Override public String getValue() { return value; }
    }

    enum DuplicateKeyDict implements Dict<Integer, String, DuplicateKeyDict> {
        FIRST(1, "甲"),
        SECOND(1, "乙");

        private final int code;
        private final String text;

        DuplicateKeyDict(int code, String text) {
            this.code = code;
            this.text = text;
        }

        @Override public Integer getKey() { return code; }
        @Override public String getValue() { return text; }
    }

    enum PlainEnum {
        ONLY
    }

    enum DuplicateValueDict implements Dict<Integer, String, DuplicateValueDict> {
        A(1, "相同"),
        B(2, "相同");

        private final int code;
        private final String text;

        DuplicateValueDict(int code, String text) {
            this.code = code;
            this.text = text;
        }

        @Override public Integer getKey() { return code; }
        @Override public String getValue() { return text; }
    }
}
