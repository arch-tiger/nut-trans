package io.github.archtiger.nut.trans.base;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 字典枚举：首次经 Dict 实例取用即建索引并注册进共享缓存；{@link TransResolver#get} 为纯查找。
 */
class DictAutoRegistrationTest {

    enum StatusDict implements Dict<Integer, String> {
        PAID(2, "已支付"),
        CANCELLED(3, "已取消");

        private final int code;
        private final String text;

        StatusDict(int code, String text) {
            this.code = code;
            this.text = text;
        }

        @Override
        public Integer getKey() {
            return code;
        }

        @Override
        public String getValue() {
            return text;
        }
    }

    enum BodyDict implements Dict<Integer, String> {
        ONE(1, "甲");

        private final int code;
        private final String text;

        BodyDict(int code, String text) {
            this.code = code;
            this.text = text;
        }

        @Override
        public Integer getKey() {
            return code;
        }

        @Override
        public String getValue() {
            return text;
        }
    }

    enum DuplicateKeyDict implements Dict<Integer, String> {
        FIRST(1, "甲"),
        SECOND(1, "乙");

        private final int code;
        private final String text;

        DuplicateKeyDict(int code, String text) {
            this.code = code;
            this.text = text;
        }

        @Override
        public Integer getKey() {
            return code;
        }

        @Override
        public String getValue() {
            return text;
        }
    }

    enum PlainEnum {
        ONLY
    }

    @Test
    void lookup_enumDict_hitAfterInstanceFirstUse() {
        assertEquals("已支付", StatusDict.PAID.resolveOne(2));

        final TransResolver<Integer, String> resolver = TransResolver.get(StatusDict.class);
        assertEquals("已取消", resolver.resolveOne(3));
        assertEquals(Integer.valueOf(2), resolver.reverseResolveOne("已支付"));
        assertSame(resolver, TransResolver.get(StatusDict.class));
    }

    @Test
    void dictMethod_resolvesOnFirstUse() {
        assertEquals("甲", BodyDict.ONE.resolveOne(1));
        assertEquals(Integer.valueOf(1), BodyDict.ONE.reverseResolveOne("甲"));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void lookup_plainEnum_throwsUnregistered() {
        assertThrows(IllegalStateException.class, () -> TransResolver.get((Class) PlainEnum.class));
    }

    @Test
    void duplicateKey_throwsOnIndexBuild() {
        assertThrows(IllegalStateException.class, () -> DuplicateKeyDict.FIRST.resolveOne(1));
        assertThrows(IllegalStateException.class, () -> TransResolver.get(DuplicateKeyDict.class));
    }
}
