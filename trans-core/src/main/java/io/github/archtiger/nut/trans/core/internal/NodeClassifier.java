package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.bytebean.core.ReflectUtil;
import io.github.archtiger.nut.trans.base.Translatable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 对象图节点元数据分类器：给定运行时类，返回它在对象图遍历中的分发类别与字段穿透计划。
 * <p>
 * 本类只负责"分类 + 构建节点元数据"，不做遍历、不做收集。
 * 外部遍历器（{@link ObjectWalker}）只需要对每个值调 {@link #get(Class)} 拿到节点，
 * 再按 {@code kind} 分发即可，不必再做 instanceof 或反射判定。
 * <p>
 * 节点元数据按类由 {@code ClassValue} 缓存，类型卸载时随之回收；容器与标量的节点是单例常量，
 * 只有 OBJECT 类别的节点需要在首次访问时构建字段穿透索引。
 *
 * @author : LiXin
 * @date : 2026-12-21
 */
final class NodeClassifier {

    /**
     * 容器与对象图类别常量；ObjectWalker.visit 的 switch 直接匹配这些值。
     */
    static final int ARRAY = 0;
    static final int MAP = 1;
    static final int ITERABLE = 2;
    static final int OPTIONAL = 3;
    static final int OBJECT = 4;
    static final int SCALAR = 5;

    static final int[] NO_EDGES = new int[0];

    private static final Node SCALAR_NODE = new Node(SCALAR, false, null, NO_EDGES);
    private static final Node ARRAY_NODE = new Node(ARRAY, false, null, NO_EDGES);
    private static final Node MAP_NODE = new Node(MAP, false, null, NO_EDGES);
    private static final Node ITERABLE_NODE = new Node(ITERABLE, false, null, NO_EDGES);
    private static final Node OPTIONAL_NODE = new Node(OPTIONAL, false, null, NO_EDGES);

    /**
     * 运行时类 → 节点元数据：类别、是否可翻译与字段穿透计划一次判定。
     */
    private static final ClassValue<Node> NODES = new ClassValue<>() {
        @Override
        protected Node computeValue(Class<?> type) {
            if (type.isArray()) {
                return isOpaque(type.getComponentType()) ? SCALAR_NODE : ARRAY_NODE;
            }
            if (Map.class.isAssignableFrom(type)) {
                return MAP_NODE;
            }
            if (Iterable.class.isAssignableFrom(type)) {
                return ITERABLE_NODE;
            }
            if (Optional.class.isAssignableFrom(type)) {
                return OPTIONAL_NODE;
            }
            return isJdkType(type) ? SCALAR_NODE : buildObjectNode(type);
        }
    };

    private NodeClassifier() {
    }

    /**
     * 取指定类的节点元数据：分发类别、是否 Translatable、字段穿透索引。
     */
    static Node get(Class<?> type) {
        return NODES.get(type);
    }

    /**
     * 业务类的节点元数据：收集可穿透实例字段，并记下该类是否可翻译。
     * 字段只在声明类型可证明不可能承载翻译声明时跳过。
     */
    private static Node buildObjectNode(Class<?> type) {
        final boolean translatable = Translatable.class.isAssignableFrom(type);
        final Optional<FieldAccessors> holder = FieldAccessors.of(type);
        if (holder.isEmpty()) {
            return new Node(OBJECT, translatable, null, NO_EDGES);
        }
        final FieldAccessors accessors = holder.get();
        final List<Integer> indexes = new ArrayList<>();
        for (Field field : instanceFields(type)) {
            if (isOpaque(field.getType())) {
                continue;
            }
            // 按 Field 取索引而非按名字：父子同名字段在索引空间中是两个独立项，按名字只能命中其中一个
            final int index = accessors.getterIndexOfField(field);
            if (index < 0) {
                throw new IllegalStateException(
                        "Field " + field.getName() + " not readable in " + type.getName());
            }
            indexes.add(index);
        }
        if (indexes.isEmpty()) {
            return new Node(OBJECT, translatable, null, NO_EDGES);
        }
        final int[] edges = new int[indexes.size()];
        for (int i = 0; i < edges.length; i++) {
            edges[i] = indexes.get(i);
        }
        return new Node(OBJECT, translatable, accessors, edges);
    }

    /**
     * 可证明不可能承载翻译声明：叶子为基本类型，或 JDK 下的 final 类型且不是容器。
     * 用于字段声明类型与数组元素类型两处剪枝，数组先沿维度下钻到叶子。
     */
    private static boolean isOpaque(Class<?> type) {
        Class<?> leaf = type;
        while (leaf.isArray()) {
            leaf = leaf.getComponentType();
        }
        return leaf.isPrimitive()
                || (isJdkType(leaf)
                && Modifier.isFinal(leaf.getModifiers())
                && !Map.class.isAssignableFrom(leaf)
                && !Iterable.class.isAssignableFrom(leaf)
                && !Optional.class.isAssignableFrom(leaf));
    }

    /**
     * 类型自身及父类声明的实例字段，跳过 static 与合成字段；继承链遍历由 ByteBean {@link ReflectUtil} 提供。
     */
    private static List<Field> instanceFields(Class<?> type) {
        final List<Field> fields = new ArrayList<>();
        for (Field field : ReflectUtil.getFields(type)) {
            if (!Modifier.isStatic(field.getModifiers()) && !field.isSynthetic()) {
                fields.add(field);
            }
        }
        return fields;
    }

    /**
     * JDK 命名空间的类型：语言与框架内部类型，不进入字段穿透。
     */
    private static boolean isJdkType(Class<?> type) {
        final String name = type.getName();
        return name.startsWith("java.")
                || name.startsWith("javax.")
                || name.startsWith("jakarta.");
    }

    /**
     * 对象图节点元数据：分发类别；OBJECT 类别附带是否可翻译与字段穿透计划。
     */
    record Node(int kind, boolean translatable, FieldAccessors accessors, int[] edges) {
    }
}
