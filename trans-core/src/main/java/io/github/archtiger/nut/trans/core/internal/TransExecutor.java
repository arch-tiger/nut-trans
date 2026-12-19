package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.core.TransMeta;
import io.github.archtiger.nut.trans.core.TransRegistry;
import io.github.archtiger.nut.trans.core.TransResolver;
import io.github.archtiger.nut.trans.core.Translatable;
import io.github.archtiger.nut.trans.core.policy.TransPolicy;

import java.util.*;

/**
 * 翻译执行器：一个类型全部翻译动作的执行序列。
 * <p>
 * 构建期读取注册表元数据，借 {@link FieldAccessors} 把字段名解析为统一索引并校验；
 * 收集阶段复用同一份动作与索引登记 FORWARD 码值，回填阶段按索引查快照写字段。
 * 同一类型的执行器由本类缓存并被多个实例共享，构建结果不可变，由 {@link TransKit} 编排取用。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class TransExecutor {

    private static final ClassValue<TransExecutor> CACHE = new ClassValue<>() {
        @Override
        @SuppressWarnings("unchecked")
        protected TransExecutor computeValue(Class<?> type) {
            return build((Class<? extends Translatable>) type);
        }
    };

    private final FieldAccessors accessors;
    private final TransAction[] actions;

    private TransExecutor(FieldAccessors accessors, TransAction[] actions) {
        this.accessors = accessors;
        this.actions = actions;
    }

    /**
     * 收集这个实例的待解析键：按执行计划逐动作读取字段（FORWARD 读 origin 码值、REVERSE 读 target 译文），
     * 直接并入任务级聚合表，不产生每实例的中间集合；空值跳过，键按 equals 去重，
     * 不解析、不写字段、不接触上下文。
     *
     * @param translatable 待收集实例
     * @param forward     正向聚合表：解析器 → 码值集合
     * @param reverse     反向聚合表：解析器 → 译文集合
     * @throws NullPointerException 入参为 null
     */
    public static void collectKeys(Translatable translatable,
                                   Map<TransResolver<?, ?>, Set<Object>> forward,
                                   Map<TransResolver<?, ?>, Set<Object>> reverse) {
        Objects.requireNonNull(translatable, "translatable is null");
        final TransExecutor executor = get(translatable.getClass());
        for (TransAction action : executor.actions) {
            final TransResolver<?, ?> resolver = action.meta().resolver();
            if (action.forward()) {
                final Object code = executor.accessors.get(action.originIndex(), translatable);
                if (code != null) {
                    keysOf(forward, resolver).add(code);
                }
            } else {
                final Object value = executor.accessors.get(action.targetIndex(), translatable);
                if (value != null) {
                    keysOf(reverse, resolver).add(value);
                }
            }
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

    /**
     * 回填阶段：对实例执行全部动作，从上下文快照取结果写字段。策略由各动作 meta 指定，执行端不关心。
     */
    public void apply(Translatable instance, TransContext context) {
        for (TransAction action : actions) {
            action.apply(accessors, instance, context);
        }
    }

    /**
     * 获取指定类型的执行器；首次获取时构建并缓存，字段不可用或声明非法时立即抛出，不静默跳过。
     */
    public static TransExecutor get(Class<? extends Translatable> type) {
        return CACHE.get(type);
    }

    private static TransExecutor build(Class<? extends Translatable> type) {
        final Map<String, TransMeta<?, ?>> metas = TransRegistry.get(type);
        if (metas.isEmpty()) {
            return new TransExecutor(null, new TransAction[0]);
        }

        final Optional<FieldAccessors> holder = FieldAccessors.of(type);
        if (holder.isEmpty()) {
            throw new IllegalStateException("No accessible field in " + type.getName());
        }
        final FieldAccessors accessors = holder.get();

        final List<TransAction> actions = new ArrayList<>(metas.size());
        final Map<Integer, String> writes = new HashMap<>(metas.size());
        final Map<Integer, String> reads = new HashMap<>(metas.size());
        for (TransMeta<?, ?> meta : metas.values()) {
            final int originIndex = accessors.getterIndexOfName(meta.originName());
            if (originIndex < 0) {
                throw new IllegalStateException(
                        "Origin field " + meta.originName() + " not found in " + type.getName());
            }
            final int targetIndex = accessors.setterIndexOfName(meta.targetName());
            if (targetIndex < 0) {
                throw new IllegalStateException(
                        "Target field " + meta.targetName() + " not writable in " + type.getName());
            }
            if (originIndex == targetIndex) {
                throw new IllegalStateException(
                        "Origin and target must differ: " + meta.originName() + " in " + type.getName());
            }
            final boolean reverse = meta.policy() == TransPolicy.REVERSE;
            final int writeIndex;
            if (reverse) {
                writeIndex = accessors.setterIndexOfName(meta.originName());
                if (writeIndex < 0) {
                    throw new IllegalStateException(
                            "Origin field " + meta.originName() + " not writable in " + type.getName());
                }
            } else {
                writeIndex = targetIndex;
            }
            final String writeField = reverse ? meta.originName() : meta.targetName();
            if (writes.putIfAbsent(writeIndex, writeField) != null) {
                throw new IllegalStateException(
                        "Field " + writeField + " written by more than one declaration in " + type.getName());
            }
            reads.put(reverse ? targetIndex : originIndex, reverse ? meta.targetName() : meta.originName());
            actions.add(new TransAction(originIndex, targetIndex, meta));
        }
        writes.forEach((index, field) -> {
            final String readField = reads.get(index);
            if (readField != null) {
                throw new IllegalStateException("Field " + field + " written by one declaration and read by "
                        + "another, so the result depends on action order: " + type.getName());
            }
        });
        return new TransExecutor(accessors, actions.toArray(new TransAction[0]));
    }
}
