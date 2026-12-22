package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.core.TransDeclaration;

import java.util.Map;
import java.util.Objects;

/**
 * 翻译动作：单个字段对的码值读取与结果写入。
 * <p>
 * 索引由 {@link Executor} 构建期解析为 int 以加速读写：读恒用 getter 索引、写恒用 setter 索引，
 * 各按 bytebean 的 get/set 场景负责，不混用。方向、解析器与写字段名在构建期从 {@link TransDeclaration} 展开为本地字段，
 * 执行期只读字段，不再回溯元数据或解析声明。
 * 只消费上下文：FORWARD 读 origin 查正向表写 target，REVERSE 读 target 查反向表写 origin。
 * 待解析键由执行器收集、批量解析在创建上下文之前完成，本类不生产上下文；不反射、不查注册表，仅包内可见。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
final class Action {

    /**
     * 读索引恒为 getter 索引、写索引恒为 setter 索引：bytebean 的索引按 get/set 场景各自解析，
     * 不可写字段的 setter 索引为 -1，读写各取各的，不混用。
     */
    private final int readIndex;
    private final int writeIndex;
    private final TransResolver<?, ?> resolver;
    private final boolean forward;
    // 回填阶段写字段名：FORWARD 时为 target、REVERSE 时为 origin；仅用于错误消息
    private final String writeFieldName;

    private Action(int readIndex, int writeIndex,
                        TransResolver<?, ?> resolver, boolean forward, String writeFieldName) {
        this.readIndex = readIndex;
        this.writeIndex = writeIndex;
        this.resolver = Objects.requireNonNull(resolver, "resolver must not be null");
        this.forward = forward;
        this.writeFieldName = writeFieldName;
    }

    /**
     * 由执行器构建期调用：从 TransDeclaration 展开方向、解析器与写字段名。
     * readIndex / writeIndex 由调用方已校验合法且不同。
     */
    static Action of(int readIndex, int writeIndex, TransDeclaration meta) {
        final boolean forward = meta.policy() == TransPolicy.FORWARD;
        final String writeFieldName = forward ? meta.targetName() : meta.originName();
        return new Action(readIndex, writeIndex, TransResolver.get(meta.resolver()), forward, writeFieldName);
    }

    int readIndex() {
        return readIndex;
    }

    TransResolver<?, ?> resolver() {
        return resolver;
    }

    /**
     * 解析方向是否为正向：FORWARD 查正向表回填，REVERSE 查反向表回填。
     */
    boolean forward() {
        return forward;
    }

    /**
     * 单实例回填：查该方向的结果表，命中才写；该方向没有已解析表时零动作。
     * 输入为 null 或未命中时不写，保留字段原值。
     *
     * @throws IllegalStateException 字段写入失败，异常信息带字段名
     */
    void apply(FieldAccessors accessors, Translatable instance, Context context) {
        final Map<Object, Object> table = forward
                ? context.forwardTable(resolver)
                : context.reverseTable(resolver);
        if (table == null) {
            return;
        }
        final Object input = accessors.get(readIndex, instance);
        if (input == null) {
            return;
        }
        final Object result = table.get(input);
        if (result != null) {
            write(accessors, instance, result);
        }
    }

    private void write(FieldAccessors accessors, Translatable instance, Object value) {
        try {
            accessors.set(writeIndex, instance, value);
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "Failed to write field " + writeFieldName + " of " + instance.getClass().getName()
                            + ": " + e.getMessage(), e);
        }
    }
}
