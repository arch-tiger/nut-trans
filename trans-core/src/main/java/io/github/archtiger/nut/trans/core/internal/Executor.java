package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.base.TransBinding;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * 翻译执行器：一个类型全部翻译动作的运行时载体。
 * <p>
 * 自身不做校验、不做字段索引解析——构建期由 {@link ActionCompiler} 完成。
 * 本类持有编译后的 {@code Action[]} 与该类型的 {@code FieldAccessors}，
 * 执行期只做两件事：把实例按解析器分组（{@link #group}）、按指定解析器聚键（{@link #collect}）与回填（{@link #apply}）。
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
    /**
     * 本类动作涉及的解析器，按身份去重、保持动作顺序；构建期算好，分组期只读
     */
    private final TransResolver<?, ?>[] resolvers;

    private Executor(FieldAccessors accessors, Action[] actions, TransResolver<?, ?>[] resolvers) {
        this.accessors = accessors;
        this.actions = actions;
        this.resolvers = resolvers;
    }

    /**
     * 获取指定类型的执行器；首次获取时确保注解扫描完成、调用编译构建，字段不可用或声明非法时立即抛出。
     */
    public static Executor get(Class<? extends Translatable> type) {
        return CACHE.get(type);
    }

    /**
     * 把实例登记到它涉及的每个解析器分组：一个实例对每个解析器只出现一次，
     * 即使同类型有多条声明共用同一解析器。无声明的类型不进任何分组。
     */
    public static void group(Map<TransResolver<?, ?>, List<Translatable>> groups, Translatable instance) {
        for (TransResolver<?, ?> resolver : get(instance.getClass()).resolvers) {
            groups.computeIfAbsent(resolver, key -> new ArrayList<>(4)).add(instance);
        }
    }

    /**
     * 按指定解析器聚键：只处理该解析器的动作，按方向把非空字段值并入正/反聚合表。
     * 解析器身份相同才处理，不用 equals；一次调用只登记当前实例，跨实例累积由调用方负责。
     */
    public void collect(Translatable instance, TransResolver<?, ?> resolver,
                        Map<TransResolver<?, ?>, Set<Object>> codes,
                        Map<TransResolver<?, ?>, Set<Object>> values) {
        for (Action action : actions) {
            if (action.resolver() != resolver) {
                continue;
            }
            final Object key = accessors.get(action.readIndex(), instance);
            if (key == null) {
                continue;
            }
            final Map<TransResolver<?, ?>, Set<Object>> table = action.forward() ? codes : values;
            Set<Object> keys = table.get(resolver);
            if (keys == null) {
                keys = keysOf(table, resolver);
            }
            keys.add(key);
        }
    }

    /**
     * 按指定解析器回填：只处理该解析器的动作，查对应方向的结果表写字段。
     */
    public void apply(Translatable instance, TransResolver<?, ?> resolver, Context context) {
        for (Action action : actions) {
            if (action.resolver() != resolver) {
                continue;
            }
            action.apply(accessors, instance, context);
        }
    }

    /**
     * 取解析器对应的聚合集合，缺省时新建。
     */
    private static Set<Object> keysOf(Map<TransResolver<?, ?>, Set<Object>> table, TransResolver<?, ?> resolver) {
        return table.computeIfAbsent(resolver, k -> new HashSet<>(4));
    }

    private static Executor build(Class<? extends Translatable> type) {
        synchronized (SCAN_LOCKS.get(type)) {
            if (!TransDeclarationRegistry.isRegistered(type)) {
                scan(type);
            }
        }
        final Optional<FieldAccessors> holder = FieldAccessors.of(type);
        if (holder.isEmpty()) {
            throw new IllegalStateException("No accessible field in " + type.getName());
        }
        final FieldAccessors accessors = holder.get();
        final Action[] actions = ActionCompiler.compile(type, accessors, TransDeclarationRegistry.get(type).values());
        return new Executor(accessors, actions, distinctResolvers(actions));
    }

    /**
     * 从动作序列提取解析器身份去重列表：同一解析器可对应多条声明（不同方向或不同字段），只保留一份。
     */
    private static TransResolver<?, ?>[] distinctResolvers(Action[] actions) {
        final List<TransResolver<?, ?>> resolvers = new ArrayList<>(actions.length);
        for (Action action : actions) {
            boolean seen = false;
            for (TransResolver<?, ?> resolver : resolvers) {
                if (resolver == action.resolver()) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                resolvers.add(action.resolver());
            }
        }
        return resolvers.toArray(new TransResolver<?, ?>[0]);
    }

    /**
     * 扫描类型及其父类声明的字段，把带 {@link TransBinding} 的目标字段一次性注册。
     * 继承链上子类同名字段遮蔽父类时，跳过父类那份；static 与合成字段跳过；
     * from 字段沿继承链向上到 Object 仍未找到时立即抛异常。
     *
     * @param type 业务类型，非 null
     */
    private static void scan(Class<? extends Translatable> type) {
        final List<TransDeclaration> metas = new ArrayList<>();
        final Set<String> shadowed = new HashSet<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) continue;
                if (!shadowed.add(field.getName())) continue; // 被下层遮蔽
                if (field.getAnnotation(TransBinding.class) != null) {
                    metas.add(TransDeclaration.of(field));
                }
            }
        }
        TransDeclarationRegistry.register(type, metas);
    }
}
