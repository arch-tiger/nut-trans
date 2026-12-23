/**
 * 翻译核心模块：导出翻译门面与元数据 API；声明类型由 base 模块提供，实现类放在不导出的 {@code internal} 包。
 */
module io.github.archtiger.nut.trans.core {
    requires io.github.archtiger.bytebean.core;
    requires io.github.archtiger.bytebean.shaded.caffeine;
    requires io.github.archtiger.nut.trans.base;

    // 测试代码（IDEA 用 --patch-module 合入主模块）需访问 JUnit API，运行时可选
    requires static org.junit.jupiter.api;

    exports io.github.archtiger.nut.trans.core;
}
