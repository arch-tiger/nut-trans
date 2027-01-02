package io.github.archtiger.nut.trans.core.internal.walk;

import io.github.archtiger.nut.trans.base.Translatable;
import org.jetbrains.annotations.ApiStatus;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对象图遍历器：唯一入口 {@link #apply(Object)} 输入根对象，返回发现的 {@link Translatable} 列表。
 * <p>
 * 在运行时实例对象图中按 DFS 找出全部 {@link Translatable} 对象，按发现顺序去重后装入列表；
 * 不分组、不执行翻译、不聚键，分组与执行由调用方负责。
 * <p>
 * 节点元数据（分发类别、是否可翻译、字段穿透计划）由 {@link NodeClassifier} 预先构建并按类缓存；
 * 本类只负责对象发现这一件事。
 * <p>
 * 容器（数组、Iterable、Map 值）逐层解包；容器自身若实现 {@link Translatable} 时先收集自身再解包，
 * 其内部字段不参与下钻。单值包装（Optional / AtomicReference 等）不属于容器，不参与解包。
 * 每次遍历中同一对象与同一容器只处理一次；递归深度超过 {@link #MAX_DEPTH} 时快速失败。
 * 容器与标量的分发类别常量直接引用 {@link NodeClassifier}。
 *
 * @author : LiXin
 * @since : 2026-12-12
 */
@ApiStatus.Internal
public final class ObjectWalker {

    /**
     * 递归深度兜底；仅防栈溢出，正常业务图不会触及。
     */
    private static final int MAX_DEPTH = 1000;

    /**
     * 身份去重表的占位值：写入即可判定是否首次，不承载信息。
     */
    private static final Object PRESENT = new Object();

    private ObjectWalker() {
    }

    /**
     * 从根实例出发按 DFS 收集 Translatable 对象并返回，根实例本身是容器时先解包。
     * 按 DFS 先序去重，同一实例只出现一次；列表按发现顺序排列。
     *
     * @param root 遍历起点，非 null
     * @return 已发现的可翻译对象，无匹配时为空列表
     * @throws IllegalStateException 实例字段不可读
     */
    public static List<Translatable> apply(Object root) {
        final Traversal traversal = new Traversal();
        traversal.visit(root, 0);
        return traversal.found;
    }

    /**
     * 单次遍历的状态：去重集合、收集结果；随调用结束回收，不跨调用复用。
     */
    private static final class Traversal {

        /**
         * 按 DFS 发现顺序累积，同一实例只出现一次。
         */
        private final List<Translatable> found = new ArrayList<>();

        /**
         * 对象与容器共用的身份去重表，值为占位常量：不按 equals，成环与共享容器都靠它剪枝。
         * 初始容量 16：小图一次分配即可覆盖，避免中等图（十余节点起）反复扩容重哈希。
         */
        private final IdentityHashMap<Object, Object> visited = new IdentityHashMap<>(16);

        /**
         * 遍历入口：按运行时类的节点元数据分发，JDK 标量与不可承载数组直接返回。
         */
        private void visit(Object value, int depth) {
            if (value == null) {
                return;
            }
            if (depth > MAX_DEPTH) {
                throw new IllegalStateException("Object graph traversal exceeds max depth " + MAX_DEPTH);
            }
            final NodeClassifier.Node node = NodeClassifier.get(value.getClass());
            switch (node.kind()) {
                case NodeClassifier.ARRAY -> {
                    if (visited.put(value, PRESENT) != null) {
                        return;
                    }
                    // 能走到这里的数组只含引用：基本类型元素的数组已在判定阶段记为标量
                    for (Object element : (Object[]) value) {
                        visit(element, depth + 1);
                    }
                }
                case NodeClassifier.MAP -> {
                    if (visited.put(value, PRESENT) != null) {
                        return;
                    }
                    collectContainer(value);
                    // 只遍历 value，key 一律不参与翻译：Map key 是身份标识，翻译会改写其字段、
                    // 破坏 equals/hashCode 稳定性导致 Map 无法定位自身条目，与 key 是否实现 Translatable 无关
                    for (Object element : ((Map<?, ?>) value).values()) {
                        visit(element, depth + 1);
                    }
                }
                case NodeClassifier.ITERABLE -> {
                    if (visited.put(value, PRESENT) != null) {
                        return;
                    }
                    collectContainer(value);
                    // 逐个解包；覆盖 List、Set、Queue 等所有集合实现
                    for (Object element : (Iterable<?>) value) {
                        visit(element, depth + 1);
                    }
                }
                case NodeClassifier.OBJECT -> walk(value, node, depth);
                default -> {
                    // SCALAR：JDK 值与不可承载数组，不进入去重与字段下钻
                }
            }
        }

        /**
         * 非容器对象的 DFS 主循环：可翻译的先收集再下钻；无出边且不可翻译的直接丢弃。
         */
        private void walk(Object instance, NodeClassifier.Node node, int depth) {
            final Field[] edges = node.edges();
            if (node.translatable()) {
                if (visited.put(instance, PRESENT) != null) {
                    return;
                }
                found.add((Translatable) instance);
            } else if (edges.length == 0) {
                // 叶子快路径：既收集不到也没有出边，跳过身份写入
                return;
            } else if (visited.put(instance, PRESENT) != null) {
                return;
            }

            for (Field field : edges) {
                visit(read(field, instance), depth + 1);
            }
        }

        /**
         * 读字段值；字段访问由 ReflectUtil 收集时尝试开放，失败即对象图异常，快速抛出。
         */
        private static Object read(Field field, Object instance) {
            try {
                return field.get(instance);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(
                        "Field " + field.getName() + " not readable in " + instance.getClass().getName(), e);
            }
        }

        /**
         * 容器自身实现 Translatable 时收集自身；数组不可能，仅有 Map / Iterable 走到这里。
         */
        private void collectContainer(Object container) {
            if (container instanceof Translatable translatable) {
                found.add(translatable);
            }
        }
    }
}
