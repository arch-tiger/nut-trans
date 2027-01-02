package io.github.archtiger.nut.trans.core.internal.plan;

import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.TranslationTask;
import org.jetbrains.annotations.ApiStatus;

import java.util.Map;
import java.util.Objects;

/**
 * 翻译动作：单个字段对的编排，执行链上的消费执行器。
 * <p>
 * 只持有 {@link FieldBinding}——bytebean 字段读写（含读/写索引与写字段名）已封装其中。
 * 本类不持有解析器、不认识方向、不碰 bytebean 细节、不解析、不反射、不查注册表。
 * {@link #readKey} 只读出本动作的输入并返回（空输入返回 null），由 {@link TranslationTask} 判空后合并进任务聚合表；
 * {@link #apply} 读输入字段查传入的结果表后写回，不缓存输入键。
 *
 * @author : LiXin
 * @since : 2026/12/11
 */
@ApiStatus.Internal
public final class Action {

    private final FieldBinding binding;

    private Action(FieldBinding binding) {
        this.binding = Objects.requireNonNull(binding, "binding must not be null");
    }

    /**
     * 由执行器构建期调用：字段绑定的读/写索引与字段名由调用方已解析并校验合法。
     */
    static Action of(FieldBinding binding) {
        return new Action(binding);
    }

    /**
     * 读出本动作的输入键并返回，不修改调用方集合；输入为 null 时返回 null。
     * 返回值由调用方判空后并入聚合表。
     */
    public Object readKey(Translatable instance) {
        return binding.read(instance);
    }

    /**
     * 单实例回填：读输入字段查结果表，命中才写；表为 null、键为 null 或未命中时不写。
     *
     * @throws IllegalStateException 字段写入失败，异常信息带字段名
     */
    public void apply(Translatable instance, Map<Object, Object> table) {
        if (table == null) {
            return;
        }
        final Object key = binding.read(instance);
        if (key == null) {
            return;
        }
        final Object result = table.get(key);
        if (result != null) {
            binding.write(instance, result);
        }
    }
}
