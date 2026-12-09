# nut-trans

数据翻译库：把业务对象里的码值翻译成可读译文，写入你指定的字段。

## 它解决什么

业务对象里大量字段存的是码值，而界面、报表、导出需要的是可读文本：

- `userId = 1001` → `userName = "张三"`
- `status = 2` → `statusText = "已支付"`

手写这段逻辑意味着每个字段都要重复查询、缓存和空值处理。nut-trans 让你只在字段上声明一次翻译关系，其余交给框架。

## 标识怎么写

类型实现 `Translatable`，在码值字段上标注 `@Translate`：

```java
public class Order implements Translatable {

    @Translate(into = "userName", by = "user")
    private Long userId;
    private String userName;

    @Translate(into = "statusText", by = "order-status")
    private Integer status;
    private String statusText;
}
```

- `into`：译文写入哪个字段。
- `by`：由哪个翻译器翻译，翻译器按名注册在 `TransRegistry` 中。
- 码值字段保持原值，译文只写入 `into` 指定的字段，因此同一对象可重复翻译。

## 翻译标识契约

翻译标识由两部分组成：类型级标记接口 `io.github.archtiger.nuttrans.Translatable` 与字段级注解 `@Translate`。以下规则是对外行为契约的唯一来源，实现设计见 [docs/core/规范/翻译标识设计规范.md](docs/core/规范/翻译标识设计规范.md)。

### 规则 1 参与翻译的类型必须实现 Translatable

框架只翻译实现了 `Translatable` 的类型实例。未实现该接口的类型，即使字段标注了 `@Translate`，也不参与翻译。

### 规则 2 需翻译的字段必须标注 @Translate

`@Translate` 只能标注在非 static 的实例字段上，且必须同时声明：

- `into`：译文写入的字段名。
- `by`：翻译器名，对应翻译器注册表中的名称。

两者均无默认值，缺一即视为声明非法。

### 规则 3 译文只写入 into 指定的字段

- 翻译不修改码值字段，码值字段在翻译前后保持原值。
- 同一实例可重复翻译，重复翻译的结果与首次一致。

### 规则 4 into 指向的字段必须可用

目标字段必须同时满足：

- 与标注 `@Translate` 的码值字段在同一个类中声明。
- 非 static、非 final，可写。
- 不是码值字段自身。
- 类型能够容纳译文。

任一不满足即视为声明非法或翻译失败，不得静默跳过。

### 规则 5 空码值与缺失译文写入 null

- 码值为 `null` 时不调用翻译器，目标字段写入 `null`。
- 翻译器未返回译文时，目标字段写入 `null`，不抛异常。

### 规则 6 by 指定的翻译器名必须已注册

`by` 指定的翻译器名必须在翻译器注册表中存在。名称未注册时翻译失败并抛出异常，不得静默跳过，也不得写入 `null`。

### 规则 7 公开 API 命名遵循统一术语

- 同一概念全库只用一个术语，术语表见设计规范。
- 翻译域类型统一以 `Trans` 为前缀：`Translatable`、`Trans`、`TransRegistry`、`TransPlan`、`TransField`。
- 其余名称使用完整英文单词，除 `Util`、`Meta` 外不得使用自造缩写。
- 类型名用名词；能力用 `-able` 形容词；声明行为的注解用动词原形；注册表以 `Registry` 结尾；异常以 `Exception` 结尾并写明失败原因。
- 方法名以动词开头；同一方法名不得用重载承载不同语义；不得直接暴露 JDK 泛型函数式类型（如 `Function`、`BiFunction`）。

## 尚未纳入契约的范围

批量翻译、译文缓存、对象图递归与继承组合、翻译触发入口、翻译器注册表的注册语义与线程安全尚未定义，不属于本契约。

当前仓库处于设计阶段：只有标记接口 `Translatable` 已落地，标识注解、翻译器与注册表尚未实现。
