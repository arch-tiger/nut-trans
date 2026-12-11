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
}
