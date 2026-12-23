# nut-trans

数据翻译库：把业务对象里的码值翻译成可读译文，写入你指定的字段。

## 它解决什么

业务对象里大量字段存的是码值，而界面、报表、导出需要的是可读文本：

- `userId = 1001` → `userName = "张三"`
- `status = 2` → `statusText = "已支付"`

手写这段逻辑意味着每个字段都要重复查询、缓存和空值处理。nut-trans 让你只在字段上声明一次翻译关系，其余交给框架。

## 快速上手

类型实现 `Translatable`，在**被写入的目标字段**上标注 `@TransBind` 声明读取来源、翻译器与执行方向：

```java
public class Order implements Translatable {

    private Long userId;
    @TransBind(from = "userId", resolver = UserResolver.class)
    private String userName;

    private Integer status;
    @TransBind(from = "status", resolver = OrderStatusDict.class)
    private String statusText;
}

// 反向（forward = false）：译文 → 码值（注解标在"被写入"的码值字段上）
public class ReverseOrder implements Translatable {

    private String statusText;
    @TransBind(from = "statusText", resolver = OrderStatusDict.class, forward = false)
    private Integer code;
}
```

执行翻译：

```java
TransKit.apply(order);
```

**执行方向不由调用方选择**，方向在声明时定好，框架按声明执行。

## 模块职责

`trans-core` 只提供能力，不负责装配：

- 提供：解析器注册 API、`@TransBind` 注解、声明扫描、对象图遍历与穿透范围配置、执行器构建与执行入口。
- 不负责：何时调用 `TransKit`。翻译声明由 `TransDeclarationRegistry` 在首次使用时扫描并缓存，上层无需装配声明；对象图穿透范围仍由 `TransTraversal` 配置。
- 无翻译声明的对象翻译为零动作，不报错；`apply` 只处理当前 `Translatable` 对象，`applyDeep` 会解包容器并穿透包装层，继续寻找嵌套声明。
- 模块：`trans-base` 是 JPMS 模块 `io.github.archtiger.nut.trans.base`，承载声明类型与解析器 API（含 `Dict`、`TransResolver` 及解析器缓存）；`trans-core` 是 `io.github.archtiger.nut.trans.core`，只导出 `io.github.archtiger.nut.trans.core`，任务编排器、执行器、动作、声明、声明扫描与缓存在不导出的 `.internal` 子包（按职责分为 `decl` / `plan` / `task` / `walk`）。classpath 上使用时模块描述符被忽略，`exports` 不生效；module path 下业务模型所在包需 `opens <包> to io.github.archtiger.bytebean.core`，否则字段访问器无法生成。

## 核心组件

### 解析器注册入口

`TransResolver.register(type, factory)` 注册解析器实例，按解析器类幂等复用；未注册的普通解析器首次翻译抛 `IllegalStateException`。字典枚举实现 `Dict` 时无需显式注册，首次取解析器按枚举类建一份键/值索引并注册。

### 声明扫描入口

翻译声明只来自字段上的 `@TransBind`。`TransDeclarationRegistry` 在首次取某类型时沿继承链扫描注解并缓存结果：有声明缓存不可变 Map，无声明缓存空结果，之后不再扫描。子类同名字段遮蔽父类同名字段时以子类为准；`from` 指定的来源字段沿继承链向上查找，到 Object 仍未找到即声明非法。同一目标字段被多条声明写入时立即抛异常。注解指定的解析器未注册时，首次翻译抛 `IllegalStateException`。

### TransResolver<K, V>

翻译解析器接口，码值 ↔ 译文。支持双向：

| 方法 | 方向 | 说明 |
|:---|:---|:---|
| `resolveOne(K code)` | 正向 | 解析单个码值，无译文返回 null |
| `resolveAll(Collection<K>)` | 正向 | 批量解析，未命中不出现在结果中 |
| `reverseResolveOne(V value)` | 反向 | 反查单个译文，无码值返回 null；默认抛 UnsupportedOperationException |
| `reverseResolveAll(Collection<V>)` | 反向 | 批量反查；默认抛 UnsupportedOperationException |
| `keyType()` | — | default：解析器 K 的运行时真实类型，沿接口泛型实参解析，未参数化返回 `Object` |
| `valueType()` | — | default：解析器 V 的运行时真实类型，语义同 `keyType()` |

静态入口：

```java
// 注册解析器：已注册直接返回现有实例，未注册时用工厂创建并缓存
UserResolver resolver = TransResolver.register(UserResolver.class, UserResolver::new);

// 获取已注册实例
UserResolver cached = TransResolver.get(UserResolver.class);
```

字典枚举无需注册：首次取解析器时按枚举类建一份索引并注册，同一枚举类只建一份。

### 任务结果表

执行翻译任务时由 `TranslationTask` 按解析器分组维护正/反两张结果表（任务内私有、只消费一次）：收集方把待解析键直接并入按方向分开的聚合表（不产生每实例的中间集合），`TranslationTask` 对每个解析器各调一次 `resolveAll` 或 `reverseResolveAll`，结果直接建成两张结果表；回填时只查表、不再访问解析器。命名空间即解析器实例，因此两张表按解析器分组，但不认识方向。结果表填充完成后即只读使用，不允许中途修改。解析器接口不接收结果表，业务代码不直接接触结果表。

### Dict<K, V, E>

字典枚举专用的解析器：枚举实现 `Dict<K, V, E>`（继承 `TransResolver`），其中 `E` 必须是枚举自身类型，普通类无法通过编译。解析委托按枚举类缓存的 `DictResolver` 索引，**正向和反向翻译开箱即用**，不需要额外实现。

```java
public enum OrderStatusDict implements Dict<Integer, String, OrderStatusDict> {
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
// 首次取解析器时自动注册并缓存
TransResolver<Integer, String> resolver = TransResolver.get(OrderStatusDict.class);
String translated = resolver.resolveOne(2);              // "已支付"
Integer reversed = resolver.reverseResolveOne("已支付");    // 2
```

### 声明入口：@TransBind

翻译意图声明在字段上，**执行方向在此确定**：

```java
// 标在被写入的目标字段上，from 指向读取来源
@TransBind(from = "userId", resolver = UserResolver.class)
@TransBind(from = "statusText", resolver = OrderStatusDict.class, forward = false)
```

`resolver` 是解析器实现类 `Class<? extends TransSource>`；执行期按该类取唯一实例，同一解析器不会因声明来源不同而生成多个实例。`forward` 默认 `true`（正向）。

方向在声明时确定后，执行端只按声明执行——`forward = true` 时：收集全部 origin 码值（from 指向的字段） → 每个解析器一次 `resolveAll` 预取 → 从正向表查译文写入 target（标注字段）；`forward = false` 时方向相反。

### TransDeclarationRegistry + TransDeclaration

内部声明扫描与缓存入口。首次按类型取声明时扫描 `@TransBind`：有声明返回不可变 Map，无声明返回空结果并缓存，之后只读复用。`TransDeclaration` 与 `TransDeclarationRegistry` 位于不导出的 `internal.decl` 包，业务代码不直接调用。

### TransKit.apply / applyAll / applyDeep

唯一的对外执行入口，只暴露 `apply` / `applyAll` / `applyDeep` 并判空包装，把一次任务交给 `TranslationTask`：按声明把待翻译对象分组到解析器、聚键、批量解析并按解析器组回填。执行期只按字段索引按方向读写，不反射、不查注册表；执行器计划由 `Executor` 按类缓存，深度遍历的字段访问计划由 `ObjectWalker` 自持，`TransKit` 不持有缓存与任务状态。

```java
TransKit.apply(order);              // 只翻译当前 Order 对象
TransKit.applyAll(orders);          // 批量翻译集合，一次任务共用结果表
TransKit.applyDeep(result);         // 先收集对象图，再分组批量翻译
```

- `apply(Translatable)`：参数必须是 `Translatable`，包装为单元素集合后走批量路径，同样走批量解析与回填；不解包容器，也不遍历嵌套字段；null 时零动作。
- `applyAll(Collection<? extends Translatable>)`：批量翻译集合中的对象，一次任务共用正/反两张结果表，分四步执行——先按声明把每个实例登记到涉及的解析器（同一实例对同一解析器只出现一次），再按解析器组收集待解析键（正向码值与反向译文分别归组），批量解析时每个解析器按方向各解析一次，最后按解析器组回填字段（每组只处理该解析器的动作）；不解包元素内部字段，也不收集嵌套对象；集合为 null 或空时零动作，元素为 null 时跳过；元素按集合迭代顺序处理，同一元素重复出现会重复分组与回填；元素类型未注册翻译声明时不翻译、不抛异常；同一任务内只按本批开始前的字段值翻译，不基于本次写入结果再次翻译。批量入口不重载 `apply`，因为同时实现 `Translatable` 与 `Collection<? extends Translatable>` 的类型会让两个重载无法区分。
- `applyDeep`：由 `ObjectWalker` 收集对象图中的全部 `Translatable` 对象并返回列表，先解包 `Iterable`、数组、`Map` 值、`Optional`，再穿透**可钻类型**的实例字段；收集完成后由 `TranslationTask` 按声明分组，与 `applyAll` 共用后续按组聚键、批量解析与回填。收集阶段只发现，不分组、不翻译，翻译阶段写出的对象不再进入本次收集。同一对象与同一容器在一次遍历中只处理一次，共享容器不重复解包；容器自身实现 `Translatable` 时（仅业务自定义的 `Map` / `Iterable` 可能），先收集容器自身再解包，其自身字段不参与下钻。
- `applyDeep` 的根对象不必实现 `Translatable`；类型选择按运行时类，泛型包装、接口或抽象类的实际实现都按运行时对象继续发现，不解析泛型类型实参。
- `ObjectWalker` 不按声明类型预剪枝；同一实例只收集一次，按 DFS 先序返回 `List<Translatable>`，不分组。遍历深度超过 1000 层时抛异常。
- `Executor`、`Action`、`ObjectWalker`、`TranslationTask` 不属于独立对外执行入口，外部通过 `TransKit` 执行。
- 字段不可读或声明非法时立即抛出，不静默跳过。
- 不保证原子性：正反两个方向的批量解析都在回填前完成，解析器异常时本次任务零写入；回填按解析器组逐实例推进，字段访问或写入抛异常时，异常带字段名，已写入的字段不回滚，本次任务剩余动作与对象不再执行。
- 字段访问计划、声明扫描与执行器的缓存按运行时类型各自维护且不失效，首次使用后的注解变化不生效。

### 执行流程

```mermaid
flowchart TD
    A1[TransKit.apply 单对象] --> S1[包装为单元素集合]
    S1 --> G[按声明分组：TranslationTask 按执行器的解析器列表登记实例<br/>同一实例对同一解析器只出现一次]
    A2[TransKit.applyAll Collection] --> G
    A3[TransKit.applyDeep] --> W[ObjectWalker 收集]
    W --> B{发现 Translatable 实例?}
    B -- 否 --> W
    B -- 是 --> L[加入返回列表]
    L --> W
    W -->|收集完成| G
    G --> COL[阶段1 按解析器组聚键：Action.readKey 返回本动作的输入键<br/>每组只处理该解析器的动作<br/>产出按 resolver 分组、按方向分开的待解析键]
    COL --> LOAD[阶段2 批量解析<br/>某方向聚到非空键才调用：resolveAll / reverseResolveAll 各自最多一次<br/>结果建成正/反两张私有结果表]
    LOAD --> AP[阶段3 按解析器组只读回填：Action.apply<br/>正向查正向表<br/>反向查反向表]
    AP --> Z[结束]
```

执行器计划在 `Executor.get(type)` 首次调用时按运行时类型构建：读 `TransDeclarationRegistry` 元数据，用 `FieldAccessors` 解析字段索引，之后由 `ClassValue` 缓存不失效。分组、收集与回填复用同一份计划：按解析器组把待解析键并入正/反两组聚合表，由 `TranslationTask` 按方向批量解析建成任务内私有的正/反两张结果表；回填阶段只读两张表写字段，生产方与消费方只通过这两张表传递信息。

`apply(Translatable)` 包装为单元素集合后走同一四阶段；`applyDeep` 先收集完整对象图，再按声明分组并走同一执行链，翻译阶段写出的对象不进入本次收集。

### 可钻类型配置：TransTraversal

`applyDeep` 的字段穿透范围由 `TransTraversal` 配置。默认只穿透四类容器与 `Translatable` 实现类；其余类型判为标量，不读其字段。需要穿透的包装层由应用显式登记：

| 方法 | 作用 |
|:---|:---|
| `TransTraversal.register(Class<?>)` | 登记单个可钻类型，按运行时类精确匹配 |
| `TransTraversal.registerPackage(String)` | 登记业务包前缀，该前缀下的类可钻 |

- 可钻类型 = `Translatable` 实现类 ∪ 已登记类 ∪ 已登记包前缀下的类。四类容器（数组、`Map`、`Iterable`、`Optional`）始终解包，不参与登记。
- 未登记的非 `Translatable` 包装层不会被穿透：其内部 `Translatable` 不会被发现，这是静默行为，不抛异常。
- 登记按类型/包前缀累积，不提供移除；须在首次 `applyDeep` 之前完成。节点元数据按运行时类用 `ClassValue` 缓存且不失效，晚到的登记对已缓存类型不生效。
- 登记仅影响遍历穿透范围，不改变翻译声明的执行；未被发现的对象即使有声明也不参与翻译。
- 字段穿透仍跳过两类字段：基本类型字段，以及由 JDK 模块中的类声明的字段（如 `Throwable.backtrace`，模块规则下不可读且承载不了翻译声明）。数组元素为基本类型时整支判为标量，其余数组逐元素解包。
- 登记入口非线程安全，装配期单线程调用；module path 下业务模型所在包仍需对遍历器开放（见模块职责）。

### @NutTrans

方法级翻译开关，由上层模块拦截后对指定的翻译位置执行 `TransKit.applyDeep`：解包容器并遍历对象图，翻译其中全部 `Translatable` 对象。注解只声明翻译位置，方向与解析器仍由声明端决定。

| 参数 | 类型 | 默认 | 说明 |
|:---|:---|:---|:---|
| `value` | `TransPosition` | `RETURN` | 翻译位置 |

- `RETURN`：方法正常返回后翻译返回值。
- `PARAMETER`：方法执行前翻译每个参数。
- `BOTH`：方法执行前翻译每个参数，返回后翻译返回值（`PARAMETER` + `RETURN` 的组合）。
- 位置值为 null 时零动作；根对象不必实现 `Translatable`，可钻包装层与嵌套对象图中的 `Translatable` 都会被翻译。

```java
@NutTrans
Order detail(Long id);

@NutTrans(TransPosition.PARAMETER)
void save(Order order);

@NutTrans(TransPosition.PARAMETER)
void batchSave(SaveRequest request);

@NutTrans(TransPosition.BOTH)
Order update(Order order);
```

### Spring Boot 自动装配：trans-spring-boot-starter

引入依赖后自动装配两件事，均无需应用方手写配置。

**解析器自动注册**：容器单例全部就绪后，把容器中所有 `TransResolver` 类型的 Bean 批量登记进全局注册表，省去手写 `TransResolver.register`。Resolver 只要声明为 Spring Bean（如 `@Component` 或 `@Bean` 方法）即可，注册 key 为去除 CGLIB 代理后的原始类，与 `@TransBind(resolver = XxxResolver.class)` 对得上；已注册的类型幂等复用。

**`@NutTrans` 方法拦截**：自动装配一个 AOP 切面拦截标注 `@NutTrans` 的方法。

- 注解只支持方法级；标在类、字段上不生效。
- `RETURN`：方法正常返回后，对返回值执行 `TransKit.applyDeep`；返回值为 null 时零动作。方法抛异常时不执行翻译。
- `PARAMETER`：方法执行前，对每个参数执行 `TransKit.applyDeep`；参数为 null 时跳过。
- `BOTH`：方法执行前翻译每个参数，返回后翻译返回值；两条规则各自适用。
- 翻译过程中抛出的异常直接向上抛出，不静默吞掉；此时方法本身若已执行完毕，返回的是带翻译异常的调用结果。
- starter 不传递 Spring Boot 版本，编译期以 Spring Boot 3.x 的 API 为基线，运行期由应用方 classpath 决定实际版本，Spring Boot 3.x 与 4.x 均可使用。

## 翻译标识契约

翻译标识由两部分组成：类型级标记接口 `io.github.archtiger.nut.trans.base.Translatable` 与字段级注解 `@TransBind`。以下规则是对外行为契约的唯一来源。

### 规则 1 执行类型必须实现 Translatable

- 执行翻译时，框架只翻译实现了 `Translatable` 的类型实例；未实现该接口的类型，即使字段标注了 `@TransBind`，也不参与声明扫描和翻译。

### 规则 2 注解标在被写入的字段上，from 指向读取来源

`@TransBind` 只能标注在非 static 的实例字段上，**该字段是本次翻译的"写入承受方"**：正向时译文写入它，反向时从它读译文反查码值并写回 from 指向的字段。注解必须同时声明：

- `from`：读取来源字段名。正向时从该字段读码值写入标注字段；反向时从标注字段读译文反查并写回该字段。查找沿继承链向上进行，到 Object 仍未找到即声明非法。
- `resolver`：翻译器实现类，需提前通过 `TransResolver.register` 以工厂注册；字典枚举无需注册，首次取解析器时按枚举类建索引并注册。
- `forward`：执行方向，默认 `true`（正向），`false` 为反向。

`from` 与 `resolver` 无默认值，缺一即视为声明非法。

### 规则 3 执行方向由声明端决定，执行端不关心

- `forward = true`（默认，正向）：读 `from` 字段（码值） → 任务内一次 `resolver.resolveAll` 预取 → 从正向表查译文 → 写标注字段（target）。
- `forward = false`（反向）：读标注字段（译文） → 任务内一次 `resolver.reverseResolveAll` 预取 → 从反向表查码值 → 写 `from` 字段。
- 执行端按方向分两条路径处理，方向不可在执行时切换。

### 规则 4 标注字段必须可写，from 字段必须可访问

标注字段（target）与 from 指向的字段必须同时满足：

- 标注字段（target）是**声明类的 declared 字段**（保证可写、不因继承遮蔽丢失）。
- 标注字段非 static、非 final，可写；类型为 `MutableValue<T>` 时例外，见下方容器规则。
- from 字段沿继承链向上可访问（包含目标类自身），到 Object 仍未找到即声明非法。
- from 字段与标注字段不是同一个。
- 标注字段只被一条声明写入：同一字段不允许被两条声明写入，正向与反向的写入方都算在内。
- 标注字段不得同时作为另一条声明的 from 字段（即：A 声明写 X 字段、B 声明从 X 字段读 → 结果依赖动作顺序，视为声明非法）。
- `forward = false` 时，`from` 指向的码值字段必须非 static、非 final、可写；类型为 `MutableValue<T>` 时同样例外。
- origin 字段类型必须可赋值给解析器 K，target 字段类型必须可赋值给解析器 V；解析器未参数化时 K/V 按 `Object` 处理，任意字段类型放行。
- **`MutableValue<T>` 容器字段**：码值或译文字段为 `io.github.archtiger.nut.trans.base.MutableValue<T>` 时，容器字段本身允许 final；聚键读 `get()`、回填走 `set()` 原地更新，不替换字段引用。K/V 类型兼容按 `T` 判定，`T` 未能解析为具体类时按 `Object` 放行。

任一不满足即视为声明非法或翻译失败，不得静默跳过。

### 规则 5 空字段跳过，解析不出结果时不写入

- `forward = true`：from 字段（码值）为 null 时跳过，不调用 resolver 也不写标注字段；解析结果中没有该码值时不写标注字段，保留原值。
- `forward = false`：标注字段（译文）为 null 时跳过，不调用 resolver 也不写 from 字段；解析结果中没有该译文时不写 from 字段，保留原值。
- `MutableValue<T>` 字段为 null 或 `get()` 为 null 时同样跳过：不调用 resolver，也不向容器写入。
- 需要清空字段由业务自行写入 null，库不代为清空。

### 规则 6 resolver 必须已注册且支持声明的方向

- `@TransBind` 的 `resolver` 指定的类型，必须已通过 `TransResolver.register` 注册，或为字典枚举（首次取解析器时按枚举类建索引并注册）。未注册时翻译失败并抛出异常。
- `forward = false` 时，resolver 未覆盖 `reverseResolveAll`（默认抛 UnsupportedOperationException），在批量反向解析时抛出，不静默跳过，也不会留下部分写入。

### 规则 7 公开 API 命名遵循统一术语

- 同一概念全库只用一个术语。
- 公开翻译域类型以 `Trans` 为前缀：`Translatable`、`TransResolver`、`TransKit`、`TransBind`、`TransTraversal`。
- 不导出的 `internal` 实现类按职责命名：`TransDeclaration`、`TransDeclarationRegistry`、`TranslationTask`、`Executor`、`ActionCompiler`、`Action`、`ObjectWalker`、`NodeClassifier`、`TraversalConfig`。
- 其余名称使用完整英文单词，除 `Util`、`Meta` 外不得使用自造缩写。
- 类型名用名词；能力用 `-able` 形容词；声明行为的注解用动词原形；注册表以 `Registry` 结尾；异常以 `Exception` 结尾并写明失败原因。
- 方法名以动词开头；同一方法名不得用重载承载不同语义；除 `Supplier` 外，不得直接暴露 JDK 泛型函数式类型（如 `Function`、`BiFunction`）。

## 异常行为清单

以下是框架主动抛出的异常，按触发时机分组。框架不吞异常、不静默跳过声明非法的配置；解析器实现方在 `resolveAll` / `reverseResolveAll` 内部抛出的异常属于实现方责任，不在本清单内。

### 声明扫描期（首次 `Executor.get(type)` 触发，结果按类缓存不失效）

| 触发场景 | 异常类型 | 消息 |
|:---|:---|:---|
| 标了 `@TransBind` 的字段是 static | `IllegalStateException` | `io.github.archtiger.nut.trans.base.TransBind field <字段名> in <声明类> must not be static` |
| `from` 指定的来源字段沿继承链向上到 Object 仍找不到 | `IllegalStateException` | `Origin field <字段名> not reachable from <声明类> (checked up to Object)` |
| 同一目标字段被多条 `@TransBind` 声明写入 | `IllegalStateException` | `Field <目标字段名> has more than one translation declaration in <类>` |
| 声明类没有任何可访问字段（`FieldAccessors.of` 返回空） | `IllegalStateException` | `No accessible field in <类>` |
| 来源字段（正向 origin / 反向 target）的 getter 索引不可用 | `IllegalStateException` | `<Origin\|Target> field <字段名> not found in <类>` |
| 目标字段（正向 target / 反向 origin）的 setter 索引不可用 | `IllegalStateException` | `<Target\|Origin> field <字段名> not writable in <类>` |
| 来源字段与目标字段是同一字段 | `IllegalStateException` | `Origin and target must differ: <origin 字段> in <类>` |
| 同一写字段被多条声明写入 | `IllegalStateException` | `Field <字段名> written by more than one declaration in <类>` |
| 某字段被一条声明写入、同时被另一条声明读取（读写交叉） | `IllegalStateException` | `Field <字段名> written by one declaration and read by another, so the result depends on action order: <类>` |
| origin 字段类型不能赋值给解析器 K（码值类型） | `IllegalStateException` | `Origin field <origin 字段> of type <字段类型> is not assignable to resolver key type <K 类型> of <解析器类> in <target 字段>` |
| target 字段类型不能赋值给解析器 V（译文类型） | `IllegalStateException` | `Target field <target 字段> of type <字段类型> is not assignable to resolver value type <V 类型> of <解析器类> in <origin 字段>` |
| 注解指定的解析器类型未注册且非字典枚举 | `IllegalStateException` | `Resolver <解析器类全名> not registered` |
| 字典枚举的 key 为 null | `NullPointerException` | （`Objects.requireNonNull` 默认消息，`dict.getKey()` 不能为 null） |
| 字典枚举的 value 为 null | `NullPointerException` | （`Objects.requireNonNull` 默认消息，`dict.getValue()` 不能为 null） |
| 字典枚举不是 enum 声明类（如普通类实现 Dict，编译期已被自类型上界拒绝，运行期兜底） | `IllegalStateException` | `Dict implementation <类> must be an enum declaration class` |
| 字典枚举存在重复 key | `IllegalStateException` | `Duplicate key <key> in <枚举类>` |
| 字典枚举存在重复 value | `IllegalStateException` | `Duplicate value <value> in <枚举类>` |

### 注册与登记期

| 触发场景 | 异常类型 | 消息 |
|:---|:---|:---|
| `TransResolver.get(null)` | `NullPointerException` | `key must not be null` |
| `TransResolver.register(null, factory)` | `NullPointerException` | `key must not be null` |
| `TransResolver.register(type, null)` | `NullPointerException` | `factory must not be null` |
| `TransResolver.register(type, factory)` 的工厂返回 null | `NullPointerException` | `factory returned null` |
| `TransTraversal.register(null)` | `NullPointerException` | `type must not be null` |
| `TransTraversal.registerPackage(null \| "")` | `IllegalArgumentException` | `package prefix must not be null or empty` |

### 执行期（`TransKit.apply / applyAll / applyDeep`）

| 触发场景 | 异常类型 | 消息 |
|:---|:---|:---|
| 反向翻译时解析器未覆盖 `reverseResolveAll`（用了默认实现） | `UnsupportedOperationException` | `<解析器类全名> does not support reverse translation` |
| 对象图遍历深度超过 1000 层 | `IllegalStateException` | `Object graph traversal exceeds max depth 1000` |
| `applyDeep` 穿透字段时反射读值被模块规则拒绝（`IllegalAccessException`） | `IllegalStateException` | `Field <字段名> not readable in <运行时类>` |
| 回填时反射写值失败（如类型不兼容） | `IllegalStateException` | `Failed to write field <字段名> of <运行时类>: <底层异常消息>` |

### 零动作（不抛异常）

以下行为按契约静默处理，不抛异常：`apply / applyAll / applyDeep` 入参为 null 或空集合；元素为 null 跳过；实例无翻译声明时零动作；origin（正向）/ target（反向）字段为 null 跳过；`MutableValue` 容器字段为 null 或 `get()` 为 null 时跳过；解析结果未命中该键时不写字段；`applyDeep` 根对象不实现 `Translatable`；可钻类型未登记的非 `Translatable` 包装层不穿透；`@NutTrans` 注解标在类或字段上不生效。

## 尚未纳入契约的范围

事务与回滚、跨任务译文缓存、继承组合、翻译器注册表的线程安全、批量预取的分批大小上限尚未定义，不属于本契约。任务内的一次性批量预取与正/反两张结果表已在「任务结果表」章节定义。
