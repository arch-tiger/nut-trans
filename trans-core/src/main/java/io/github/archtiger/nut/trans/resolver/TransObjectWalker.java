package io.github.archtiger.nut.trans.resolver;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.bytebean.core.support.model.Holder;
import io.github.archtiger.nut.trans.Translatable;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * 深度翻译探路器：在运行时实例对象图中找出 {@link Translatable} 对象并交给 {@link TransExecutor} 翻译。
 * <p>
 * 容器（数组、Iterable、Map 值、Optional）逐层解包；非 Translatable 实例视为包装层，继续穿透其实例字段。
 * 不按声明类型判断能否到达翻译声明，避免泛型变量、接口或抽象类的实际实现被误剪。
 * 每次遍历中同一实例只处理一次，对象图成环不会重复执行。每个类的字段访问计划按运行时类缓存，不含翻译逻辑。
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
        visit(root, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    /**
     * 非容器对象的 DFS 主循环：成环剪枝 → Translatable 执行 → 字段下钻。
     */
    private void walk(Object instance, Set<Object> visited) {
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
            visit(accessors.get(index, instance), visited);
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
    private void visit(Object value, Set<Object> visited) {
        if (value == null) {
            return;
        }
        if (value.getClass().isArray()) {
            visitArray(value, visited);
            return;
        }
        if (value instanceof Map<?, ?> map) {
            visitMapValues(map, visited);
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            visitIterable(iterable, visited);
            return;
        }
        if (value instanceof Optional<?> optional) {
            optional.ifPresent(o -> visit(o, visited));
            return;
        }
        walk(value, visited);
    }

    /**
     * 逐个递归数组元素；用 Array 反射 API 兼容所有基本类型与引用类型数组。
     */
    private void visitArray(Object array, Set<Object> visited) {
        final int length = Array.getLength(array);
        for (int i = 0; i < length; i++) {
            visit(Array.get(array, i), visited);
        }
    }

    /**
     * 只遍历 Map 的值，跳过 key；key 一般是 String/Enum 等不可翻译的标识。
     */
    private void visitMapValues(Map<?, ?> map, Set<Object> visited) {
        for (Object value : map.values()) {
            visit(value, visited);
        }
    }

    /**
     * 逐个递归 Iterable 元素；覆盖 List、Set、Queue 等所有集合实现。
     */
    private void visitIterable(Iterable<?> iterable, Set<Object> visited) {
        for (Object element : iterable) {
            visit(element, visited);
        }
    }

    /**
     * 收集类的全部实例字段，不做声明类型可达性剪枝；JDK 类型不构建字段计划。
     */
    private static FieldTraversalPlan buildPlan(Class<?> type) {
        if (!descendable(type)) {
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
     * 只下钻非 JDK 类型，避免进入语言与框架内部。
     */
    private static boolean descendable(Class<?> type) {
        final String name = type.getName();
        return !type.isPrimitive()
                && !name.startsWith("java.")
                && !name.startsWith("javax.")
                && !name.startsWith("jakarta.");
    }

    /**
     * 单个运行时类的字段穿透计划；accessors 为 null 表示无可穿透字段。
     */
    private record FieldTraversalPlan(FieldAccessors accessors, int[] edgeIndexes) {
    }
}
