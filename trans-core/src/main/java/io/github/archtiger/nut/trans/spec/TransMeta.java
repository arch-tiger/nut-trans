package io.github.archtiger.nut.trans.spec;

import cn.hutool.core.lang.func.Func1;
import cn.hutool.core.lang.func.LambdaUtil;
import io.github.archtiger.nut.trans.Translatable;
import io.github.archtiger.nut.trans.TransResolver;

/**
 * 翻译元数据：绑定码值字段、目标字段与翻译器。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public record TransMeta<T extends Translatable, K, V>(
        Func1<T, K> origin,
        String originName,
        Func1<T, V> target,
        String targetName,
        TransResolver<K, V> resolver
) {

    public static <T extends Translatable, K, V> TransMeta<T, K, V> of(
            Func1<T, K> origin,
            Func1<T, V> target,
            TransResolver<K, V> resolver
    ) {
        final String originName = LambdaUtil.getFieldName(origin);
        final String targetName = LambdaUtil.getFieldName(target);

        return new TransMeta<>(
                origin,
                originName,
                target,
                targetName,
                resolver
        );
    }

}