# nut-trans

数据翻译库：把业务对象里的码值翻译成可读译文，写入你指定的字段。

## 它解决什么

业务对象里大量字段存的是码值，而界面、报表、导出需要的是可读文本：

- `userId = 1001` → `userName = "张三"`
- `status = 2` → `statusText = "已支付"`

手写这段逻辑意味着每个字段都要重复查询、缓存和空值处理。nut-trans 让你只在字段上声明一次翻译关系，其余交给框架。

## 快速上手

类型实现 `Translatable`，在**被写入的目标字段**上标注 `@TransBinding` 声明读取来源、翻译器与执行策略：

```java
public class Order implements Translatable {

    private Long userId;
    @TransBinding(from = "userId", resolver = UserResolver.class)
    private String userName;

    private Integer status;
    @TransBinding(from = "status", resolver = OrderStatusDict.class)
    private String statusText;
}

// REVERSE：译文 → 码值（注解标在"被写入"的码值字段上）
public class ReverseOrder implements Translatable {

    private String statusText;
    @TransBinding(from = "statusText", resolver = OrderStatusDict.class, policy = TransPolicy.REVERSE)
    private Integer code;
}
```

执行翻译：

```java
TransKit.apply(order);
```

**执行方向不由调用方选择**，策略在声明时定好，框架按声明执行。

## 模块职责

`trans-core` 只提供能力，不负责装配：

- 提供：注册 API、`@TransBinding` 注解、`TransDeclaration` 工厂、对象图遍历与穿透范围配置、执行器构建与执行入口。
- 不负责：何时调用 `TransDeclarationRegistry.register`、是否扫描注解、扫描哪些包。这些由上层模块（如 `trans-mybatis-plus`）决定。
- 无翻译声明的对象翻译为零动作，不报错；`apply` 只处理当前 `Translatable` 对象，`applyDeep` 会解包容器并穿透包装层，继续寻找嵌套声明。
- 模块：`trans-base` 是 JPMS 模块 `io.github.archtiger.nut.trans.base`，承载声明类型与解析器 API（含 `Dict`、`TransResolver` 及解析器缓存）；`trans-core` 是 `io.github.archtiger.nut.trans.core`，导出 `io.github.archtiger.nut.trans.core`（含 `TransDeclaration`），执行上下文、执行器、动作、遍历器与注解扫描器在不导出的 `.internal` 包。classpath 上使用时模块描述符被忽略，`exports` 不生效；module path 下业务模型所在包需 `opens <包> to io.github.archtiger.bytebean.core`，否则字段访问器无法生成。

## 核心组件

### 注册入口

两个入口各管一类注册，互不替代。

| 入口 | 调用方 | 注册内容 | 键 | 重复注册 |
|:---|:---|:---|:---|:---|
| `TransResolver.register(type, factory)` | 应用 | 解析器实例（工厂创建） | 解析器类 | 幂等，复用已注册实例 |
| `TransDeclarationRegistry.register(type, metas)` | 上层装配模块（手动）与执行器（注解扫描） | 业务类型的完整声明列表 | 业务类型 | 列表内同 target（写入）字段重复即抛；同类二次注册即抛 |

字典枚举不需要显式注册：枚举实现 `Dict`（继承 `TransResolver`）时，首次取解析器按枚举类建一份键/值索引并注册；其余类型未注册时解析抛 `IllegalStateException`。

翻译声明有两种来源，共用一个注册表：

- **手动注册**：装配期一次性调用 `TransDeclarationRegistry.register(type, metas)`，注册该类的全部声明，早于任何翻译。
- **注解扫描**：类没有手动注册时，执行器在**首次翻译该类型时**扫描字段上的 `@TransBinding`，收集成列表后走同一个 `register`；已有手动注册的类完全跳过扫描。

同一类只能注册一次：注册时列表转成不可变 Map 后锁进缓存，二次注册抛 `IllegalStateException`；列表内同一个 target（被写入）字段重复同样抛异常。手动注册必须早于首次翻译，晚到的注册不会进入已构建的执行器。注解沿类继承链进行，声明永远跟随 target（译文字段）：子类 declared 的 target 字段遮蔽父类同名字段时以子类为准；子类未声明的 target 字段上的注解从祖先继承生效。`from` 指定的码值来源也沿继承链向上查找，到 Object 仍未找到即声明非法。注解指定的解析器未注册时，首次翻译抛 `IllegalStateException`。

声明冲突一律快速失败：不做静默覆盖，也不按注册顺序决定谁生效。列表内重复声明、同类二次注册都直接抛异常；静默覆盖会让实际生效的声明取决于注册与扫描的先后，配置漂移要到运行期才暴露。快速失败把冲突留在启动装配或首次翻译的调用栈上，冲突方当场可见。

一个类的声明只能二选一：要么由手动注册的列表提供，要么由字段注解扫描提供，两者不可混用——有手动注册就不再扫描注解，没有手动注册才扫描。理由是混用时一旦出错，即使快速报错，也要同时对照注解与注册代码才能定位冲突的两份声明；单一来源才能让排查只看一处。

### TransResolver<K, V>

翻译解析器接口，码值 ↔ 译文。支持双向：

| 方法 | 策略 | 说明 |
|:---|:---|:---|
| `resolveOne(K code)` | FORWARD | 解析单个码值，无译文返回 null |
| `resolveAll(Collection<K>)` | FORWARD | 批量解析，未命中不出现在结果中 |
| `reverseResolveOne(V value)` | REVERSE | 反查单个译文，无码值返回 null；默认抛 UnsupportedOperationException |
| `reverseResolveAll(Collection<V>)` | REVERSE | 批量反查；默认抛 UnsupportedOperationException |

静态入口：

```java
// 注册解析器：已注册直接返回现有实例，未注册时用工厂创建并缓存
UserResolver resolver = TransResolver.register(UserResolver.class, UserResolver::new);

// 获取已注册实例
UserResolver cached = TransResolver.get(UserResolver.class);
```

字典枚举无需注册：首次取解析器时按枚举类建一份索引并注册，同一枚举类只建一份。

### Context

翻译任务的执行上下文，一次任务创建一个：有可解析键时由 `TransKit` 在按组聚键完成后创建，全程没有待解析键时任务直接结束、不创建上下文。它按解析器分组保存正/反两张解析结果表：收集方把待解析键直接并入按方向分开的聚合表（不产生每实例的中间集合），`TransKit` 对每个解析器各调一次 `resolveAll` 或 `reverseResolveAll`，结果再交由 `Context.of(forward, reverse)` 装载——`of` 只持有入参，不解析也不拷贝；回填时只查表、不再访问解析器。命名空间即解析器实例，上下文因此依赖 `TransResolver`，但不认识策略。构造返回后上下文即密封：只读、只能按命名空间与键取值，不允许中途修改。解析器接口不接收上下文，业务代码不直接调用上下文方法。

- `Context` 位于不导出的 `internal` 包，不是对外类型；外部只能经 `TransKit` 触发创建与关闭。
- `getValueByKey(namespace, code)`：正向取值，码值 → 译文，未命中返回 null。
- `getKeyByValue(namespace, value)`：反向取值，译文 → 码值，未命中返回 null。
- 命名空间按实例身份区分，键按 `equals` 区分；同一命名空间在每个方向上只批量解析一次。
- 解析在创建上下文的过程中完成、早于任何字段写入：解析器抛异常时本次任务零写入。
- REVERSE 同样批量解析，回填查反向表写码值字段，不再逐条回源。
- 上下文非线程安全，任务内单线程使用；执行结束（含异常）时由框架丢弃对结果表的引用，使批量结果尽早可回收，解析器返回的表不被清理。
- `Context` 实现 `AutoCloseable`，由框架在任务结束时关闭；业务代码不要关闭或复用，关闭后上下文不可再用。

### Dict<K, V, E>

字典枚举专用的解析器：枚举实现 `Dict<K, V, E>`（继承 `TransResolver`），其中 `E` 必须是枚举自身类型，普通类无法通过编译。解析委托按枚举类缓存的 `DictResolver` 索引，**FORWARD 和 REVERSE 翻译开箱即用**，不需要额外实现。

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

### 声明入口：TransDeclaration / TransBinding

翻译意图的两种声明方式，**执行策略在此确定**：

| 方式 | 适用场景 | 策略 |
|:---|:---|:---|
| `TransDeclaration.of(...)` 手动构造 | 编程式注册 | 由 `policy` 参数指定，默认 FORWARD |
| `@TransBinding` 注解 | 声明在字段上 | 由 `policy` 属性指定，默认 FORWARD |

```java
// 手动声明（Lambda 工厂传入 getter 引用，resolver 传实现类）
TransDeclaration.of(Order::getUserId, Order::getUserName, UserResolver.class);                        // FORWARD
TransDeclaration.of(ReverseOrder::getStatusText, ReverseOrder::getCode, OrderStatusDict.class, TransPolicy.REVERSE);

// 注解声明（标在被写入的目标字段上，from 指向读取来源）
@TransBinding(from = "userId", resolver = UserResolver.class)
@TransBinding(from = "statusText", resolver = OrderStatusDict.class, policy = TransPolicy.REVERSE)
```

两种声明的 `resolver` 一致，都是解析器实现类 `Class<? extends TransSource>`；执行期按该类取唯一实例，同一解析器不会因声明来源不同而生成多个实例。

策略在声明时确定后，执行端只按声明执行——FORWARD 时：收集全部 origin 码值（from 指向的字段） → 每个解析器一次 `resolveAll` 预取 → 从正向表查译文写入 target（标注字段）；REVERSE 时方向相反。

### TransDeclarationRegistry + TransDeclaration

翻译声明注册表。按类型缓存 `TransDeclaration`，执行期只读。

```java
// 注册翻译声明
TransDeclarationRegistry.register(Order.class, List.of(
    TransDeclaration.of(Order::getUserId, Order::getUserName, UserResolver.class)
));

// 查询（返回不可变视图）
Map<String, TransDeclaration> metas = TransDeclarationRegistry.get(Order.class);
```

### TransKit.apply / applyAll / applyDeep

唯一的对外执行入口，只做三件事：暴露 `apply` / `applyAll` / `applyDeep`、按声明把待翻译对象分组到解析器、创建上下文并按解析器组推进聚键与回填。执行期只按字段索引按策略读写，不反射、不查注册表；分组、收集与回填共用的执行器计划由 `Executor` 自持，深度遍历的字段访问计划由 `ObjectWalker` 自持，`TransKit` 不持有缓存。

```java
TransKit.apply(order);              // 只翻译当前 Order 对象
TransKit.applyAll(orders);          // 批量翻译集合，一次任务共享执行上下文
TransKit.applyDeep(result);         // 先收集对象图，再分组批量翻译
```

- `apply(Translatable)`：参数必须是 `Translatable`，包装为单元素集合后走批量路径，同样创建执行上下文；不解包容器，也不遍历嵌套字段；null 时零动作。
- `applyAll(Collection<? extends Translatable>)`：批量翻译集合中的对象，一次任务创建一个执行上下文，分四步执行——先按声明把每个实例登记到涉及的解析器（同一实例对同一解析器只出现一次），再按解析器组收集待解析键（FORWARD 码值与 REVERSE 译文分别归组），创建上下文时每个解析器按方向各批量解析一次并锁定结果，最后按解析器组回填字段（每组只处理该解析器的动作）；不解包元素内部字段，也不收集嵌套对象；集合为 null 或空时零动作，元素为 null 时跳过；元素按集合迭代顺序处理，同一元素重复出现会重复分组与回填；元素类型未注册翻译声明时不翻译、不抛异常；同一任务内只按本批开始前的字段值翻译，不基于本次写入结果再次翻译。批量入口不重载 `apply`，因为同时实现 `Translatable` 与 `Collection<? extends Translatable>` 的类型会让两个重载无法区分。
- `applyDeep`：由 `ObjectWalker` 收集对象图中的全部 `Translatable` 对象并返回列表，先解包 `Iterable`、数组、`Map` 值、`Optional`，再穿透**可钻类型**的实例字段；收集完成后由 `TransKit` 按声明分组，与 `applyAll` 共用后续按组聚键、上下文构造与回填。收集阶段只发现，不分组、不翻译，翻译阶段写出的对象不再进入本次收集。同一对象与同一容器在一次遍历中只处理一次，共享容器不重复解包；容器自身实现 `Translatable` 时（仅业务自定义的 `Map` / `Iterable` 可能），先收集容器自身再解包，其自身字段不参与下钻。
- `applyDeep` 的根对象不必实现 `Translatable`；类型选择按运行时类，泛型包装、接口或抽象类的实际实现都按运行时对象继续发现，不解析泛型类型实参。
- `ObjectWalker` 不按声明类型预剪枝；同一实例只收集一次，按 DFS 先序返回 `List<Translatable>`，不分组。遍历深度超过 1000 层时抛异常。
- `Executor`、`Action`、`ObjectWalker` 不属于独立对外执行入口，外部通过 `TransKit` 执行。
- 字段不可读或声明非法时立即抛出，不静默跳过。
- 不保证原子性：正反两个方向的批量解析都在回填前完成，解析器异常时本次任务零写入；回填按解析器组逐实例推进，字段访问或写入抛异常时，异常带字段名，已写入的字段不回滚，本次任务剩余动作与对象不再执行。
- 字段访问计划与执行器的缓存按运行时类型各自维护且不失效，首次使用后注册的元数据不生效。

### 执行流程

```mermaid
flowchart TD
    A1[TransKit.apply 单对象] --> S1[包装为单元素集合]
    S1 --> G[按声明分组：Executor.group 把实例登记到各解析器<br/>同一实例对同一解析器只出现一次]
    A2[TransKit.applyAll Collection] --> G
    A3[TransKit.applyDeep] --> W[ObjectWalker 收集]
    W --> B{发现 Translatable 实例?}
    B -- 否 --> W
    B -- 是 --> L[加入返回列表]
    L --> W
    W -->|收集完成| G
    G --> COL[阶段1 按解析器组聚键<br/>每组只处理该解析器的动作<br/>产出按 resolver 分组、按方向分开的待解析键]
    COL --> LOAD[阶段2 TransKit.createContext<br/>每个 resolver 正向一次 resolveAll、反向一次 reverseResolveAll<br/>Context.of(forward, reverse) 只装载<br/>返回即密封]
    LOAD --> AP[阶段3 按解析器组只读回填<br/>FORWARD 查正向表<br/>REVERSE 查反向表]
    AP --> Z[结束]
```

执行器计划在 `Executor.get(type)` 首次调用时按运行时类型构建：读 `TransDeclarationRegistry` 元数据，用 `FieldAccessors` 解析字段索引，之后由 `ClassValue` 缓存不失效。分组、收集与回填复用同一份计划：按解析器组把待解析键并入正/反两组聚合表，由 `TransKit.createContext` 按方向批量解析后交给 `Context.of(forward, reverse)` 装载，返回即密封；回填阶段只读两张表写字段，生产方与消费方只通过上下文传递信息。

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

### @Trans

方法级翻译开关，由上层模块拦截后对指定的翻译位置执行 `TransKit.applyDeep`：解包容器并遍历对象图，翻译其中全部 `Translatable` 对象。注解只声明翻译位置，方向与解析器仍由声明端决定。

| 参数 | 类型 | 默认 | 说明 |
|:---|:---|:---|:---|
| `value` | `TransPosition` | `RETURN` | 翻译位置 |

- `RETURN`：方法正常返回后翻译返回值。
- `PARAMETER`：方法执行前翻译每个参数。
- 位置值为 null 时零动作；根对象不必实现 `Translatable`，可钻包装层与嵌套对象图中的 `Translatable` 都会被翻译。

```java
@Trans
Order detail(Long id);

@Trans(TransPosition.PARAMETER)
void save(Order order);

@Trans(TransPosition.PARAMETER)
void batchSave(SaveRequest request);
```

### TransPolicy

翻译策略枚举，承载执行方向。目前定义 `FORWARD` / `REVERSE`，后续可扩展数据源策略等。

## 翻译标识契约

翻译标识由两部分组成：类型级标记接口 `io.github.archtiger.nut.trans.base.Translatable` 与字段级注解 `@TransBinding`。以下规则是对外行为契约的唯一来源。

### 规则 1 注册与执行的类型都必须实现 Translatable

- 注册翻译元数据时，目标类型必须实现 `Translatable`，否则不得注册。
- 执行翻译时，框架只翻译实现了 `Translatable` 的类型实例；未实现该接口的类型，即使字段标注了 `@TransBinding`，也不参与翻译。

### 规则 2 注解标在被写入的字段上，from 指向读取来源

`@TransBinding` 只能标注在非 static 的实例字段上，**该字段是本次翻译的"写入承受方"**：FORWARD 时译文写入它，REVERSE 时从它读译文反查码值并写回 from 指向的字段。注解必须同时声明：

- `from`：读取来源字段名。FORWARD 时从该字段读码值写入标注字段；REVERSE 时从标注字段读译文反查并写回该字段。查找沿继承链向上进行，到 Object 仍未找到即声明非法。
- `resolver`：翻译器实现类，需提前通过 `TransResolver.register` 以工厂注册；字典枚举无需注册，首次取解析器时按枚举类建索引并注册。
- `policy`：执行策略，默认 FORWARD。

前两者无默认值，缺一即视为声明非法。

### 规则 3 执行策略由声明端决定，执行端不关心

- FORWARD（默认）：读 `from` 字段（码值） → 任务内一次 `resolver.resolveAll` 预取 → 从正向表查译文 → 写标注字段（target）。
- REVERSE：读标注字段（译文） → 任务内一次 `resolver.reverseResolveAll` 预取 → 从反向表查码值 → 写 `from` 字段。
- 执行端按策略分两条路径处理，策略不可在执行时切换。

### 规则 4 标注字段必须可写，from 字段必须可访问

标注字段（target）与 from 指向的字段必须同时满足：

- 标注字段（target）是**声明类的 declared 字段**（保证可写、不因继承遮蔽丢失）。
- 标注字段非 static、非 final，可写。
- from 字段沿继承链向上可访问（包含目标类自身），到 Object 仍未找到即声明非法。
- from 字段与标注字段不是同一个。
- 标注字段只被一条声明写入：同一字段不允许被两条声明写入，FORWARD 与 REVERSE 的写入方都算在内。
- 标注字段不得同时作为另一条声明的 from 字段（即：A 声明写 X 字段、B 声明从 X 字段读 → 结果依赖动作顺序，视为声明非法）。
- 策略为 REVERSE 时，`from` 指向的码值字段必须非 static、非 final、可写。

任一不满足即视为声明非法或翻译失败，不得静默跳过。

### 规则 5 空字段跳过，解析不出结果时不写入

- FORWARD：from 字段（码值）为 null 时跳过，不调用 resolver 也不写标注字段；解析结果中没有该码值时不写标注字段，保留原值。
- REVERSE：标注字段（译文）为 null 时跳过，不调用 resolver 也不写 from 字段；解析结果中没有该译文时不写 from 字段，保留原值。
- 需要清空字段由业务自行写入 null，库不代为清空。

### 规则 6 resolver 必须已注册且支持声明的策略

- `@TransBinding` 的 `resolver` 指定的类型，必须已通过 `TransResolver.register` 注册，或为字典枚举（首次取解析器时按枚举类建索引并注册）。未注册时翻译失败并抛出异常。
- 策略为 REVERSE 时，resolver 未覆盖 `reverseResolveAll`（默认抛 UnsupportedOperationException），在创建上下文、批量反向解析时抛出，不静默跳过，也不会留下部分写入。
- 同一 resolver 的 `resolveAll` 与 `reverseResolveAll` 须返回不同的 Map 实例；共用同一对象时创建上下文即抛 IllegalStateException，不静默按方向覆盖。

### 规则 7 公开 API 命名遵循统一术语

- 同一概念全库只用一个术语。
- 公开翻译域类型以 `Trans` 为前缀：`Translatable`、`TransResolver`、`TransDeclarationRegistry`、`TransKit`、`TransDeclaration`、`TransBinding`、`TransPolicy`、`TransTraversal`。
- 不导出的 `internal` 实现类按职责命名：`Executor`、`Action`、`Context`、`ObjectWalker`、`BindingScanner`、`NodeClassifier`、`TraversalConfig`。
- 其余名称使用完整英文单词，除 `Util`、`Meta` 外不得使用自造缩写。
- 类型名用名词；能力用 `-able` 形容词；声明行为的注解用动词原形；注册表以 `Registry` 结尾；异常以 `Exception` 结尾并写明失败原因。
- 方法名以动词开头；同一方法名不得用重载承载不同语义；除 `Supplier` 外，不得直接暴露 JDK 泛型函数式类型（如 `Function`、`BiFunction`）。

## 尚未纳入契约的范围

事务与回滚、跨任务译文缓存、继承组合、翻译器注册表的线程安全、批量预取的分批大小上限尚未定义，不属于本契约。任务内的一次性批量预取与正/反两张结果表已在 `Context` 章节定义。
