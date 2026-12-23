package io.github.archtiger.nut.trans.core.internal.plan;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.base.MutableValue;
import io.github.archtiger.nut.trans.base.Translatable;

import java.util.Objects;

/**
 * 字段绑定：封装 bytebean 字段读写，供聚键与回填两个场景共享。
 * <p>
 * 构建期按方向解析出读索引与写索引：读恒取输入字段（正向 origin / 反向 target）的 getter 索引；
 * 普通字段的写取输出字段（正向 target / 反向 origin）的 setter 索引，
 * {@link MutableValue} 字段的写取容器字段的 getter 索引后经 {@code set} 原地更新。
 * 写字段名仅用于回填失败时的异常消息。accessors 由类型级执行器持有，多个声明共享同一份。
 * 本类只做字段读写，不持有解析器、不认识方向、不解析、不查注册表。
 */
final class FieldBinding {

    private final FieldAccessors accessors;
    private final int readIndex;
    private final int writeIndex;
    private final String writeFieldName;
    private final boolean readValueContainer;
    private final boolean writeValueContainer;

    FieldBinding(FieldAccessors accessors, int readIndex, int writeIndex, String writeFieldName,
                 boolean readValueContainer, boolean writeValueContainer) {
        this.accessors = Objects.requireNonNull(accessors, "accessors must not be null");
        this.readIndex = readIndex;
        this.writeIndex = writeIndex;
        this.writeFieldName = Objects.requireNonNull(writeFieldName, "writeFieldName must not be null");
        this.readValueContainer = readValueContainer;
        this.writeValueContainer = writeValueContainer;
    }

    /**
     * 读输入字段值：聚键与回填共用，字段索引由构建期按方向编码；容器字段读 {@code get()}。
     */
    Object read(Translatable instance) {
        final Object raw = accessors.get(readIndex, instance);
        return readValueContainer && raw != null ? ((MutableValue<?>) raw).get() : raw;
    }

    /**
     * 写输出字段值：回填阶段调用，写入失败时异常带字段名；容器字段为 null 时跳过。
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
                accessors.set(writeIndex, instance, value);
            }
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "Failed to write field " + writeFieldName + " of " + instance.getClass().getName()
                            + ": " + e.getMessage(), e);
        }
    }
}
