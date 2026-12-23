package io.github.archtiger.nut.trans.core.internal.decl;

import io.github.archtiger.nut.trans.base.MutableValue;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.TransSource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Objects;

/**
 * 翻译声明：单条字段级翻译关系，绑定码值字段名、目标字段名、解析器类型与执行方向。
 * <p>
 * record 自身不可变。由 {@link TransDeclarationRegistry} 从注解构建，执行端只消费这个 record。
 * resolver 与 {@link TransBind#resolver()} 同为 {@link Class}，执行期按类取唯一实例，
 * 避免同一解析器声明出多个实例。
 * <p>
 * originName / targetName 是**字段角色**，不绑定声明位置：
 * forward 为 true 时从 originName 读码值、向 targetName 写译文；
 * forward 为 false 时从 targetName 读译文、向 originName 写码值。
 */
public record TransDeclaration(
        // 码值字段名，正向读 / 反向写。
        String originName,
        // 译文字段名，正向写 / 反向读。
        String targetName,
        // 解析器类型，与 TransBind#resolver 一致；执行期按类取实例。
        Class<? extends TransSource> resolver,
        // 执行方向：true 正向、false 反向。
        boolean forward,
        // 码值字段（origin）的有效值类型（MutableValue<T> 取 T），构建期用于校验是否兼容解析器 K。
        Class<?> originType,
        // 译文字段（target）的有效值类型（MutableValue<T> 取 T），构建期用于校验是否兼容解析器 V。
        Class<?> targetType,
        // 码值字段是否为 MutableValue 容器。
        boolean originValueContainer,
        // 译文字段是否为 MutableValue 容器。
        boolean targetValueContainer
) {

    public TransDeclaration {
        Objects.requireNonNull(resolver, "resolver must not be null");
    }

    /**
     * 由 {@link TransBind} 注解构建：Field 参数是"被写入的一方"（target），
     * {@link TransBind#from()} 沿继承链向上查找 origin 字段，找不到即声明非法。
     * resolver 类型直接取注解的 {@link TransBind#resolver()}。
     */
    public static TransDeclaration of(Field target) {
        final TransBind binding = target.getAnnotation(TransBind.class);
        if (binding == null) {
            throw new IllegalArgumentException(TransBind.class.getName() + " missing on " + target.getName());
        }
        if (Modifier.isStatic(target.getModifiers())) {
            throw new IllegalStateException(
                    TransBind.class.getName() + " field " + target.getName()
                            + " in " + target.getDeclaringClass().getName() + " must not be static");
        }
        final String originName = binding.from();
        if (originName == null || originName.isBlank()) {
            throw new IllegalStateException(TransBind.class.getName() + " from must not be blank in "
                    + target.getName() + " of " + target.getDeclaringClass().getName());
        }
        final Field originField = requireFieldReachable(target.getDeclaringClass(), originName);
        return new TransDeclaration(originName, target.getName(), binding.resolver(), binding.forward(),
                valueType(originField), valueType(target),
                originField.getType() == MutableValue.class, target.getType() == MutableValue.class);
    }

    /**
     * 字段的有效值类型：{@link MutableValue} 取 {@code T}，其余取字段声明类型；
     * {@code T} 未具体化为 Class 时按 {@code Object} 处理。
     */
    private static Class<?> valueType(Field field) {
        if (field.getType() != MutableValue.class) {
            return field.getType();
        }
        if (field.getGenericType() instanceof ParameterizedType parameterized) {
            final Type[] args = parameterized.getActualTypeArguments();
            if (args.length == 1 && args[0] instanceof Class<?> clazz) {
                return clazz;
            }
        }
        return Object.class;
    }

    /**
     * 校验字段能从给定类沿继承链向上找到，缺失即抛声明非法异常；返回找到的 Field。
     */
    private static Field requireFieldReachable(Class<?> from, String fieldName) {
        final Field field = findField(from, fieldName);
        if (field == null) {
            throw new IllegalStateException("Origin" + " field " + fieldName
                    + " not reachable from " + from.getName() + " (checked up to Object)");
        }
        return field;
    }

    /**
     * 沿继承链向上（含该类自身）按名字找 declared 字段，到 Object 仍未找到返回 null。
     */
    private static Field findField(Class<?> from, String fieldName) {
        for (Class<?> c = from; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getName().equals(fieldName)) return f;
            }
        }
        return null;
    }
}
