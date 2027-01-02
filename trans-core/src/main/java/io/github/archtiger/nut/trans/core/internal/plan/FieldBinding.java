package io.github.archtiger.nut.trans.core.internal.plan;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.base.MutableValue;
import io.github.archtiger.nut.trans.base.Translatable;
import org.jetbrains.annotations.ApiStatus;

import java.util.Objects;

/**
 * 字段绑定：封装 bytebean 字段读写，供聚键与回填两个场景共享。
 * <p>
 * 构建期解析出读索引与写索引：读恒取 origin（from 指向）字段的 getter 索引，
 * 写恒取 target（@TransBind 标注）字段的 setter 索引；
 * {@link MutableValue} 字段的写取容器字段的 getter 索引后经 {@code set} 原地更新。
 * 写字段名仅用于回填失败时的异常消息；写字段声明类型用于把装箱值拆箱为基本类型再写入。
 * accessors 由类型级执行器持有，多个声明共享同一份。
 * 本类只做字段读写，不持有解析器、不认识方向、不解析、不查注册表。
 *
 * @since : 2026/12/22
 */
@ApiStatus.Internal
final class FieldBinding {

    private final FieldAccessors accessors;
    private final int readIndex;
    private final int writeIndex;
    private final String writeFieldName;
    private final Class<?> writeType;
    private final boolean readValueContainer;
    private final boolean writeValueContainer;

    FieldBinding(FieldAccessors accessors, int readIndex, int writeIndex, String writeFieldName,
                 Class<?> writeType, boolean readValueContainer, boolean writeValueContainer) {
        this.accessors = Objects.requireNonNull(accessors, "accessors must not be null");
        this.readIndex = readIndex;
        this.writeIndex = writeIndex;
        this.writeFieldName = Objects.requireNonNull(writeFieldName, "writeFieldName must not be null");
        this.writeType = Objects.requireNonNull(writeType, "writeType must not be null");
        this.readValueContainer = readValueContainer;
        this.writeValueContainer = writeValueContainer;
    }

    /**
     * 读输入字段值：聚键与回填共用，字段索引由构建期按方向编码；容器字段读 {@code get()}。
     * 基本类型字段经 VarHandle 读出自装箱为包装类，无需在此拆箱。
     */
    Object read(Translatable instance) {
        final Object raw = accessors.get(readIndex, instance);
        return readValueContainer && raw != null ? ((MutableValue<?>) raw).get() : raw;
    }

    /**
     * 写输出字段值：回填阶段调用，写入失败时异常带字段名；容器字段为 null 时跳过。
     * 写字段为基本类型时，把装箱值按目标类型拆箱——VarHandle 的泛型 {@code set} 不自动拆箱，
     * 直接写 {@code Integer} 进 {@code int} 字段会抛 {@code WrongTypeException}。
     */
    @SuppressWarnings("unchecked")
    void write(Translatable instance, Object value) {
        try {
            if (writeValueContainer) {
                final MutableValue<Object> container = (MutableValue<Object>) accessors.get(writeIndex, instance);
                if (container != null) {
                    container.set(value);
                }
            } else {
                accessors.set(writeIndex, instance, unboxIfPrimitive(value));
            }
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "Failed to write field " + writeFieldName + " of " + instance.getClass().getName()
                            + ": " + e.getMessage(), e);
        }
    }

    /**
     * 按写字段声明类型拆箱：基本类型字段把装箱值转为对应基本类型值；
     * 引用字段与 {@link MutableValue} 容器字段原样返回。校验已保证值类型与字段兼容，
     * 跨宽（如 {@code Long} 字段收 {@code Integer}）由校验拒绝，不会落到此处。
     */
    private Object unboxIfPrimitive(Object value) {
        if (!writeType.isPrimitive() || value == null) {
            return value;
        }
        if (value instanceof Number num) {
            if (writeType == int.class) return num.intValue();
            if (writeType == long.class) return num.longValue();
            if (writeType == double.class) return num.doubleValue();
            if (writeType == float.class) return num.floatValue();
            if (writeType == byte.class) return num.byteValue();
            if (writeType == short.class) return num.shortValue();
        }
        if (writeType == boolean.class && value instanceof Boolean b) {
            return b;
        }
        if (writeType == char.class && value instanceof Character c) {
            return c;
        }
        return value;
    }
}
