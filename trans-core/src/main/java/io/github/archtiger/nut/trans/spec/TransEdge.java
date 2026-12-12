package io.github.archtiger.nut.trans.spec;

/**
 * 翻译结构边：指向嵌套翻译对象的字段。
 *
 * @author : LiXin
 * @date : 2026/12/12
 */
public record TransEdge(
        // 字段名，执行端按此字段从实例取值
        String fieldName,
        // 解包容器后的目标类型，对应结构中的节点
        Class<?> targetType
) {
}
