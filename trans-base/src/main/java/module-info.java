/**
 * 翻译基础模块：不依赖任何第三方库的声明类型与基础接口。
 */
module io.github.archtiger.nut.trans.base {
    exports io.github.archtiger.nut.trans.base;
    opens io.github.archtiger.nut.trans.base to org.junit.platform.commons;

    // 测试代码（IDEA 用 --patch-module 合入主模块）需访问 JUnit API，运行时可选
    requires static org.junit.jupiter.api;
    // 仅编译期标注 Jackson 注解用；annotations 包名在 Jackson 2/3 间不变，运行时可选
    requires static com.fasterxml.jackson.annotation;
}
