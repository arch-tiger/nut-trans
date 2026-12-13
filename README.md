# nut-trans

数据翻译库：把业务对象里的码值翻译成可读译文，写入你指定的字段。

## 它解决什么

业务对象里大量字段存的是码值，而界面、报表、导出需要的是可读文本：

- `userId = 1001` → `userName = "张三"`
- `status = 2` → `statusText = "已支付"`

手写这段逻辑意味着每个字段都要重复查询、缓存和空值处理。nut-trans 让你只在字段上声明一次翻译关系，其余交给框架。

## 快速上手

类型实现 `Translatable`，在码值字段上标注 `@TransBinding` 声明配对字段、翻译器与执行策略：

```java
public class Order implements Translatable {

    @TransBinding(into = "userName", resolver = UserResolver.class)
    private Long userId;
    private String userName;

    @TransBinding(into = "statusText", resolver = OrderStatusDict.class)
    private Integer status;
    private String statusText;

    // REVERSE：译文 → 码值
    @TransBinding(into = "code", resolver = StatusDict.class, policy = TransPolicy.REVERSE)
    private String statusText;
    private Integer code;
}
```

执行翻译：

```java
TransKit.apply(order);
```

**执行端只有一个 `apply`**，策略在声明时定好，框架按声明执行。

## 模块职责

`trans-core` 只提供能力，不负责装配：

- 提供：注册 API、`@TransBinding` 注解、`TransMeta` 工厂、翻译结构扫描、深度遍历、计划构建与执行入口。
- 不负责：何时调用 `TransRegistry.register`、是否扫描注解、扫描哪些包。这些由上层模块（如 `trans-mybatis-plus`）决定。
- 未注册的类型执行 `TransKit.apply` 时零动作，不报错；`applyDeep` 只跳过该类型自身，仍会遍历其中已注册的嵌套对象。
- 核心 API 位于 `io.github.archtiger.nut.trans`；字典功能位于 `io.github.archtiger.nut.trans.dict`，入口为 `Dict`。

## 核心组件

### 注册入口

三个入口各管一类注册，互不替代。

| 入口 | 调用方 | 注册内容 | 键 | 重复注册 |
|:---|:---|:---|:---|:---|
| `Dict.register(enumType)` | 字典枚举作者，在枚举静态初始化块末尾调用 | 字典键/值索引 | 枚举类 | 幂等，复用已注册实例 |
| `TransResolver.register(type, factory)` | 应用 | 解析器实例（工厂创建） | 解析器类 | 幂等，复用已注册实例 |
| `TransRegistry.register(type, meta)` | 上层装配模块 | 业务类型的翻译声明 | 业务类型 + 码值字段名 | 同字段已注册即抛异常 |

字典枚举必须在静态初始化块末尾调用 `Dict.register` 建立键/值索引，未注册时解析抛 `IllegalStateException`。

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
UserResolver cached = TransResolver.of(UserResolver.class);
```

### Dict<K, V>

字典枚举专用的解析器：枚举实现 `Dict<K, V>`（继承 `TransResolver`），解析委托注册的 `DictResolver`，**FORWARD 和 REVERSE 翻译开箱即用**，不需要额外实现。

```java
public enum OrderStatusDict implements Dict<Integer, String> {
    PAID(2, "已支付"),
    CANCELLED(3, "已取消");

    private final int code;
    private final String text;

    static {
        Dict.register(OrderStatusDict.class);
    }

    OrderStatusDict(int code, String text) { this.code = code; this.text = text; }

    @Override public Integer getKey() { return code; }
    @Override public String getValue() { return text; }
}
```

使用：

```java
// 枚举类加载时自动注册并缓存解析器
TransResolver<Integer, String> resolver = TransResolver.of(OrderStatusDict.class);
String translated = resolver.resolveOne(2);              // "已支付"
Integer reversed = resolver.reverseResolveOne("已支付");    // 2
```

### 声明入口：TransMeta / TransBinding

翻译意图的两种声明方式，**执行策略在此确定**：

| 方式 | 适用场景 | 策略 |
|:---|:---|:---|
| `TransMeta.of(...)` 手动构造 | 编程式注册 | 由 `policy` 参数指定，默认 FORWARD |
| `@TransBinding` 注解 | 声明在字段上 | 由 `policy` 属性指定，默认 FORWARD |

```java
// 手动声明
TransMeta.of(Order::getUserId, Order::getUserName, resolver);                        // FORWARD
TransMeta.of(Order::getStatusText, Order::getCode, resolver, TransPolicy.REVERSE);

// 注解声明
@TransBinding(into = "userName", resolver = UserResolver.class)                    // FORWARD
@TransBinding(into = "code", resolver = StatusDict.class, policy = TransPolicy.REVERSE)
```

策略在声明时确定后，执行端只按声明执行——FORWARD 时：读 origin → `resolveOne` → 写 target；REVERSE 时：读 target → `reverseResolveOne` → 写 origin。

### TransRegistry + TransMeta

翻译元数据注册表。按类型缓存 `TransMeta`，执行期只读。

```java
// 注册翻译声明
TransRegistry.register(Order.class, TransMeta.of(
    Order::getUserId, Order::getUserName, resolver
));

// 查询（返回不可变视图）
Map<String, TransMeta<?, ?>> metas = TransRegistry.get(Order.class);
```

### TransStructureResolver.resolve(Class)

解析类型的翻译结构：以类型为节点、字段为边的翻译对象关系图，描述从根类型出发能到达哪些翻译对象。只读，不执行翻译。

```java
TransStructure structure = TransStructureResolver.resolve(Order.class);
TransNode order = structure.nodes().get(Order.class);   // 本类型的注册元数据与出边
```

- 节点：类型 + 该类型在 `TransRegistry` 中已注册的 `TransMeta` + 指向嵌套翻译对象的边（字段名、目标类型）。
- 边：字段声明类型逐层解包 `Iterable`、数组、`Map` 值、`Optional` 后得到目标类型；`Map` 键、泛型变量、接口实现类不追溯。
- 环：节点按类型存储，自引用与互引用只保留一条边，结构本身无循环引用。
- 只保留自身有翻译声明或能到达翻译声明的类型，无关中间类型剔除；根类型始终保留。
- 字段采集包含父类；JDK 类型不下钻。元数据按类型取自注册表，未注册类型没有声明。
- 解析前需完成 `TransRegistry.register`；首次解析或执行后关闭注册，继续注册抛 `IllegalStateException`，结果按根类型缓存。

### TransKit.apply / applyDeep

唯一的执行入口：按类型缓存翻译计划，执行期只按字段索引按策略读写，不反射、不查注册表。

```java
TransKit.apply(order);        // 只翻译对象本身
TransKit.applyDeep(request);  // 按翻译结构遍历嵌套翻译对象
```

- `TransPlan`、`TransAction`、`TransTraversal` 为包内实现，外部只能通过 `TransKit` 执行。
- `apply`：只翻译对象本身；未注册类型零动作。
- `applyDeep`：根对象不必实现 `Translatable`，按 `TransStructureResolver` 的结构遍历实例对象图，对每个有翻译声明的节点执行该声明类型的计划；非 `Translatable` 节点只作为中间层。
- `applyDeep` 按声明类型遍历与取计划，运行时子类不追溯；同一实例只处理一次，`Iterable`、数组、`Map` 值、`Optional` 逐层解包。
- `applyDeep` 构建遍历计划时预先解析边字段索引并构建各节点计划；字段不可读或声明非法时立即抛出，不静默跳过。
- `applyDeep` 不保证原子性：执行期异常可能留下部分已翻译对象。
- `applyDeep` 的遍历计划按根类型缓存；首次调用后注册关闭。

### 执行流程

```mermaid
flowchart TD
    A[TransKit.apply instance] --> B{PLANS 缓存命中?}
    B -- 是 --> E[TransPlan.apply]
    B -- 否 --> C[TransPlan.of 构建]
    C --> C1[TransRegistry.get type 拿 TransMeta]
    C1 --> C2[FieldAccessors 解析字段索引]
    C2 --> C3[生成 TransAction 数组<br/>每个 action 带 originIndex targetIndex policy]
    C3 --> D[ClassValue 缓存]
    D --> E

    subgraph Plan执行
      E --> F{遍历每个 TransAction}
      F --> G{policy}
      G -- FORWARD --> H[读 originIndex]
      H --> I{code == null?}
      I -- 是 --> F
      I -- 否 --> J[resolver.resolveOne code]
      J --> K[写 targetIndex]
      K --> F
      G -- REVERSE --> L[读 targetIndex]
      L --> M{value == null?}
      M -- 是 --> F
      M -- 否 --> N[resolver.reverseResolveOne value]
      N --> O[写 originIndex]
      O --> F
    end
```

deep=true 时，先由 `TransKit.applyDeep` 按结构图遍历，再对每个节点走上述流程。

### @Trans

方法级翻译开关，由上层模块拦截后对指定的翻译位置执行 `TransKit.apply`；`deep = true` 时执行 `TransKit.applyDeep`。注解只声明翻译位置与深度开关，方向与解析器仍由声明端决定。

| 参数 | 类型 | 默认 | 说明 |
|:---|:---|:---|:---|
| `value` | `TransPosition` | `RETURN` | 翻译位置 |
| `deep` | `boolean` | `false` | 是否深度搜索翻译 |

- `RETURN`：方法正常返回后翻译返回值。
- `PARAMETER`：方法执行前翻译每个参数。
- `deep = false`：只翻译位置上的对象本身；非 `Translatable`、null 或未注册类型的对象零动作，不报错。
- `deep = true`：调用 `TransKit.applyDeep`，按 `TransStructureResolver` 描述的关系图遍历嵌套翻译对象，根对象不必是 `Translatable`；深度遍历成本高，按需开启。

```java
@Trans
Order detail(Long id);

@Trans(TransPosition.PARAMETER)
void save(Order order);

@Trans(value = TransPosition.PARAMETER, deep = true)
void batchSave(SaveRequest request);
```

### TransPolicy

翻译策略枚举，承载执行方向。目前定义 `FORWARD` / `REVERSE`，后续可扩展数据源策略等。

## 翻译标识契约

翻译标识由两部分组成：类型级标记接口 `io.github.archtiger.nut.trans.Translatable` 与字段级注解 `@TransBinding`。以下规则是对外行为契约的唯一来源。

### 规则 1 注册与执行的类型都必须实现 Translatable

- 注册翻译元数据时，目标类型必须实现 `Translatable`，否则不得注册。
- 执行翻译时，框架只翻译实现了 `Translatable` 的类型实例；未实现该接口的类型，即使字段标注了 `@TransBinding`，也不参与翻译。

### 规则 2 需翻译的字段必须标注 @TransBinding

`@TransBinding` 只能标注在非 static 的实例字段上，且必须同时声明：

- `into`：配对的目标字段名。FORWARD 时译文写入此字段，REVERSE 时从此字段读译文反查码值。
- `resolver`：翻译器实现类，需提前通过 `TransResolver.register` 以工厂注册；字典枚举经 `Dict.register` 自动注册。
- `policy`：执行策略，默认 FORWARD。

前两者无默认值，缺一即视为声明非法。

### 规则 3 执行策略由声明端决定，执行端不关心

- FORWARD（默认）：读码值字段 → `resolver.resolveOne` → 写 `into` 字段。
- REVERSE：读 `into` 字段 → `resolver.reverseResolveOne` → 写码值字段。
- 执行端只有一个 `apply` 入口，策略不可在执行时切换。

### 规则 4 into 指向的字段必须可用

目标字段必须同时满足：

- 与标注 `@TransBinding` 的码值字段在同一个类中声明。
- 非 static、非 final，可写。
- 不是码值字段自身。
- 类型能够容纳译文。

任一不满足即视为声明非法或翻译失败，不得静默跳过。

### 规则 5 空字段跳过，空译文写入 null

- FORWARD：码值字段为 null 时跳过，不调用 resolver 也不写 into 字段；resolver 返回 null 时写入 null。
- REVERSE：into 字段为 null 时跳过，不调用 resolver 也不写码值字段；resolver 返回 null 时写入 null。

### 规则 6 resolver 必须已注册且支持声明的策略

- `@TransBinding` 的 `resolver` 指定的类型，必须已通过 `TransResolver.register` 注册（字典枚举经 `Dict.register` 自动注册）。未注册时翻译失败并抛出异常。
- 策略为 REVERSE 时，resolver 未覆盖 `reverseResolveAll`（默认抛 UnsupportedOperationException），对应动作执行时抛出，不静默跳过。

### 规则 7 公开 API 命名遵循统一术语

- 同一概念全库只用一个术语。
- 翻译域类型统一以 `Trans` 为前缀：`Translatable`、`TransResolver`、`TransRegistry`、`TransPlan`、`TransAction`、`TransKit`、`TransTraversal`、`TransStructureResolver`、`TransMeta`、`TransBinding`、`TransPolicy`。
- 其余名称使用完整英文单词，除 `Util`、`Meta` 外不得使用自造缩写。
- 类型名用名词；能力用 `-able` 形容词；声明行为的注解用动词原形；注册表以 `Registry` 结尾；异常以 `Exception` 结尾并写明失败原因。
- 方法名以动词开头；同一方法名不得用重载承载不同语义；除 `Supplier` 外，不得直接暴露 JDK 泛型函数式类型（如 `Function`、`BiFunction`）。

## 尚未纳入契约的范围

批量翻译、事务与回滚、译文缓存、继承组合、翻译器注册表的线程安全尚未定义，不属于本契约。
