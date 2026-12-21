package io.github.archtiger.nut.trans.core;

import cn.hutool.core.lang.func.Func1;
import cn.hutool.core.lang.func.LambdaUtil;
import cn.hutool.core.util.ClassUtil;
import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.TransBinding;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Objects;

/**
 * 翻译元数据：翻译关系的手动声明入口，绑定字段对、翻译器与执行策略。
 * <p>
 * 这是用户声明翻译意图的两种方式之一（另一种是注解 {@link TransBinding}）。
 * 执行策略在声明时确定（默认 {@link TransPolicy#FORWARD}），执行端只按声明执行。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public record TransMeta<K, V>(
        // 码值字段名，FORWARD 时从中读码值，REVERSE 时写入码值。
        String originName,
        // 配对的目标字段名，FORWARD 时写入译文，REVERSE 时从中读译文。
        String targetName,
        // 翻译器，FORWARD 批量解析调 resolveAll，REVERSE 批量解析调 reverseResolveAll。
        TransResolver<K, V> resolver,
        // 执行策略，默认 FORWARD。
        TransPolicy policy
) {

    public TransMeta {
        Objects.requireNonNull(resolver, "resolver must not be null");
        if (policy == null) {
            policy = TransPolicy.FORWARD;
        }
    }

    public static <T extends Translatable, K, V> TransMeta<K, V> of(
            Func1<T, K> origin,
            Func1<T, V> target,
            TransResolver<K, V> resolver
    ) {
        return of(origin, target, resolver, TransPolicy.FORWARD);
    }

    public static <T extends Translatable, K, V> TransMeta<K, V> of(
            Func1<T, K> origin,
            Func1<T, V> target,
            TransResolver<K, V> resolver,
            TransPolicy policy
    ) {
        final Class<?> declaringClass = ClassUtil.loadClass(
                LambdaUtil.resolve(origin).getImplClass());
        final String originName = LambdaUtil.getFieldName(origin);
        final String targetName = LambdaUtil.getFieldName(target);
        // 与注解版保持一致：码值字段与目标字段必须在同一个类中，父类同名字段不算
        if (notDeclaredIn(declaringClass, targetName)) {
            throw new IllegalArgumentException("Target field " + targetName
                    + " not declared in " + declaringClass.getName());
        }
        return new TransMeta<>(originName, targetName, resolver, policy);
    }

    /**
     * 由码值字段上的 {@link TransBinding} 构建元数据。
     * 解析器实例由调用方提供，不在此处创建；数据源解析器需要外部依赖。
     *
     * @throws IllegalArgumentException 字段未标注 {@link TransBinding}、标注在 static 字段上，
     *                                  或 {@code into} 未在本类中声明
     */
    public static <K, V> TransMeta<K, V> of(Field origin, TransResolver<K, V> resolver) {
        final TransBinding binding = origin.getAnnotation(TransBinding.class);
        if (binding == null) {
            throw new IllegalArgumentException(TransBinding.class.getName() + " missing on " + origin.getName());
        }
        if (Modifier.isStatic(origin.getModifiers())) {
            throw new IllegalArgumentException(
                    TransBinding.class.getName() + " field " + origin.getName()
                            + " in " + origin.getDeclaringClass().getName() + " must not be static");
        }
        if (notDeclaredIn(origin.getDeclaringClass(), binding.into())) {
            throw new IllegalArgumentException("Target field " + binding.into()
                    + " not declared in " + origin.getDeclaringClass().getName());
        }
        return new TransMeta<>(origin.getName(), binding.into(), resolver, binding.policy());
    }

    /**
     * 目标字段是否未由本类声明；父类同名字段不算，规则要求码值与目标字段在同一个类中。
     */
    private static boolean notDeclaredIn(Class<?> type, String fieldName) {
        if (fieldName == null || fieldName.isEmpty()) {
            return true;
        }
        for (Field field : type.getDeclaredFields()) {
            if (field.getName().equals(fieldName)) {
                return false;
            }
        }
        return true;
    }

}
