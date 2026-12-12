package io.github.archtiger.nut.trans.spec;

import java.util.List;

/**
 * 翻译结构节点：一个类型的翻译声明与出边。
 *
 * @author : LiXin
 * @date : 2026/12/12
 */
public record TransNode(
        // 节点类型
        Class<?> type,
        // 该类型自身声明的翻译元数据；非 Translatable 或未声明时为空
        List<TransMeta<?, ?>> metas,
        // 指向嵌套翻译对象的边；目标均非 JDK 类型
        List<TransEdge> edges
) {

    public TransNode {
        metas = List.copyOf(metas);
        edges = List.copyOf(edges);
    }
}
