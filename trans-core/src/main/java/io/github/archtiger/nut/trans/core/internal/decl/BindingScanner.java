package io.github.archtiger.nut.trans.core.internal.decl;

import io.github.archtiger.nut.trans.base.TransBinding;
import io.github.archtiger.nut.trans.base.Translatable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 注解声明扫描器：类未手动注册时，沿继承链收集 {@link TransBinding} 并一次注册。
 * <p>
 * 按类型私有锁串行化扫描与注册，避免并发构建同一类型时二次注册；
 * 已手动注册的类直接跳过。不缓存、不编译，结果交 {@link TransDeclarationRegistry}。
 */
public final class BindingScanner {

    private static final ClassValue<Object> SCAN_LOCKS = new ClassValue<>() {
        @Override
        protected Object computeValue(Class<?> type) {
            return new Object();
        }
    };

    private BindingScanner() {
    }

    /**
     * 若该类型尚未注册，扫描其字段注解并一次注册；已注册则零动作。
     */
    public static void scanIfNeeded(Class<? extends Translatable> type) {
        synchronized (SCAN_LOCKS.get(type)) {
            if (!TransDeclarationRegistry.isRegistered(type)) {
                scan(type);
            }
        }
    }

    /**
     * 沿继承链扫描带 {@link TransBinding} 的字段；子类同名字段遮蔽父类时跳过父类那份；
     * static 与合成字段跳过。
     */
    private static void scan(Class<? extends Translatable> type) {
        final List<TransDeclaration> metas = new ArrayList<>();
        final Set<String> shadowed = new HashSet<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) continue;
                if (!shadowed.add(field.getName())) continue;
                if (field.getAnnotation(TransBinding.class) != null) {
                    metas.add(TransDeclaration.of(field));
                }
            }
        }
        TransDeclarationRegistry.register(type, metas);
    }
}
