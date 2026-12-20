package io.github.archtiger.nut.trans.base;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 字典枚举：取解析器时自动注册，默认方法直接按类索引解析。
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
    void lookup_enumDict_registersOnFirstUse() {
        final TransResolver<Integer, String> resolver = TransResolver.of(StatusDict.class);

        assertEquals("已支付", resolver.resolveOne(2));
        assertEquals(Integer.valueOf(2), resolver.reverseResolveOne("已支付"));
        assertSame(resolver, TransResolver.of(StatusDict.class));
    }

    @Test
    void dictMethod_resolvesOnFirstUse() {
        assertEquals("甲", BodyDict.ONE.resolveOne(1));
        assertEquals(Integer.valueOf(1), BodyDict.ONE.reverseResolveOne("甲"));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void lookup_plainEnum_throwsUnregistered() {
        assertThrows(IllegalStateException.class, () -> TransResolver.of((Class) PlainEnum.class));
    }

    @Test
    void resolve_duplicateKey_throwsOnFirstUse() {
        final TransResolver<Integer, String> resolver = TransResolver.of(DuplicateKeyDict.class);
        assertThrows(IllegalStateException.class, () -> resolver.resolveOne(1));
    }
}
