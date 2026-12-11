package io.github.archtiger.nut.trans;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;

/**
 * 翻译器：把码值翻译成译文。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public interface Translator<K, V> {

    /**
     * 批量翻译；未命中的码值不出现在结果中。
     */
    Map<K, V> translateAll(Collection<K> codes);

    /**
     * 翻译单个码值；无对应译文时返回 null。
     */
    default V translateOne(K code) {
        return translateAll(Collections.singleton(code)).get(code);
    }

    /**
     * 批量反向翻译；默认不支持反向，由实现类按需覆盖。
     */
    default Map<V, K> reverseTranslateAll(Collection<V> values) {
        throw new UnsupportedOperationException(
                getClass().getName() + " does not support reverse translation");
    }

    /**
     * 反向翻译单个译文；无对应码值时返回 null。
     */
    default K reverseTranslateOne(V value) {
        return reverseTranslateAll(Collections.singleton(value)).get(value);
    }
}
