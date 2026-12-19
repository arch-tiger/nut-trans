package io.github.archtiger.nut.trans.core.support.model;

import io.github.archtiger.nut.trans.core.resolver.TransResolver;

import java.util.Map;
import java.util.Set;

/**
 *
 * @author : LiXin
 * @description : 单对象收集产物：按 resolver 分组的正/反待解析键集合（正向码值、反向译文），供 TransKit 合并后批量解析
 * @date : 2026/12/19 21:49
 */
public record TransResolverData(
        Map<TransResolver<?, ?>, Set<Object>> forward,
        Map<TransResolver<?, ?>, Set<Object>> reverse
) {
}
