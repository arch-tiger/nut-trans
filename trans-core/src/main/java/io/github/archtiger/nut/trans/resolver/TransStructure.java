package io.github.archtiger.nut.trans.resolver;

import io.github.archtiger.nut.trans.spec.TransNode;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 翻译结构：从根类型出发可达的翻译对象关系图。
 * <p>
 * 节点按类型存储而不是嵌套持有，环上的类型只出现一次，结构本身无循环引用。
 *
 * @author : LiXin
 * @date : 2026/12/12
 */
public record TransStructure(
        // 解析起点类型
        Class<?> root,
        // 类型 → 节点，按解析顺序；不可变
        Map<Class<?>, TransNode> nodes
) {

    public TransStructure {
        nodes = Collections.unmodifiableMap(new LinkedHashMap<>(nodes));
    }
}
