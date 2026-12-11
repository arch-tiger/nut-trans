package io.github.archtiger.nut.trans;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;

/**
 * 翻译解析器：把码值解析成译文数据。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public interface TransResolver<K, V> {

    /**
     * 批量解析；未命中的码值不出现在结果中。
     */
    Map<K, V> resolveAll(Collection<K> codes);

    /**
     * 解析单个码值；无对应译文时返回 null。
     */
    default V resolveOne(K code) {
        return resolveAll(Collections.singleton(code)).get(code);
    }

    /**
     * 批量反向解析；默认不支持反向，由实现类按需覆盖。
     */
    default Map<V, K> reverseResolveAll(Collection<V> values) {
        throw new UnsupportedOperationException(
                getClass().getName() + " does not support reverse translation");
    }

    /**
     * 反向解析单个译文；无对应码值时返回 null。
     */
    default K reverseResolveOne(V value) {
        return reverseResolveAll(Collections.singleton(value)).get(value);
    }
}
