package io.github.archtiger.nut.trans.core.walker;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.bytebean.core.support.model.Holder;
import io.github.archtiger.nut.trans.core.Translatable;
import io.github.archtiger.nut.trans.core.executor.TransExecutor;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * 深度翻译探路器：在运行时实例对象图中找出 {@link Translatable} 对象并交给 {@link TransExecutor} 翻译。
 * <p>
 * 容器（数组、Iterable、Map 值、Optional）逐层解包；非 Translatable 实例视为包装层，继续穿透其实例字段。
 * 对象字段不按声明类型预剪枝；JDK 标量在 visit 入口直接跳过，数组仅在元素类型可证明不可能承载翻译声明时整支跳过。
 * 每次遍历中同一实例只处理一次，对象图成环不会重复执行。每个类的字段访问计划按运行时类缓存，不含翻译逻辑；
 * 去重集合按线程复用，避免每次调用重建。递归深度超过 {@link #MAX_DEPTH} 时快速失败。
 *
 * @author : LiXin
 * @date : 2026-12-12
 */
public final class TransObjectWalker {

    /**
     * 深度遍历器实例；无状态，字段计划由类级缓存维护。
     */
    public static final TransObjectWalker INSTANCE = new TransObjectWalker();

    private static final FieldTraversalPlan NO_EDGES = new FieldTraversalPlan(null, new int[0]);

    /**
     * 递归深度兜底；仅防栈溢出，正常业务图不会触及。
     */
    private static final int MAX_DEPTH = 1000;

    /**
     * 运行时类是否可穿透：非基本类型且不在 JDK 命名空间。
     * 判定提到 visit 入口，JDK 标量不进入去重、翻译判定与字段计划查询。
     */
    private static final ClassValue<Boolean> DESCENDABLE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return !type.isPrimitive() && !isJdkType(type);
        }
    };

    /**
     * 数组的元素类型沿维度下钻到叶子后，仍不可能承载翻译声明时整支跳过。
     * 判据：叶子是基本类型，或是 JDK 下的 final 类型且不是容器。
     */
    private static final ClassValue<Boolean> OPAQUE_ARRAY_COMPONENTS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            Class<?> leaf = type.getComponentType();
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
    };

    /**
     * 去重集合按线程借用与归还，避免每次调用重建；嵌套调用各取一个集合，互不干扰。
     */
    private static final ThreadLocal<Deque<Set<Object>>> VISITED_POOL =
            ThreadLocal.withInitial(ArrayDeque::new);

    /**
     * 运行时类 → 字段穿透计划；只描述"往哪些字段走"，与翻译动作无关。
     */
    private static final ClassValue<FieldTraversalPlan> PLANS = new ClassValue<>() {
        @Override
        protected FieldTraversalPlan computeValue(Class<?> type) {
            return buildPlan(type);
        }
    };

    private TransObjectWalker() {
    }

    /**
     * 从根实例出发发现并翻译 Translatable 对象；根实例本身是容器时先解包。
     *
     * @param root 遍历起点，非 null
     * @throws IllegalStateException 实例字段不可读
     */
    public void apply(Object root) {
        final Deque<Set<Object>> pool = VISITED_POOL.get();
        Set<Object> visited = pool.pollFirst();
        if (visited == null) {
            visited = Collections.newSetFromMap(new IdentityHashMap<>());
        }
        try {
            visit(root, visited, 0);
        } finally {
            visited.clear();
            pool.addFirst(visited);
        }
    }

    /**
     * 非容器对象的 DFS 主循环：成环剪枝 → Translatable 执行 → 字段下钻。
     */
    private void walk(Object instance, Set<Object> visited, int depth) {
        if (!visited.add(instance)) {
            return;
        }
        tryExecuteTranslatable(instance);

        final FieldTraversalPlan plan = PLANS.get(instance.getClass());
        final FieldAccessors accessors = plan.accessors();
        if (accessors == null) {
            return;
        }
        for (int index : plan.edgeIndexes()) {
            visit(accessors.get(index, instance), visited, depth + 1);
        }
    }

    /**
     * 实例实现 Translatable 时立即执行对应翻译器；否则零动作。
     */
    private static void tryExecuteTranslatable(Object instance) {
        if (instance instanceof Translatable translatable) {
            TransExecutor.get(translatable.getClass()).apply(translatable);
        }
    }

    /**
     * 容器解包入口：按运行时类型分发到具体解包函数；非容器走 walk。
     */
    private void visit(Object value, Set<Object> visited, int depth) {
        if (value == null) {
            return;
        }
        if (depth > MAX_DEPTH) {
            throw new IllegalStateException("Object graph traversal exceeds max depth " + MAX_DEPTH);
        }
        if (value.getClass().isArray()) {
            if (Boolean.TRUE.equals(OPAQUE_ARRAY_COMPONENTS.get(value.getClass()))) {
                return;
            }
            visitArray(value, visited, depth + 1);
            return;
        }
        if (value instanceof Map<?, ?> map) {
            visitMapValues(map, visited, depth + 1);
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            visitIterable(iterable, visited, depth + 1);
            return;
        }
        if (value instanceof Optional<?> optional) {
            optional.ifPresent(o -> visit(o, visited, depth + 1));
            return;
        }
        if (!DESCENDABLE.get(value.getClass())) {
            return;
        }
        walk(value, visited, depth + 1);
    }

    /**
     * 逐个递归数组元素；用 Array 反射 API 兼容所有基本类型与引用类型数组。
     */
    private void visitArray(Object array, Set<Object> visited, int depth) {
        final int length = Array.getLength(array);
        for (int i = 0; i < length; i++) {
            visit(Array.get(array, i), visited, depth);
        }
    }

    /**
     * 只遍历 Map 的值，跳过 key；key 一般是 String/Enum 等不可翻译的标识。
     */
    private void visitMapValues(Map<?, ?> map, Set<Object> visited, int depth) {
        for (Object value : map.values()) {
            visit(value, visited, depth);
        }
    }

    /**
     * 逐个递归 Iterable 元素；覆盖 List、Set、Queue 等所有集合实现。
     */
    private void visitIterable(Iterable<?> iterable, Set<Object> visited, int depth) {
        for (Object element : iterable) {
            visit(element, visited, depth);
        }
    }

    /**
     * 收集类的全部实例字段，不做声明类型可达性剪枝；JDK 类型不构建字段计划。
     */
    private static FieldTraversalPlan buildPlan(Class<?> type) {
        if (!DESCENDABLE.get(type)) {
            return NO_EDGES;
        }
        final Holder<FieldAccessors> holder = FieldAccessors.of(type);
        if (holder.isEmpty()) {
            return NO_EDGES;
        }
        final FieldAccessors accessors = holder.value();
        final List<Integer> indexes = new ArrayList<>();
        for (Field field : instanceFields(type)) {
            final int index = accessors.getterIndexOfName(field.getName());
            if (index < 0) {
                throw new IllegalStateException(
                        "Field " + field.getName() + " not readable in " + type.getName());
            }
            indexes.add(index);
        }
        if (indexes.isEmpty()) {
            return NO_EDGES;
        }
        final int[] edgeIndexes = new int[indexes.size()];
        for (int i = 0; i < edgeIndexes.length; i++) {
            edgeIndexes[i] = indexes.get(i);
        }
        return new FieldTraversalPlan(accessors, edgeIndexes);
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
     * 单个运行时类的字段穿透计划；accessors 为 null 表示无可穿透字段。
     */
    private record FieldTraversalPlan(FieldAccessors accessors, int[] edgeIndexes) {
    }
}
