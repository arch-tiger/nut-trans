package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.core.Translatable;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 对象图收集器：在运行时实例对象图中找出全部 {@link Translatable} 对象并返回列表，不执行翻译。
 * <p>
 * 容器（数组、Iterable、Map 值、Optional）逐层解包；非 Translatable 实例视为包装层，继续穿透其实例字段。
 * 字段只在声明类型可证明不可能承载翻译声明时跳过（基本类型、JDK final 非容器类型）；Object、接口与非 final 类型照常穿透。
 * 数组同样只在元素类型可证明不可承载时整支跳过。JDK 标量在 visit 入口按运行时类判定后直接跳过。
 * 每次遍历中同一对象与同一容器只处理一次：共享容器不会重复解包，成环不会重复。
 * 可翻译且无出边的对象只进收集结果，不再下钻；既不可翻译又无出边的对象直接丢弃，不进去重集合。
 * 容器自身若实现 {@link Translatable}（数组与 Optional 不可能，仅业务自定义的 Map / Iterable 实现会遇到），
 * 先收集自身再解包；容器不进 walk，其自身字段不参与下钻。
 * 每个运行时类的分发类别、可翻译判定与字段访问计划合并为一份节点元数据按类缓存；去重集合每次调用独立创建，不跨调用复用。
 * 递归深度超过 {@link #MAX_DEPTH} 时快速失败。
 *
 * @author : LiXin
 * @date : 2026-12-12
 */
public final class TransObjectWalker {

    /**
     * 收集器实例；无状态，遍历状态每次调用独立创建，外部经 {@link #instance()} 取用。
     */
    private static final TransObjectWalker INSTANCE = new TransObjectWalker();

    /**
     * 递归深度兜底；仅防栈溢出，正常业务图不会触及。
     */
    private static final int MAX_DEPTH = 1000;

    private static final int ARRAY = 0;
    private static final int MAP = 1;
    private static final int ITERABLE = 2;
    private static final int OPTIONAL = 3;
    private static final int OBJECT = 4;
    private static final int SCALAR = 5;

    private static final int[] NO_EDGES = new int[0];

    private static final Node SCALAR_NODE = new Node(SCALAR, false, null, NO_EDGES);
    private static final Node ARRAY_NODE = new Node(ARRAY, false, null, NO_EDGES);
    private static final Node MAP_NODE = new Node(MAP, false, null, NO_EDGES);
    private static final Node ITERABLE_NODE = new Node(ITERABLE, false, null, NO_EDGES);
    private static final Node OPTIONAL_NODE = new Node(OPTIONAL, false, null, NO_EDGES);

    /**
     * 运行时类 → 节点元数据：类别、是否可翻译与字段穿透计划一次判定，
     * 遍历每个值只查一次 {@code ClassValue}，walk 也不必再做接口 instanceof。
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
            return isJdkType(type) ? SCALAR_NODE : buildNode(type);
        }
    };

    private TransObjectWalker() {
    }

    /**
     * 返回收集器实例；无状态，可跨调用复用。
     */
    public static TransObjectWalker instance() {
        return INSTANCE;
    }

    /**
     * 从根实例出发收集 Translatable 对象并返回，根实例本身是容器时先解包。
     * 按 DFS 先序去重，同一实例只出现一次；列表按发现顺序排列。
     *
     * @param root 遍历起点，非 null
     * @return 已发现的可翻译对象，无匹配时为空列表
     * @throws IllegalStateException 实例字段不可读
     */
    public List<Translatable> apply(Object root) {
        return apply(root, null);
    }

    /**
     * 同上，并在发现可翻译对象的当场回调 {@code sink}，供调用方在同一次遍历中完成聚键等派生工作；
     * {@code sink} 为 null 时只返回列表。回调顺序与返回列表一致。
     *
     * @param root 遍历起点，非 null
     * @param sink 发现对象的回调，可为 null
     * @return 已发现的可翻译对象，无匹配时为空列表
     * @throws IllegalStateException 实例字段不可读
     */
    public List<Translatable> apply(Object root, Consumer<? super Translatable> sink) {
        final Traversal traversal = new Traversal(sink);
        traversal.visit(root, 0);
        return traversal.found;
    }

    /**
     * 单次遍历的状态：去重集合、收集结果与回调；随调用结束回收，不进收集器字段。
     */
    private static final class Traversal {

        private final Consumer<? super Translatable> sink;
        private final List<Translatable> found = new ArrayList<>();
        /**
         * 对象与容器共用的身份去重集合：不按 equals，成环与共享容器都靠它剪枝。
         */
        private final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>(1));

        private Traversal(Consumer<? super Translatable> sink) {
            this.sink = sink;
        }

        /**
         * 容器解包入口：按运行时类的节点元数据分发，非容器走 walk；JDK 标量与不可承载数组直接返回。
         */
        private void visit(Object value, int depth) {
            if (value == null) {
                return;
            }
            if (depth > MAX_DEPTH) {
                throw new IllegalStateException("Object graph traversal exceeds max depth " + MAX_DEPTH);
            }
            final Node node = NODES.get(value.getClass());
            switch (node.kind) {
                case ARRAY -> {
                    if (!visited.add(value)) {
                        return;
                    }
                    final int length = Array.getLength(value);
                    for (int i = 0; i < length; i++) {
                        visit(Array.get(value, i), depth + 1);
                    }
                }
                case MAP -> {
                    if (!visited.add(value)) {
                        return;
                    }
                    collect(value);
                    // 只遍历值，跳过 key：key 一般是 String/Enum 等不可翻译的标识
                    for (Object element : ((Map<?, ?>) value).values()) {
                        visit(element, depth + 1);
                    }
                }
                case ITERABLE -> {
                    if (!visited.add(value)) {
                        return;
                    }
                    collect(value);
                    // 逐个解包；覆盖 List、Set、Queue 等所有集合实现
                    for (Object element : (Iterable<?>) value) {
                        visit(element, depth + 1);
                    }
                }
                case OPTIONAL -> ((Optional<?>) value).ifPresent(element -> visit(element, depth + 1));
                case OBJECT -> walk(value, node, depth);
                default -> {
                    // SCALAR：JDK 值与不可承载数组，不进入去重与字段下钻
                }
            }
        }

        /**
         * 非容器对象的 DFS 主循环：可翻译的先收集再下钻；无出边且不可翻译的直接丢弃。
         */
        private void walk(Object instance, Node node, int depth) {
            final int[] edges = node.edges;
            if (node.translatable) {
                if (!visited.add(instance)) {
                    return;
                }
                final Translatable translatable = (Translatable) instance;
                found.add(translatable);
                if (sink != null) {
                    sink.accept(translatable);
                }
            } else if (edges.length == 0) {
                // 叶子快路径：既收集不到也没有出边，跳过身份写入
                return;
            } else if (!visited.add(instance)) {
                return;
            }

            final FieldAccessors accessors = node.accessors;
            for (int index : edges) {
                visit(accessors.get(index, instance), depth + 1);
            }
        }

        /**
         * 容器自身实现 Translatable 时收集自身；数组与 Optional 不可能，仅有 Map / Iterable 走到这里。
         */
        private void collect(Object container) {
            if (container instanceof Translatable translatable) {
                found.add(translatable);
                if (sink != null) {
                    sink.accept(translatable);
                }
            }
        }
    }

    /**
     * 业务类的节点元数据：收集可穿透实例字段，并记下该类是否可翻译。
     * 字段只在声明类型可证明不可能承载翻译声明时跳过。
     */
    private static Node buildNode(Class<?> type) {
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
     * 类型自身及父类声明的实例字段，跳过 static 与合成字段。
     */
    private static List<Field> instanceFields(Class<?> type) {
        final List<Field> fields = new ArrayList<>();
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && !field.isSynthetic()) {
                    fields.add(field);
                }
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
     * 单个运行时类的节点元数据：分发类别；OBJECT 类别附带是否可翻译与字段穿透计划。
     */
    private record Node(int kind, boolean translatable, FieldAccessors accessors, int[] edges) {
    }
}
