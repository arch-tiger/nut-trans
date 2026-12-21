package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.TransRegistry;

import java.util.*;

/**
 * 翻译执行器：一个类型全部翻译动作的运行时载体。
 * <p>
 * 自身不做校验、不做字段索引解析——构建期由 {@link ActionCompiler} 完成。
 * 本类持有编译后的 {@code Action[]} 与该类型的 {@code FieldAccessors}，
 * 执行期仅负责段内聚键（collectSegment）与段内回填（applySegment）。
 * 同一类型的执行器由本类的 {@code ClassValue} 缓存并被多个实例共享，构建结果不可变。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class Executor {

    private static final ClassValue<Executor> CACHE = new ClassValue<>() {
        @Override
        @SuppressWarnings("unchecked")
        protected Executor computeValue(Class<?> type) {
            return build((Class<? extends Translatable>) type);
        }
    };

    /**
     * 按类型私有锁：ClassValue 允许同一类的 computeValue 并发执行，注册扫描必须串行，
     * 否则两个线程同时 isRegistered=false → scan → register，后者抛 already registered。
     */
    private static final ClassValue<Object> SCAN_LOCKS = new ClassValue<>() {
        @Override
        protected Object computeValue(Class<?> type) {
            return new Object();
        }
    };

    private final FieldAccessors accessors;
    private final Action[] actions;

    private Executor(FieldAccessors accessors, Action[] actions) {
        this.accessors = accessors;
        this.actions = actions;
    }

    /**
     * 获取指定类型的执行器；首次获取时确保注解扫描完成、调用编译构建，字段不可用或声明非法时立即抛出。
     */
    public static Executor get(Class<? extends Translatable> type) {
        return CACHE.get(type);
    }

    /**
     * 段内聚键：同类连续对象按动作主序推进——每个动作的解析器与聚合集合只取一次，
     * 对象内层只做字段读取与集合写入。
     *
     * @param list  承载对象的列表
     * @param from  段起点（含）
     * @param to    段终点（不含）
     * @param forward 正向聚合表：解析器 → 码值集合
     * @param reverse 反向聚合表：解析器 → 译文集合
     */
    public void collectSegment(List<? extends Translatable> list, int from, int to,
                               Map<TransResolver<?, ?>, Set<Object>> forward,
                               Map<TransResolver<?, ?>, Set<Object>> reverse) {
        for (Action action : actions) {
            final Map<TransResolver<?, ?>, Set<Object>> table = action.forward() ? forward : reverse;
            final TransResolver<?, ?> resolver = action.resolver();
            final int readIndex = action.readIndex();
            // 集合只在首个非空键出现时创建：整段无键的动作既不分配也不回撤
            Set<Object> keys = table.get(resolver);
            for (int i = from; i < to; i++) {
                final Object key = accessors.get(readIndex, list.get(i));
                if (key != null) {
                    if (keys == null) {
                        keys = keysOf(table, resolver);
                    }
                    keys.add(key);
                }
            }
        }
    }

    /**
     * 段内回填：同类连续对象按动作主序推进，每个动作的结果表只取一次、段内复用。
     */
    public void applySegment(List<? extends Translatable> list, int from, int to, Context context) {
        for (Action action : actions) {
            action.applySegment(accessors, list, from, to, context);
        }
    }

    /**
     * 取解析器对应的聚合集合，缺省时新建；不用 computeIfAbsent，IdentityHashMap 未覆写它，默认实现会多一次探测。
     */
    private static Set<Object> keysOf(Map<TransResolver<?, ?>, Set<Object>> table, TransResolver<?, ?> resolver) {
        Set<Object> keys = table.get(resolver);
        if (keys == null) {
            keys = new HashSet<>(4);
            table.put(resolver, keys);
        }
        return keys;
    }

    private static Executor build(Class<? extends Translatable> type) {
        synchronized (SCAN_LOCKS.get(type)) {
            if (!TransRegistry.isRegistered(type)) {
                BindingScanner.scan(type);
            }
        }
        final Optional<FieldAccessors> holder = FieldAccessors.of(type);
        if (holder.isEmpty()) {
            throw new IllegalStateException("No accessible field in " + type.getName());
        }
        final FieldAccessors accessors = holder.get();
        final Action[] actions = ActionCompiler.compile(type, accessors, TransRegistry.get(type).values());
        return new Executor(accessors, actions);
    }
}
