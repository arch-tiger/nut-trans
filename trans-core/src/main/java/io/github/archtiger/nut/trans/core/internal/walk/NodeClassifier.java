package io.github.archtiger.nut.trans.core.internal.walk;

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
 * 再按 {@code kind} 分发即可，不必再做 instanceof 或类型判定。
 * <p>
 * 字段穿透计划直接持反射 {@link Field}——字段访问由 ByteBean {@link ReflectUtil} 收集时尝试开放，
 * 遍历只读值，不需要字节码访问器；访问器留给真正执行翻译的
 * {@link io.github.archtiger.nut.trans.core.internal.plan.Executor} 构建。
 * 节点元数据按类由 {@code ClassValue} 缓存，类型卸载时随之回收；容器与标量的节点是单例常量，
 * 只有 OBJECT 类别的节点需要在首次访问时构建字段穿透计划。
 *
 * @author : LiXin
 * @date : 2026-12-21
 */
final class NodeClassifier {

    /**
     * 对象图节点元数据：分发类别；OBJECT 类别附带是否可翻译与字段数组。
     * 父子同名字段是数组中的两个独立 {@link Field}，遮蔽天然各读各的槽位。
     */
    record Node(int kind, boolean translatable, Field[] edges) {
    }

    /**
     * 容器与对象图类别常量；ObjectWalker.visit 的 switch 直接匹配这些值。
     */
    static final int ARRAY = 0;
    static final int MAP = 1;
    static final int ITERABLE = 2;
    static final int OPTIONAL = 3;
    static final int OBJECT = 4;
    static final int SCALAR = 5;

    static final Field[] NO_EDGES = new Field[0];

    private static final Node SCALAR_NODE = new Node(SCALAR, false, NO_EDGES);
    private static final Node ARRAY_NODE = new Node(ARRAY, false, NO_EDGES);
    private static final Node MAP_NODE = new Node(MAP, false, NO_EDGES);
    private static final Node ITERABLE_NODE = new Node(ITERABLE, false, NO_EDGES);
    private static final Node OPTIONAL_NODE = new Node(OPTIONAL, false, NO_EDGES);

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
            return isDescendable(type) ? buildObjectNode(type) : SCALAR_NODE;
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
     * 声明类位于 JDK 模块的字段与声明类型可证明不可能承载翻译声明的字段一并跳过。
     */
    private static Node buildObjectNode(Class<?> type) {
        final boolean translatable = Translatable.class.isAssignableFrom(type);
        final List<Field> edges = new ArrayList<>();
        for (Field field : instanceFields(type)) {
            // JDK 父类声明的字段（如 Throwable.backtrace）受模块规则限制不可读，也承载不了翻译声明
            if (isJdkModule(field.getDeclaringClass()) || isOpaque(field.getType())) {
                continue;
            }
            // ReflectUtil.getFields 收集时已 trySetAccessible，这里不再重复开放访问
            edges.add(field);
        }
        return edges.isEmpty()
                ? new Node(OBJECT, translatable, NO_EDGES)
                : new Node(OBJECT, translatable, edges.toArray(new Field[0]));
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
                || (isJdkModule(leaf)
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
     * 是否可穿透实例字段：运行时类为 Translatable，或经 DescendableCache 登记为可钻。
     */
    private static boolean isDescendable(Class<?> type) {
        return Translatable.class.isAssignableFrom(type) || DescendableCache.isRegistered(type);
    }

    /**
     * 类是否来自 JDK 命名模块（java. / jdk.）。用于字段声明类过滤，避开模块规则下不可读的字段。
     */
    private static boolean isJdkModule(Class<?> type) {
        final Module module = type.getModule();
        if (!module.isNamed()) {
            return false;
        }
        final String name = module.getName();
        return name.startsWith("java.") || name.startsWith("jdk.");
    }

}
