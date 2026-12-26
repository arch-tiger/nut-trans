/**
 * 翻译基础模块：不依赖任何第三方库的声明类型与基础接口。
 */
module io.github.archtiger.nut.trans.base {
    exports io.github.archtiger.nut.trans.base;

    // 仅对 core 模块开放字段泛型实参解析（GenericTypes.resolveFieldArgument），不全局导出
    exports io.github.archtiger.nut.trans.base.internal.type to io.github.archtiger.nut.trans.core;

    // 仅编译期标注 Jackson 注解与 jspecify 类型使用，运行时可选；annotations 包名在 Jackson 2/3 间不变
    requires static com.fasterxml.jackson.annotation;
    requires static org.jspecify;
}
