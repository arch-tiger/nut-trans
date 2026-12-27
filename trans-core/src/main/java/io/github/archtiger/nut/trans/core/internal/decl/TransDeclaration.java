package io.github.archtiger.nut.trans.core.internal.decl;

import io.github.archtiger.nut.trans.base.MutableValue;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.TransSource;
import io.github.archtiger.nut.trans.base.internal.type.GenericTypes;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;

/**
 * 翻译声明：单条字段级翻译关系，绑定读取字段名、写入字段名、解析器类型与执行方向。
 * <p>
 * record 自身不可变。由 {@link TransDeclarationRegistry} 从注解构建，执行端只消费这个 record。
 * resolver 与 {@link TransBind#resolver()} 同为 {@link Class}，执行期按类取唯一实例，
 * 避免同一解析器声明出多个实例。
 * <p>
 * originName 是读取字段（{@link TransBind#from()} 指向，恒为读），
 * targetName 是写入字段（{@link TransBind} 标注的字段本身，恒为写）。
 * reverse 只切换解析器方向与 K/V 角色：正向读字段匹配 K、写字段匹配 V；反向读字段匹配 V、写字段匹配 K。
 */
public record TransDeclaration(
        // 读取字段名（from 指向）。
        String originName,
        // 写入字段名（@TransBind 标注的字段本身）。
        String targetName,
        // 解析器类型，与 TransBind#resolver 一致；执行期按类取实例。
        Class<? extends TransSource> resolver,
        // 是否反向翻译：false 正向、true 反向。
        boolean reverse,
        // 读取字段（origin）的有效值类型（MutableValue<T> 取 T），构建期用于校验解析器入参类型。
        Class<?> originType,
        // 写入字段（target）的有效值类型（MutableValue<T> 取 T），构建期用于校验解析器返回值类型。
        Class<?> targetType,
        // 读取字段的声明 Field：from 从标注字段声明类向上命中的第一个，供执行期按精确 Field 取索引。
        Field originField,
        // 写入字段的声明 Field：@TransBind 标注的字段本身，供执行期按精确 Field 取索引。
        Field targetField,
        // 读取字段是否为 MutableValue 容器。
        boolean originValueContainer,
        // 写入字段是否为 MutableValue 容器。
        boolean targetValueContainer
) {

    public TransDeclaration {
        Objects.requireNonNull(resolver, "resolver must not be null");
    }

    /**
     * 由 {@link TransBind} 注解构建：Field 参数是"被写入的一方"（target），
     * {@link TransBind#from()} 从 target 声明类沿继承链向上查找 origin 字段（读取的一方），
     * 第一个命中即锁定、不下沉到子类，找不到即声明非法。
     * resolver 类型直接取注解的 {@link TransBind#resolver()}。
     * <p>
     * {@code bizType} 为业务实现类，用于沿继承链把 {@code MutableValue<T>} 的类型变量映射成运行时实参。
     * 调用方（{@link TransDeclarationRegistry}）已保证字段标注 {@link TransBind}，本方法不重复判空。
     */
    public static TransDeclaration of(Class<?> bizType, Field target) {
        final TransBind binding = target.getAnnotation(TransBind.class);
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
        // 字段类型合法性：origin / target 不得是集合容器；MutableValue 的 T 必须沿 bizType 归一为具体 Class
        rejectContainerField(bizType, originField, "origin");
        rejectContainerField(bizType, target, "target");
        return new TransDeclaration(originName, target.getName(), binding.resolver(), binding.reverse(),
                resolveValueType(bizType, originField), resolveValueType(bizType, target),
                originField, target,
                originField.getType() == MutableValue.class, target.getType() == MutableValue.class);
    }

    /**
     * 字段有效值类型：{@link MutableValue} 容器取实参 T 的运行时类型，
     * 普通字段取声明类型本身（含参数化字段的原始类型）。
     * 两者都必须能解析成具体 Class；映射失败（raw 裸用、嵌套参数化类型、通配符或未实参化变量）
     * 属非法声明，在 {@link #rejectContainerField} 即拦截，不兜底放行。
     */
    private static Class<?> resolveValueType(Class<?> bizType, Field field) {
        if (field.getType() == MutableValue.class) {
            final Type generic = field.getGenericType();
            return generic instanceof ParameterizedType parameterized
                    && parameterized.getActualTypeArguments().length == 1
                    ? GenericTypes.resolveFieldType(bizType, field.getDeclaringClass(),
                            parameterized.getActualTypeArguments()[0])
                    : null;
        }
        return GenericTypes.resolveFieldClass(bizType, field.getDeclaringClass(), field.getGenericType());
    }

    /**
     * 拒绝容器字段：字段声明类型是 {@link Collection} / {@link Map} / 数组即抛；
     * 字段有效值类型沿 {@code bizType} 继承链归一后不是具体 Class 即抛
     * （raw type 裸用、嵌套参数化类型、通配符或未实参化变量无法归一为具体 Class），
     * 显式 {@code MutableValue<Object>} 或类型变量绑定到 {@code Object} 时允许。
     */
    private static void rejectContainerField(Class<?> bizType, Field field, String role) {
        final Class<?> type = field.getType();
        if (type.isArray() || Collection.class.isAssignableFrom(type) || Map.class.isAssignableFrom(type)) {
            throw new IllegalStateException(role + " field " + field.getName() + " in "
                    + field.getDeclaringClass().getName() + " must not be a collection container");
        }
        final Class<?> valueType = resolveValueType(bizType, field);
        if (valueType == null || valueType == MutableValue.class) {
            throw new IllegalStateException(role + " field " + field.getName() + " in "
                    + field.getDeclaringClass().getName() + " declares without a concrete single value type "
                    + "(e.g. raw type, nested generic, or unresolved type variable)");
        }
    }

    /**
     * 校验字段能从给定类沿继承链向上找到，缺失即抛声明非法异常；返回找到的 Field。
     * origin 字段为 static 时直接抛声明非法——bytebean 不索引 static 字段，
     * 运行期读写会报模糊错误，声明期拦截使错误位置与原因明确。
     */
    private static Field requireFieldReachable(Class<?> from, String fieldName) {
        final Field field = findField(from, fieldName);
        if (field == null) {
            throw new IllegalStateException("Origin" + " field " + fieldName
                    + " not reachable from " + from.getName() + " (checked up to Object)");
        }
        if (Modifier.isStatic(field.getModifiers())) {
            throw new IllegalStateException("Origin field " + fieldName + " in "
                    + field.getDeclaringClass().getName() + " must not be static");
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
