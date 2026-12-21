package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.bytebean.core.ReflectUtil;
import io.github.archtiger.nut.trans.base.Dict;
import io.github.archtiger.nut.trans.base.TransBinding;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.TransSource;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.TransMeta;
import io.github.archtiger.nut.trans.core.TransRegistry;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 注解声明扫描器：把字段上的 {@link TransBinding} 登记到注册表，由执行器在首次构建时调用。
 * <p>
 * 字段来源走 ByteBean {@link ReflectUtil#getFields}，顺序为子类在前、父类在后：
 * 继承链上的同名字段只取子类声明（遮蔽）。收集结果一次性交给 {@link TransRegistry#register}，
 * 该类此前已有手动注册时调用方不会触发扫描。static 与合成字段跳过。
 * 注解指定的 key 必须是解析器类或字典枚举，解析器从 {@link TransResolver#get(Class)} 取，未注册时立即抛出。
 * {@code internal} 包不导出，本类不属于对外 API。
 *
 * @author : LiXin
 * @date : 2026/12/20
 */
public final class TransBindingScanner {

    private TransBindingScanner() {
    }

    /**
     * 扫描类型自身与父类声明的字段，把带 {@link TransBinding} 的声明一次性注册到该类型。
     * 同名字段只取继承链上最靠近子类的那一份；每个类型只在执行器构建时扫描一次。
     *
     * @param type 业务类型，非 null
     * @throws IllegalStateException 注解指定的解析器未注册，或该类型已被注册
     */
    public static void scan(Class<? extends Translatable> type) {
        final List<TransMeta<?, ?>> metas = new ArrayList<>();
        final Set<String> shadowed = new HashSet<>();
        for (Field field : ReflectUtil.getFields(type)) {
            if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic() || !shadowed.add(field.getName())) {
                continue;
            }
            final TransBinding binding = field.getAnnotation(TransBinding.class);
            if (binding != null) {
                metas.add(transMeta(field, binding));
            }
        }
        TransRegistry.register(type, metas);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static TransMeta<?, ?> transMeta(Field field, TransBinding binding) {
        final TransResolver<?, ?> resolver = resolverOf(binding.resolver());
        return TransMeta.of(field, (TransResolver) resolver);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static TransResolver<?, ?> resolverOf(Class<? extends TransSource> key) {
        final boolean resolverType = TransResolver.class.isAssignableFrom(key);
        final boolean dictEnum = key.isEnum() && Dict.class.isAssignableFrom(key);
        if (!resolverType && !dictEnum) {
            throw new IllegalArgumentException("Invalid resolver key " + key.getName()
                    + ": expected TransResolver or enum implementing Dict");
        }
        return TransResolver.get((Class) key);
    }
}
