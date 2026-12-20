package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.bytebean.core.ReflectUtil;
import io.github.archtiger.nut.trans.core.TransBinding;
import io.github.archtiger.nut.trans.core.TransMeta;
import io.github.archtiger.nut.trans.core.TransRegistry;
import io.github.archtiger.nut.trans.core.TransResolver;
import io.github.archtiger.nut.trans.core.Translatable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * 注解声明扫描器：把字段上的 {@link TransBinding} 补注册到注册表，由执行器在首次构建时调用。
 * <p>
 * 只补缺：手动注册先于扫描完成，同一码值字段已存在时扫描结果被忽略（注册表先到先得）。
 * 字段来源走 ByteBean {@link ReflectUtil#getFields}，顺序为子类在前、父类在后，
 * 因此父子同名字段由子类声明生效；static 与合成字段跳过。
 * 注解指定的解析器从 {@link TransResolverCache} 取已注册实例，未注册时立即抛出。
 * {@code internal} 包不导出，本类不属于对外 API。
 *
 * @author : LiXin
 * @date : 2026/12/20
 */
public final class TransBindingScanner {

    private TransBindingScanner() {
    }

    /**
     * 扫描类型自身与父类声明的字段，把带 {@link TransBinding} 的声明注册到该类型。
     * 已注册的码值字段保持原声明；每个类型只在执行器构建时扫描一次。
     *
     * @param type 业务类型，非 null
     * @throws IllegalStateException 注解指定的解析器未注册
     */
    public static void scan(Class<? extends Translatable> type) {
        for (Field field : ReflectUtil.getFields(type)) {
            if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                continue;
            }
            final TransBinding binding = field.getAnnotation(TransBinding.class);
            if (binding == null) {
                continue;
            }
            TransRegistry.register(type, transMeta(field, binding));
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static TransMeta<?, ?> transMeta(Field field, TransBinding binding) {
        final TransResolver<?, ?> resolver = TransResolverCache.get(binding.resolver());
        return TransMeta.of(field, (TransResolver) resolver);
    }
}
