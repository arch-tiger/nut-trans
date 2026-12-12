# nut-trans

数据翻译库：把业务对象里的码值翻译成可读译文，写入你指定的字段。

## 它解决什么

业务对象里大量字段存的是码值，而界面、报表、导出需要的是可读文本：

- `userId = 1001` → `userName = "张三"`
- `status = 2` → `statusText = "已支付"`

手写这段逻辑意味着每个字段都要重复查询、缓存和空值处理。nut-trans 让你只在字段上声明一次翻译关系，其余交给框架。

## 快速上手

类型实现 `Translatable`，在码值字段上标注 `@TransBinding` 声明译文目标和翻译器：

```java
public class Order implements Translatable {

    @TransBinding(into = "userName", resolver = UserResolver.class)
    private Long userId;
    private String userName;

    @TransBinding(into = "statusText", resolver = OrderStatusDict.class)
    private Integer status;
    private String statusText;
}
```

执行翻译：

```java
TransKit.apply(order);
```

## 核心组件

### TransResolver<K, V>

翻译解析器接口，码值 → 译文。支持双向：

| 方法 | 方向 | 说明 |
|:---|:---|:---|
| `resolveOne(K code)` | 正向 | 解析单个码值，无译文返回 null |
| `resolveAll(Collection<K>)` | 正向 | 批量解析，未命中不出现在结果中 |
| `reverseResolveOne(V value)` | 反向 | 反查单个译文，无码值返回 null；默认抛 UnsupportedOperationException |
| `reverseResolveAll(Collection<V>)` | 反向 | 批量反查；默认抛 UnsupportedOperationException |

静态入口：

```java
// 注册解析器（同一类型只允许注册一次，重复注册抛异常）
TransResolver.register(UserResolver.class, new UserResolver());

// 获取已注册实例
UserResolver resolver = TransResolver.of(UserResolver.class);
```

### Dict<K, V>

字典枚举专用的解析器：枚举实现 `Dict<K, V>`（继承 `TransResolver`），自带双向索引缓存，**正向和反向翻译开箱即用**，不需要额外实现。

```java
public enum OrderStatusDict implements Dict<Integer, String> {
    PAID(2, "已支付"),
    CANCELLED(3, "已取消");

    private final int code;
    private final String text;

    OrderStatusDict(int code, String text) { this.code = code; this.text = text; }

    @Override public Integer getKey() { return code; }
    @Override public String getValue() { return text; }
}
```

使用：

```java
// 枚举类加载时自动缓存
Map<Integer, String> translated = OrderStatusDict.resolveOne(2);  // "已支付"
Map<String, Integer> reversed = OrderStatusDict.reverseResolveOne("已支付");  // 2
```

### TransRegistry + TransMeta

翻译元数据注册表。按类型缓存 `TransMeta`（码值字段名 + 目标字段名 + 解析器），执行期只读。

```java
// 注册（同一类型同一 originName 重复注册抛异常）
TransRegistry.register(Order.class, TransMeta.of(
    Order::getUserId, Order::getUserName, resolver
));

// 查询（返回不可变视图）
Map<String, TransMeta<?, ?>> metas = TransRegistry.get(Order.class);
```

### TransKit.apply(Translatable)

门面入口：按类型缓存翻译计划，执行期只按字段索引读写，不反射、不查注册表。

## 翻译标识契约

翻译标识由两部分组成：类型级标记接口 `io.github.archtiger.nut.trans.Translatable` 与字段级注解 `@TransBinding`。以下规则是对外行为契约的唯一来源。

### 规则 1 注册与执行的类型都必须实现 Translatable

- 注册翻译元数据时，目标类型必须实现 `Translatable`，否则不得注册。
- 执行翻译时，框架只翻译实现了 `Translatable` 的类型实例；未实现该接口的类型，即使字段标注了 `@TransBinding`，也不参与翻译。

### 规则 2 需翻译的字段必须标注 @TransBinding

`@TransBinding` 只能标注在非 static 的实例字段上，且必须同时声明：

- `into`：译文写入的字段名。
- `resolver`：翻译器实现类，实例需提前通过 `TransResolver.register` 注册。

两者均无默认值，缺一即视为声明非法。

### 规则 3 译文只写入 into 指定的字段

- 翻译不修改码值字段，码值字段在翻译前后保持原值。
- 同一实例可重复翻译，重复翻译的结果与首次一致。

### 规则 4 into 指向的字段必须可用

目标字段必须同时满足：

- 与标注 `@TransBinding` 的码值字段在同一个类中声明。
- 非 static、非 final，可写。
- 不是码值字段自身。
- 类型能够容纳译文。

任一不满足即视为声明非法或翻译失败，不得静默跳过。

### 规则 5 空码值不写入，缺失译文写入 null

- 码值为 `null` 时不调用翻译器，也不写目标字段，目标字段保持原值。
- 翻译器未返回译文时，目标字段写入 `null`，不抛异常。

### 规则 6 resolver 必须已注册

`@TransBinding` 的 `resolver` 指定的类型，必须已通过 `TransResolver.register` 注册实例。未注册时翻译失败并抛出异常，不得静默跳过。

### 规则 7 公开 API 命名遵循统一术语

- 同一概念全库只用一个术语。
- 翻译域类型统一以 `Trans` 为前缀：`Translatable`、`TransResolver`、`TransRegistry`、`TransPlan`、`TransAction`、`TransKit`、`TransMeta`、`TransBinding`。
- 其余名称使用完整英文单词，除 `Util`、`Meta` 外不得使用自造缩写。
- 类型名用名词；能力用 `-able` 形容词；声明行为的注解用动词原形；注册表以 `Registry` 结尾；异常以 `Exception` 结尾并写明失败原因。
- 方法名以动词开头；同一方法名不得用重载承载不同语义；不得直接暴露 JDK 泛型函数式类型（如 `Function`、`BiFunction`）。

## 反向翻译

`TransResolver` 接口已支持反向解析（`reverseResolveOne` / `reverseResolveAll`），执行链路已全部接通：

```java
// 正向：码值 → 译文
TransKit.apply(order);
// 反向：译文 → 码值
TransKit.reverseApply(order);
```

| 层 | 正向 | 反向 |
|:---|:---|:---|
| `TransAction` | `apply` | `applyReverse` |
| `TransPlan` | `apply` | `reverseApply` |
| `TransKit` | `apply` | `reverseApply` |

反向翻译的空值处理与正向对称：target 字段为 null 时跳过，反查器返回 null 时写入 origin 字段。解析器未实现反向（默认抛 UnsupportedOperationException）时，对应字段的反查直接抛出，不静默跳过。

`Dict` 枚举字典正向和反向开箱即用；数据源等自定义 resolver 需自行覆盖 `reverseResolveAll`。

## 尚未纳入契约的范围

批量翻译、译文缓存、对象图递归与继承组合、翻译触发入口、翻译器注册表的线程安全尚未定义，不属于本契约。
