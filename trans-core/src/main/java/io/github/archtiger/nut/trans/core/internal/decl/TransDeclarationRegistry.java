package io.github.archtiger.nut.trans.core.internal.decl;

import io.github.archtiger.nut.trans.base.Translatable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 翻译声明注册表：一个类一次性注册完整声明，注册后锁定。
 * <p>
 * 列表内同一目标字段重复立即抛异常；同一类二次注册同样抛异常。
 * 手动注册与注解扫描共用本入口，但同一类只由一方完成注册：已手动注册的类不再扫描注解，
 * 未注册的类由执行器首次构建时扫描并注册。缓存按类索引，类型卸载时随之回收。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class TransDeclarationRegistry {

    private static final ClassValue<AtomicReference<Map<String, TransDeclaration>>> CACHE = new ClassValue<>() {
        @Override
        protected AtomicReference<Map<String, TransDeclaration>> computeValue(Class<?> type) {
            return new AtomicReference<>();
        }
    };

    private TransDeclarationRegistry() {
    }

    /**
     * 注册业务类型的完整翻译声明，转为不可变 Map 后锁定。
     *
     * @param type  业务类型，非 null
     * @param metas 该类型的全部声明，非 null；空列表表示注册为空声明
     * @throws IllegalStateException 列表内目标字段重复，或该类型已注册（手动或扫描）
     */
    public static <T extends Translatable> void register(Class<T> type, List<TransDeclaration> metas) {
        Objects.requireNonNull(type, "type is null");
        Objects.requireNonNull(metas, "metas is null");
        final Map<String, TransDeclaration> table = new LinkedHashMap<>(Math.max(1, metas.size()));
        for (TransDeclaration meta : metas) {
            // target 是"被写入"方：同一个 target 只允许一条声明，多个 origin 可以共享同一 resolver 写不同 target
            if (table.putIfAbsent(meta.targetName(), meta) != null) {
                throw new IllegalStateException("Field " + meta.targetName()
                        + " has more than one translation declaration in " + type.getName());
            }
        }
        if (!CACHE.get(type).compareAndSet(null, Collections.unmodifiableMap(table))) {
            throw new IllegalStateException(type.getName() + " already registered");
        }
    }

    /**
     * 取该类型的声明表，未注册时返回空 Map；返回值即注册时锁定的不可变 Map，不再包装。
     */
    public static Map<String, TransDeclaration> get(Class<? extends Translatable> type) {
        final Map<String, TransDeclaration> table = CACHE.get(type).get();
        return table == null ? Collections.emptyMap() : table;
    }

    /**
     * 该类型是否已完成注册；执行器据此决定是否扫描注解。
     */
    public static boolean isRegistered(Class<? extends Translatable> type) {
        return CACHE.get(type).get() != null;
    }
}
