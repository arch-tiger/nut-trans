package io.github.archtiger.nut.trans.resolver;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.bytebean.core.support.model.Holder;
import io.github.archtiger.nut.trans.*;
import io.github.archtiger.nut.trans.spec.TransEdge;
import io.github.archtiger.nut.trans.spec.TransNode;

import java.lang.reflect.Array;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 深度翻译遍历计划：按翻译结构预解析边字段索引，执行时遍历实例对象图。
 * <p>
 * 边按声明类型遍历，容器逐层解包；同一实例只处理一次，环不会重复执行。
 * 计划由 {@link TransKit#applyDeep(Object)} 按根类型构建并缓存，构建结果不可变。
 *
 * @author : LiXin
 * @date : 2026/12/12
 */
public final class TransTraversal {

    private static final int[] EMPTY_INDEXES = new int[0];
    private static final Class<?>[] EMPTY_TYPES = new Class<?>[0];

    /**
     * 遍历起点类型，对应结构图的根节点。
     */
    private final Class<?> rootType;

    /**
     * 类型 → 节点执行信息，与结构图节点一一对应。
     */
    private final Map<Class<?>, Node> nodes;

    private TransTraversal(Class<?> rootType, Map<Class<?>, Node> nodes) {
        this.rootType = rootType;
        this.nodes = nodes;
    }

    /**
     * 按根类型的翻译结构构建遍历计划；边字段不可读或节点计划非法时立即抛出。
     */
    public static TransTraversal of(Class<?> rootType) {
        final TransStructure structure = TransStructureResolver.resolve(rootType);
        final Map<Class<?>, Node> nodes = new LinkedHashMap<>(structure.nodes().size());
        for (TransNode node : structure.nodes().values()) {
            final TransPlan plan = node.metas().isEmpty() ? null : TransPlan.of(translatable(node.type()));
            if (node.edges().isEmpty()) {
                nodes.put(node.type(), new Node(plan, null, EMPTY_INDEXES, EMPTY_TYPES));
                continue;
            }
            final Holder<FieldAccessors> holder = FieldAccessors.of(node.type());
            if (holder.isEmpty()) {
                throw new IllegalStateException("No accessible field in " + node.type().getName());
            }
            final FieldAccessors accessors = holder.value();
            final int[] indexes = new int[node.edges().size()];
            final Class<?>[] types = new Class<?>[node.edges().size()];
            int i = 0;
            for (TransEdge edge : node.edges()) {
                final int index = accessors.getterIndexOfName(edge.fieldName());
                if (index < 0) {
                    throw new IllegalStateException(
                            "Field " + edge.fieldName() + " not readable in " + node.type().getName());
                }
                indexes[i] = index;
                types[i] = edge.targetType();
                i++;
            }
            nodes.put(node.type(), new Node(plan, accessors, indexes, types));
        }
        return new TransTraversal(rootType, nodes);
    }

    /**
     * 遍历根对象可达的翻译节点，逐节点执行计划。
     */
    public void apply(Object root) {
        final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        walk(rootType, root, visited);
    }

    private void walk(Class<?> type, Object instance, Set<Object> visited) {
        if (!visited.add(instance)) {
            return;
        }
        final Node node = nodes.get(type);
        if (node.plan() != null) {
            node.plan().apply((Translatable) instance);
        }
        final FieldAccessors accessors = node.accessors();
        if (accessors == null) {
            return;
        }
        final int[] indexes = node.edgeIndexes();
        final Class<?>[] types = node.edgeTypes();
        for (int i = 0; i < indexes.length; i++) {
            visit(types[i], accessors.get(indexes[i], instance), visited);
        }
    }

    /**
     * 解包容器后继续遍历，容器范围与结构解包规则一致。
     */
    private void visit(Class<?> type, Object value, Set<Object> visited) {
        if (value == null) {
            return;
        }
        if (value.getClass().isArray()) {
            final int length = Array.getLength(value);
            for (int i = 0; i < length; i++) {
                visit(type, Array.get(value, i), visited);
            }
            return;
        }
        if (value instanceof Map<?, ?> map) {
            for (Object element : map.values()) {
                visit(type, element, visited);
            }
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object element : iterable) {
                visit(type, element, visited);
            }
            return;
        }
        if (value instanceof Optional<?> optional) {
            if (optional.isPresent()) {
                visit(type, optional.get(), visited);
            }
            return;
        }
        walk(type, value, visited);
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Translatable> translatable(Class<?> type) {
        return (Class<? extends Translatable>) type;
    }

    private record Node(
            // 该类型的执行计划；无翻译声明时为 null
            TransPlan plan,
            // 边字段读取器；无边时为 null
            FieldAccessors accessors,
            // 与 edges 对齐的字段索引
            int[] edgeIndexes,
            // 与 edges 对齐的目标类型
            Class<?>[] edgeTypes
    ) {
    }
}
