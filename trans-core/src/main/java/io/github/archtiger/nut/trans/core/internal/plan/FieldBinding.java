package io.github.archtiger.nut.trans.core.internal.plan;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.base.Translatable;

import java.util.Objects;

/**
 * 字段绑定：封装 bytebean 字段读写，供聚键与回填两个场景共享。
 * <p>
 * 构建期按方向解析出读索引与写索引：读恒取输入字段（正向 origin / 反向 target）的 getter 索引，
 * 写恒取输出字段（正向 target / 反向 origin）的 setter 索引，各按 bytebean 的 get/set 场景负责，不混用。
 * 写字段名仅用于回填失败时的异常消息。accessors 由类型级执行器持有，多个声明共享同一份。
 * 本类只做字段读写，不持有解析器、不认识方向、不解析、不查注册表。
 */
final class FieldBinding {

    private final FieldAccessors accessors;
    private final int readIndex;
    private final int writeIndex;
    private final String writeFieldName;

    FieldBinding(FieldAccessors accessors, int readIndex, int writeIndex, String writeFieldName) {
        this.accessors = Objects.requireNonNull(accessors, "accessors must not be null");
        this.readIndex = readIndex;
        this.writeIndex = writeIndex;
        this.writeFieldName = Objects.requireNonNull(writeFieldName, "writeFieldName must not be null");
    }

    /**
     * 读输入字段值：聚键与回填共用，字段索引由构建期按方向编码。
     */
    Object read(Translatable instance) {
        return accessors.get(readIndex, instance);
    }

    /**
     * 写输出字段值：回填阶段调用，写入失败时异常带字段名。
     */
    void write(Translatable instance, Object value) {
        try {
            accessors.set(writeIndex, instance, value);
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "Failed to write field " + writeFieldName + " of " + instance.getClass().getName()
                            + ": " + e.getMessage(), e);
        }
    }
}
