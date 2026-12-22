package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.nut.trans.base.TransBinding;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.TransDeclaration;
import io.github.archtiger.nut.trans.core.TransDeclarationRegistry;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 注解声明扫描器：沿继承链向上收集带 {@link TransBinding} 的字段，构建 TransDeclaration 列表注册到类型。
 * <p>
 * 注解永远标在"被写入的那一方"（target 字段），{@link TransBinding#from()} 指定码值来源字段名，
 * from 字段也沿继承链向上查找。子类 declared 字段遮蔽的父类同名字段跳过，避免注解穿透。
 */
public final class BindingScanner {

    private BindingScanner() {
    }

    /**
     * 扫描类型及其父类声明的字段，把带 {@link TransBinding} 的目标字段一次性注册。
     * 继承链上子类同名字段遮蔽父类时，跳过父类那份；static 与合成字段跳过；
     * from 字段沿继承链向上到 Object 仍未找到时立即抛异常。
     *
     * @param type 业务类型，非 null
     */
    public static void scan(Class<? extends Translatable> type) {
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
