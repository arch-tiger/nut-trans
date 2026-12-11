package io.github.archtiger.nut.trans.spec;

import cn.hutool.core.lang.func.Func1;
import cn.hutool.core.lang.func.LambdaUtil;
import io.github.archtiger.nut.trans.TransBinding;
import io.github.archtiger.nut.trans.TransResolver;
import io.github.archtiger.nut.trans.Translatable;

import java.lang.reflect.Field;

/**
 * 翻译元数据：绑定码值字段、目标字段与翻译器。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public record TransMeta<K, V>(
        String originName,
        String targetName,
        TransResolver<K, V> resolver
) {

    public static <T extends Translatable, K, V> TransMeta<K, V> of(
            Func1<T, K> origin,
            Func1<T, V> target,
            TransResolver<K, V> resolver
    ) {
        final String originName = LambdaUtil.getFieldName(origin);
        final String targetName = LambdaUtil.getFieldName(target);

        return new TransMeta<>(
                originName,
                targetName,
                resolver
        );
    }

    /**
     * 由码值字段上的 {@link TransBinding} 构建元数据：字段名即码值字段，into 为目标字段。
     * 解析器实例由调用方提供，不在此处创建；数据源解析器需要外部依赖。
     */
    public static <K, V> TransMeta<K, V> of(Field origin, TransResolver<K, V> resolver) {
        final TransBinding binding = origin.getAnnotation(TransBinding.class);
        if (binding == null) {
            throw new IllegalArgumentException(TransBinding.class.getName() + " missing on " + origin.getName());
        }
        return new TransMeta<>(origin.getName(), binding.into(), resolver);
    }

}