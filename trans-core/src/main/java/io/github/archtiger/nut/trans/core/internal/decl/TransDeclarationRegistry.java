package io.github.archtiger.nut.trans.core.internal.decl;

import io.github.archtiger.bytebean.core.ReflectUtil;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.Translatable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 翻译声明注册表：按业务类型缓存扫描结果，无声明时缓存 {@link Optional#empty()}。
 * <p>
 * 注解扫描与缓存同在此处，外部只需 {@link #get}；首次 get 时扫描并锁定结果，之后只读复用。
 * 同一目标字段被多条声明写入时立即抛异常。缓存不失效，类型卸载时随之回收。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class TransDeclarationRegistry {

    private static final ClassValue<Optional<Map<String, TransDeclaration>>> CACHE = new ClassValue<>() {
        @Override
        @SuppressWarnings("unchecked")
        protected Optional<Map<String, TransDeclaration>> computeValue(Class<?> type) {
            return scan((Class<? extends Translatable>) type);
        }
    };

    private TransDeclarationRegistry() {
    }

    /**
     * 取该类型的声明表：首次调用扫描注解，无声明缓存为空 Optional，之后只读复用。
     */
    public static Optional<Map<String, TransDeclaration>> get(Class<? extends Translatable> type) {
        Objects.requireNonNull(type, "type is null");
        return CACHE.get(type);
    }

    /**
     * 沿继承链收集 {@link TransBind} 声明；子类同名字段遮蔽父类时跳过父类那份，
     * static 与合成字段跳过。字段来自 ByteBean {@link ReflectUtil#getFields}。
     */
    private static Optional<Map<String, TransDeclaration>> scan(Class<? extends Translatable> type) {
        final List<TransDeclaration> metas = new ArrayList<>();
        final Set<String> shadowed = new HashSet<>();
        for (Field field : ReflectUtil.getFields(type)) {
            if (field.isSynthetic()) continue;
            if (Modifier.isStatic(field.getModifiers())) {
                if (field.getAnnotation(TransBind.class) != null) {
                    throw new IllegalStateException(TransBind.class.getName() + " field "
                            + field.getName() + " in " + field.getDeclaringClass().getName() + " must not be static");
                }
                continue;
            }
            if (!shadowed.add(field.getName())) continue;
            if (field.getAnnotation(TransBind.class) != null) {
                metas.add(TransDeclaration.of(field));
            }
        }
        if (metas.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, TransDeclaration> table = new HashMap<>(metas.size());
        for (TransDeclaration meta : metas) {
            if (table.putIfAbsent(meta.targetName(), meta) != null) {
                throw new IllegalStateException("Field " + meta.targetName()
                        + " has more than one translation declaration in " + type.getName());
            }
        }
        return Optional.of(Collections.unmodifiableMap(table));
    }
}
