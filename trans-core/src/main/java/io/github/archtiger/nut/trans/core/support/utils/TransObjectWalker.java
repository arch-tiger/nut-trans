package io.github.archtiger.nut.trans.core.support.utils;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.core.Translatable;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * 对象图收集器：在运行时实例对象图中找出全部 {@link Translatable} 对象并返回列表，不执行翻译。
 * <p>
 * 容器（数组、Iterable、Map 值、Optional）逐层解包；非 Translatable 实例视为包装层，继续穿透其实例字段。
 * 对象字段不按声明类型预剪枝；JDK 标量在 visit 入口直接跳过，数组仅在元素类型可证明不可能承载翻译声明时整支跳过。
 * 每次遍历中同一对象与同一容器只处理一次：共享容器不会重复解包，成环不会重复。
 * 容器自身若实现 {@link Translatable}（数组与 Optional 不可能，仅业务自定义的 Map / Iterable 实现会遇到），
 * 先收集自身再解包；容器不进 walk，其自身字段不参与下钻。
 * 每个类的字段访问计划按运行时类缓存，不含翻译逻辑；去重集合每次调用独立创建，不跨调用复用。
 * 递归深度超过 {@link #MAX_DEPTH} 时快速失败。
 *
 * @author : LiXin
 * @date : 2026-12-12
 */
public final class TransObjectWalker {

    /**
     * 收集器实例；无状态，字段计划由类级缓存维护，外部经 {@link #instance()} 取用。
     */
    private static final TransObjectWalker INSTANCE = new TransObjectWalker();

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
        final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        final List<Translatable> found = new ArrayList<>();
        visit(root, visited, found, 0);
        return found;
    }

    /**
     * 非容器对象的 DFS 主循环：成环剪枝 → Translatable 收集 → 字段下钻。
     */
    private void walk(Object instance, Set<Object> visited, List<Translatable> found, int depth) {
        if (!visited.add(instance)) {
            return;
        }
        if (instance instanceof Translatable translatable) {
            found.add(translatable);
        }

        final FieldTraversalPlan plan = PLANS.get(instance.getClass());
        final FieldAccessors accessors = plan.accessors();
        if (accessors == null) {
            return;
        }
        for (int index : plan.edgeIndexes()) {
            visit(accessors.get(index, instance), visited, found, depth + 1);
        }
    }

    /**
     * 容器解包入口：按运行时类型分发到具体解包函数；非容器走 walk。
     */
    private void visit(Object value, Set<Object> visited, List<Translatable> found, int depth) {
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
            if (!visited.add(value)) {
                return;
            }
            visitArray(value, visited, found, depth + 1);
            return;
        }
        if (value instanceof Map<?, ?> map) {
            if (!visited.add(value)) {
                return;
            }
            if (map instanceof Translatable translatable) {
                found.add(translatable);
            }
            visitMapValues(map, visited, found, depth + 1);
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            if (!visited.add(value)) {
                return;
            }
            if (iterable instanceof Translatable translatable) {
                found.add(translatable);
            }
            visitIterable(iterable, visited, found, depth + 1);
            return;
        }
        if (value instanceof Optional<?> optional) {
            optional.ifPresent(o -> visit(o, visited, found, depth + 1));
            return;
        }
        if (!DESCENDABLE.get(value.getClass())) {
            return;
        }
        walk(value, visited, found, depth + 1);
    }

    /**
     * 逐个递归数组元素；用 Array 反射 API 兼容所有基本类型与引用类型数组。
     */
    private void visitArray(Object array, Set<Object> visited, List<Translatable> found, int depth) {
        final int length = Array.getLength(array);
        for (int i = 0; i < length; i++) {
            visit(Array.get(array, i), visited, found, depth);
        }
    }

    /**
     * 只遍历 Map 的值，跳过 key；key 一般是 String/Enum 等不可翻译的标识。
     */
    private void visitMapValues(Map<?, ?> map, Set<Object> visited, List<Translatable> found, int depth) {
        for (Object value : map.values()) {
            visit(value, visited, found, depth);
        }
    }

    /**
     * 逐个递归 Iterable 元素；覆盖 List、Set、Queue 等所有集合实现。
     */
    private void visitIterable(Iterable<?> iterable, Set<Object> visited, List<Translatable> found, int depth) {
        for (Object element : iterable) {
            visit(element, visited, found, depth);
        }
    }

    /**
     * 收集类的全部实例字段，不做声明类型可达性剪枝；JDK 类型不构建字段计划。
     */
    private static FieldTraversalPlan buildPlan(Class<?> type) {
        if (!DESCENDABLE.get(type)) {
            return NO_EDGES;
        }
        final Optional<FieldAccessors> holder = FieldAccessors.of(type);
        if (holder.isEmpty()) {
            return NO_EDGES;
        }
        final FieldAccessors accessors = holder.get();
        final List<Integer> indexes = new ArrayList<>();
        for (Field field : instanceFields(type)) {
            // 按 Field 取索引而非按名字：父子同名字段在索引空间中是两个独立项，按名字只能命中其中一个
            final int index = accessors.getterIndexOfField(field);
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
