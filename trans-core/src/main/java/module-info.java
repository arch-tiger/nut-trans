/**
 * 翻译核心模块：导出公开 API 与字典、策略包，实现类放在不导出的 {@code internal} 包。
 */
module io.github.archtiger.nut.trans.core {
    requires transitive cn.hutool.core;
    requires io.github.archtiger.bytebean.core;

    exports io.github.archtiger.nut.trans.core;
    exports io.github.archtiger.nut.trans.core.dict;
    exports io.github.archtiger.nut.trans.core.policy;
}
