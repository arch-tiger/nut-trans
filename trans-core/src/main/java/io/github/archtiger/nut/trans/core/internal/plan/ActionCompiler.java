package io.github.archtiger.nut.trans.core.internal.plan;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.decl.TransDeclaration;

import java.util.*;

/**
 * Action 构建器：输入已注册的 TransDeclaration 列表与对应类型的 FieldAccessors，
 * 做构建期校验并产出按解析器身份分组、组内按方向分开的不可变动作表。
 * <p>
 * 本类只负责"校验 + 构建"，不接触注册表、不触发注解扫描、不持有缓存：
 * 构建是冷路径，结果由 Executor 的 ClassValue 缓存复用。解析器实例在此按声明的类解析，
 * 方向在此编码进分组，二者都不进 Action——Action 只按传入的集合与表做读写。
 * 校验集中在此：读/写字段的 getter/setter 索引必须可用；origin 与 target 不得是同一字段；
 * 同一写字段不得被多条声明共享；同一字段不得既是一条声明的写入目标又是另一条的读取源
 * （否则结果依赖动作执行顺序）。
 *
 * @author : LiXin
 * @date : 2026-12-21
 */
public final class ActionCompiler {

    private ActionCompiler() {
    }

    /**
     * 一个解析器名下的动作，按方向分开；方向由声明在构建期编码，执行期不再判定。
     */
    public record ResolverActions(Action[] forward, Action[] reverse) {
    }

    /**
     * 把已注册的声明列表编译成按解析器分组的动作表。
     *
     * @param type      业务类型，仅用于拼异常消息
     * @param accessors 该类型的字段访问器，已确认可用
     * @param metas     已注册的声明列表（可能为空）
     * @return 解析器实例 → 该方向的动作数组，身份语义、组内保持声明顺序；metas 为空时返回空表
     * @throws IllegalStateException 任一声明的字段索引不可用、同字段冲突或读写交叉
     */
    static Map<TransResolver<?, ?>, ResolverActions> compile(Class<? extends Translatable> type,
                                                             FieldAccessors accessors,
                                                             Collection<TransDeclaration> metas) {
        if (metas.isEmpty()) {
            return Collections.emptyMap();
        }
        final Map<TransResolver<?, ?>, Builder> grouped = new IdentityHashMap<>(metas.size());
        final Map<Integer, String> writes = new HashMap<>(metas.size());
        final Map<Integer, String> reads = new HashMap<>(metas.size());
        for (TransDeclaration meta : metas) {
            final boolean reverse = !meta.forward();
            final String readName = reverse ? meta.targetName() : meta.originName();
            final String writeName = reverse ? meta.originName() : meta.targetName();
            final String readRole = reverse ? "Target" : "Origin";
            final String writeRole = reverse ? "Origin" : "Target";

            // 读索引恒取 getter、写索引恒取 setter：二者按 bytebean 的 get/set 场景各自负责，不混用；
            // 不可写字段的 setter 索引为 -1，直接据此判不可写，无需另加校验层。
            final int readIndex = accessors.getterIndexOfName(readName);
            if (readIndex < 0) {
                throw new IllegalStateException(
                        readRole + " field " + readName + " not found in " + type.getName());
            }
            final int writeIndex = accessors.setterIndexOfName(writeName);
            if (writeIndex < 0) {
                throw new IllegalStateException(
                        writeRole + " field " + writeName + " not writable in " + type.getName());
            }
            if (readIndex == writeIndex) {
                throw new IllegalStateException(
                        "Origin and target must differ: " + meta.originName() + " in " + type.getName());
            }
            if (writes.putIfAbsent(writeIndex, writeName) != null) {
                throw new IllegalStateException(
                        "Field " + writeName + " written by more than one declaration in " + type.getName());
            }
            // 同一读索引被多个 action 复用时只保留首个字段名，cross-check 只关心索引存在性
            reads.putIfAbsent(readIndex, readName);
            final FieldBinding field = new FieldBinding(accessors, readIndex, writeIndex, writeName);
            final Action action = Action.of(field);
            // 构建期按声明的类取唯一解析器实例，方向编码进分组；二者都不进 Action
            final TransResolver<?, ?> resolver = TransResolver.get(meta.resolver());
            final Builder builder = grouped.computeIfAbsent(resolver, key -> new Builder());
            (reverse ? builder.reverse : builder.forward).add(action);
        }
        writes.forEach((index, field) -> {
            final String readField = reads.get(index);
            if (readField != null) {
                throw new IllegalStateException("Field " + field + " written by one declaration and read by "
                        + "another, so the result depends on action order: " + type.getName());
            }
        });
        final Map<TransResolver<?, ?>, ResolverActions> frozen = new IdentityHashMap<>(grouped.size());
        grouped.forEach((resolver, builder) -> frozen.put(resolver, builder.freeze()));
        return Collections.unmodifiableMap(frozen);
    }

    private static final class Builder {
        private final List<Action> forward = new ArrayList<>(4);
        private final List<Action> reverse = new ArrayList<>(4);

        ResolverActions freeze() {
            return new ResolverActions(forward.toArray(new Action[0]), reverse.toArray(new Action[0]));
        }
    }
}
