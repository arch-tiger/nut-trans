package io.github.archtiger.nut.trans.core.support.model;

import io.github.archtiger.nut.trans.core.resolver.TransResolver;

import java.util.Map;
import java.util.Set;

/**
 *
 * @author : LiXin
 * @description : 这里填写类的作用描述
 * @date : 2026/12/19 21:49
 */
public record TransResolveMeta(
        Map<TransResolver<?, ?>, Set<Object>> forward,
        Map<TransResolver<?, ?>, Set<Object>> reverse
) {
}
