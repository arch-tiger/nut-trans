package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.nut.trans.core.TransResolver;
import io.github.archtiger.nut.trans.core.Translatable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import java.util.Set;

/**
 * 批量推进器：把对象集合切成"同类连续段"，逐段交给执行器处理。
 * <p>
 * 一段是相邻的同类非空对象，段内同一动作的解析器、方向与结果表都是常量，可提到对象循环外；
 * 异构批量每段只有一个对象，退化为逐对象处理。切段只取下标、不复制元素：输入是随机访问列表时直接切片，
 * 其余集合先转 {@code ArrayList} 一次。null 元素作为段边界跳过，元素顺序不变。
 * 聚键与回填共用同一套切段规则。{@code internal} 包不导出，本类不属于对外 API。
 *
 * @author : LiXin
 * @date : 2026/12/20
 */
public final class TransBatch {

    private TransBatch() {
    }

    /**
     * 逐段聚键：把每段的待解析键并入两组聚合表。
     */
    public static void collect(Collection<? extends Translatable> instances,
                               Map<TransResolver<?, ?>, Set<Object>> forward,
                               Map<TransResolver<?, ?>, Set<Object>> reverse) {
        if (instances.size() == 1) {
            for (Translatable instance : instances) {
                if (instance != null) {
                    TransExecutor.collectKeys(instance, forward, reverse);
                }
            }
            return;
        }
        final List<? extends Translatable> list = asList(instances);
        final int size = list.size();
        int start = 0;
        while (start < size) {
            final Translatable first = list.get(start);
            if (first == null) {
                start++;
                continue;
            }
            final Class<? extends Translatable> type = first.getClass();
            int end = start + 1;
            while (end < size) {
                final Translatable next = list.get(end);
                if (next == null || next.getClass() != type) {
                    break;
                }
                end++;
            }
            TransExecutor.get(type).collectSegment(list, start, end, forward, reverse);
            start = end;
        }
    }

    /**
     * 逐段回填：上下文已解析完成，只按段查表写字段。
     */
    public static void backfill(Collection<? extends Translatable> instances, TransContext context) {
        if (instances.size() == 1) {
            for (Translatable instance : instances) {
                if (instance != null) {
                    TransExecutor.get(instance.getClass()).apply(instance, context);
                }
            }
            return;
        }
        final List<? extends Translatable> list = asList(instances);
        final int size = list.size();
        int start = 0;
        while (start < size) {
            final Translatable first = list.get(start);
            if (first == null) {
                start++;
                continue;
            }
            final Class<? extends Translatable> type = first.getClass();
            int end = start + 1;
            while (end < size) {
                final Translatable next = list.get(end);
                if (next == null || next.getClass() != type) {
                    break;
                }
                end++;
            }
            TransExecutor.get(type).applySegment(list, start, end, context);
            start = end;
        }
    }

    /**
     * 随机访问列表直接切片，其余集合复制成 {@code ArrayList} 以支持下标与区间。
     */
    @SuppressWarnings("unchecked")
    private static List<? extends Translatable> asList(Collection<? extends Translatable> instances) {
        if (instances instanceof RandomAccess) {
            return (List<? extends Translatable>) instances;
        }
        return new ArrayList<>(instances);
    }
}
