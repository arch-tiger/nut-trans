package io.github.archtiger.nut.trans;

import cn.hutool.core.lang.func.Func1;
import cn.hutool.core.lang.func.LambdaUtil;

/**
 *
 * • @author : LiXin
 * <p>
 * • @description : 这里填写类的作用描述
 * <p>
 * • @date : 2026/12/11 12:38
 */
public record TransMeta<T extends Translatable, K, V>(
        Func1<T, K> origin,
        String originName,
        Func1<T, V> target,
        String targetName,
        Translator<K, V> translator
) {

    public static <T extends Translatable, K, V> TransMeta<T, K, V> of(
            Func1<T, K> origin,
            Func1<T, V> target,
            Translator<K, V> translator
    ) {
        final String originName = LambdaUtil.getFieldName(origin);
        final String targetName = LambdaUtil.getFieldName(target);

        return new TransMeta<>(
                origin,
                originName,
                target,
                targetName,
                translator
        );
    }

}