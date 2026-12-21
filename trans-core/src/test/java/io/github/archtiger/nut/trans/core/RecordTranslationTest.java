package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Record 类翻译场景验证。
 */
class RecordTranslationTest {

    /** 测试用 record：code = 码值，label = 译文目标字段 */
    public record User(Integer code, String label) implements io.github.archtiger.nut.trans.base.Translatable {}

    public static class DictResolver implements io.github.archtiger.nut.trans.base.TransResolver<Integer, String> {
        private final Map<Integer, String> table;
        DictResolver(Map<Integer, String> table) { this.table = table; }
        @Override public Map<Integer, String> resolveAll(java.util.Collection<Integer> codes) {
            var r = new java.util.HashMap<Integer, String>();
            for (Integer c : codes) if (table.containsKey(c)) r.put(c, table.get(c));
            return r;
        }
    }

    @Test
    void manualRegister_record_translates() {
        TransRegistry.register(User.class, List.of(
            new TransMeta<>("code", "label", new DictResolver(Map.of(1, "一", 2, "二")), TransPolicy.FORWARD)
        ));
        var user = new User(1, null);
        TransKit.apply(user);
        assertEquals("一", user.label());
    }
}
