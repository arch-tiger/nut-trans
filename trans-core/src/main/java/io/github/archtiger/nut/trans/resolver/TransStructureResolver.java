package io.github.archtiger.nut.trans.resolver;

import io.github.archtiger.nut.trans.TransBinding;
import io.github.archtiger.nut.trans.Translatable;
import io.github.archtiger.nut.trans.spec.TransEdge;
import io.github.archtiger.nut.trans.spec.TransMeta;
import io.github.archtiger.nut.trans.spec.TransNode;
import io.github.archtiger.nut.trans.spec.TransStructure;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 翻译结构解析器：从根类型出发，递归描述可达的翻译对象关系图。
 * <p>
 * 节点是类型，边是指向嵌套翻译对象的字段；节点以类型为键存储，自引用与互引用只保留一条边，
 * 结构本身无循环引用。只保留自身有翻译声明或能到达翻译声明的类型，无关中间类型不进入结果。
 * 字段按声明类型建图：容器逐层解包，泛型变量与接口实现类不追溯。
 * 解析器实例按 {@link TransBinding#resolver()} 获取，调用前需先完成注册。
 *
 * @author : LiXin
 * @date : 2026/12/12
 */
public final class TransStructureResolver {

    private static final ClassValue<TransStructure> STRUCTURES = new ClassValue<>() {
        @Override
        protected TransStructure computeValue(Class<?> type) {
            return build(type);
        }
    };

    private TransStructureResolver() {
    }

    /**
     * 获取根类型的翻译结构。
     *
     * @param root 解析起点类型，不必实现 {@link Translatable}
     * @throws IllegalStateException    声明的解析器未注册
     * @throws IllegalArgumentException {@link TransBinding} 标注在 static 字段上
     */
    public static TransStructure resolve(Class<?> root) {
        Objects.requireNonNull(root, "root must not be null");
        return STRUCTURES.get(root);
    }

    private static TransStructure build(Class<?> root) {
        final Map<Class<?>, TransNode> nodes = new LinkedHashMap<>();
        collect(root, nodes);
        return new TransStructure(root, retainReachable(root, nodes));
    }

    /**
     * 深度优先收集全部可达类型；先占位再回填，环到此即止。
     */
    private static void collect(Class<?> type, Map<Class<?>, TransNode> nodes) {
        if (nodes.containsKey(type)) {
            return;
        }
        nodes.put(type, new TransNode(type, List.of(), List.of()));
        final List<TransEdge> edges = new ArrayList<>();
        for (Field field : instanceFields(type)) {
            final Class<?> target = targetType(field.getGenericType());
            if (target == null || !descendable(target)) {
                continue;
            }
            edges.add(new TransEdge(field.getName(), target));
            collect(target, nodes);
        }
        nodes.put(type, new TransNode(type, bindings(type), edges));
    }

    /**
     * 反向可达：保留自身有翻译声明、或能到达翻译声明的类型；环不影响判定。
     */
    private static Map<Class<?>, TransNode> retainReachable(Class<?> root, Map<Class<?>, TransNode> nodes) {
        final Map<Class<?>, List<Class<?>>> parents = new HashMap<>();
        final Set<Class<?>> reachable = new HashSet<>();
        final Deque<Class<?>> queue = new ArrayDeque<>();
        for (TransNode node : nodes.values()) {
            for (TransEdge edge : node.edges()) {
                parents.computeIfAbsent(edge.targetType(), key -> new ArrayList<>()).add(node.type());
            }
            if (!node.metas().isEmpty() && reachable.add(node.type())) {
                queue.add(node.type());
            }
        }
        while (!queue.isEmpty()) {
            for (Class<?> parent : parents.getOrDefault(queue.poll(), List.of())) {
                if (reachable.add(parent)) {
                    queue.add(parent);
                }
            }
        }
        final Map<Class<?>, TransNode> retained = new LinkedHashMap<>(nodes.size());
        for (TransNode node : nodes.values()) {
            if (node.type() != root && !reachable.contains(node.type())) {
                continue;
            }
            final List<TransEdge> edges = new ArrayList<>(node.edges().size());
            for (TransEdge edge : node.edges()) {
                if (reachable.contains(edge.targetType())) {
                    edges.add(edge);
                }
            }
            retained.put(node.type(), edges.size() == node.edges().size()
                    ? node : new TransNode(node.type(), node.metas(), edges));
        }
        return retained;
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
     * 解包容器与通配符，得到字段最终指向的类型；Map 只取值，泛型变量不解析。
     */
    private static Class<?> targetType(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz.isArray() ? targetType(clazz.getComponentType()) : clazz;
        }
        if (type instanceof ParameterizedType parameterized) {
            if (!(parameterized.getRawType() instanceof Class<?> raw)) {
                return null;
            }
            final Type[] arguments = parameterized.getActualTypeArguments();
            if (Map.class.isAssignableFrom(raw)) {
                return arguments.length == 2 ? targetType(arguments[1]) : null;
            }
            if (Iterable.class.isAssignableFrom(raw) || raw == Optional.class) {
                return arguments.length == 1 ? targetType(arguments[0]) : null;
            }
            return raw;
        }
        if (type instanceof WildcardType wildcard) {
            return targetType(wildcard.getUpperBounds()[0]);
        }
        return null;
    }

    /**
     * 只下钻非 JDK 类型，避免结构进入语言与框架内部。
     */
    private static boolean descendable(Class<?> type) {
        final String name = type.getName();
        return !type.isPrimitive()
                && !name.startsWith("java.")
                && !name.startsWith("javax.")
                && !name.startsWith("jakarta.");
    }

    /**
     * 扫描类型自身声明的 {@link TransBinding} 字段，构建翻译元数据。
     */
    private static List<TransMeta<?, ?>> bindings(Class<?> type) {
        if (!Translatable.class.isAssignableFrom(type)) {
            return List.of();
        }
        final Field[] fields = type.getDeclaredFields();
        final List<TransMeta<?, ?>> metas = new ArrayList<>(fields.length);
        for (Field field : fields) {
            final TransBinding binding = field.getAnnotation(TransBinding.class);
            if (binding == null) {
                continue;
            }
            if (Modifier.isStatic(field.getModifiers())) {
                throw new IllegalArgumentException(
                        TransBinding.class.getName() + " field " + field.getName()
                                + " in " + type.getName() + " must not be static");
            }
            final TransResolver<?, ?> translator = TransResolver.of(binding.resolver());
            metas.add(TransMeta.of(field, translator));
        }
        return metas;
    }
}
