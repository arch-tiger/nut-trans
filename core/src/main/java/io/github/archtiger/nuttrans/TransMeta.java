package io.github.archtiger.nuttrans;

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
public record TransMeta<T extends Translatable>(
        Func1<T, ?> origin,
        String originName,
        Func1<T, ?> target,
        String targetName,
        Translator<?, ?> translator
) {

    public static <T extends Translatable> TransMeta<T> of(
            Func1<T, ?> origin,
            Func1<T, ?> target,
            Translator<?, ?> translator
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