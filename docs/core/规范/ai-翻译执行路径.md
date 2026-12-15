# 翻译执行路径

本文按当前源码说明 `TransKit` 从入口到字段读写、解析器调用的执行过程。`@Trans` 的拦截和参数选择由上层模块负责，本文从 `TransKit` 开始。

## 1. 调用链

```text
TransKit.apply(instance)
└─ TransExecutor.get(instance.getClass())
   ├─ 首次：TransExecutor.build(type)
   │  ├─ TransRegistry.get(type)
   │  └─ FieldAccessors 解析 origin / target 字段索引
   └─ executor.apply(instance)
      └─ TransAction.apply(accessors, instance)
         ├─ FieldAccessors.get(...)
         ├─ TransResolver.resolveOne / reverseResolveOne(...)
         └─ FieldAccessors.set(...)

TransKit.applyDeep(root)
└─ TransObjectWalker.INSTANCE.apply(root)
   └─ visit / walk 递归遍历运行时对象图
      ├─ 遇到 Translatable：复用上述 TransExecutor 执行链
      └─ 按 FieldTraversalPlan 读取实例字段，继续 visit
```

| 组件 | 执行职责 |
| :--- | :--- |
| `TransKit` | 判空并选择单对象执行或深度探路，不持有缓存 |
| `TransObjectWalker` | 解包容器、遍历实例字段、去重，并把 `Translatable` 交给执行器 |
| `TransExecutor` | 按运行时类型缓存一组 `TransAction`，依次执行当前对象的翻译动作 |
| `TransAction` | 按字段索引读取输入值、调用解析器、回写结果 |
| `TransRegistry` | 提供类型已注册的 `TransMeta`，只在构建执行器时读取 |
| `TransMeta` | 提供字段名、解析器实例和 `FORWARD` / `REVERSE` 策略 |

## 2. 总体流程

```mermaid
flowchart TD
    Start(["调用方"]) --> Kit{"TransKit 入口"}

    Kit -->|"apply(instance)"| A0{"instance == null?"}
    A0 -->|"是"| End0(["直接返回"])
    A0 -->|"否"| AGet["TransExecutor.get(instance.getClass())"]
    AGet --> AExec["executor.apply(instance)"]
    AExec --> AActions["执行当前对象的全部 TransAction"]
    AActions --> AEnd(["apply 返回"])

    Kit -->|"applyDeep(root)"| D0{"root == null?"}
    D0 -->|"是"| End0
    D0 -->|"否"| DApply["TransObjectWalker.apply(root)"]
    DApply --> Visit["visit(root, visited, 0)<br/>depth > 1000 抛 IllegalStateException"]

    Visit --> VNull{"value == null?"}
    VNull -->|"是"| VReturn["结束当前分支"]
    VNull -->|"否"| VKind{"运行时形态"}
    VKind -->|"数组"| VArray["元素类型不可承载翻译声明时跳过<br/>否则 Array.get 逐个取元素"]
    VKind -->|"Map"| VMap["只遍历 map.values()"]
    VKind -->|"Iterable"| VIterable["逐个取元素"]
    VKind -->|"Optional"| VOptional["有值时取出"]
    VArray --> Visit
    VMap --> Visit
    VIterable --> Visit
    VOptional --> Visit

    VKind -->|"JDK 标量"| Skip["DESCENDABLE 为 false，返回"]
    VKind -->|"其他对象"| Walk["walk(instance, visited, depth)"]
    Walk --> Seen{"visited.add(instance)"}
    Seen -->|"false"| VReturn
    Seen -->|"true"| IsTrans{"instance instanceof Translatable?"}
    IsTrans -->|"是"| DGet["TransExecutor.get(instance.getClass())"]
    DGet --> DExec["executor.apply(instance)"]
    DExec --> DPlan
    IsTrans -->|"否"| DPlan["获取运行时类的 FieldTraversalPlan"]
    DPlan --> DNext{"还有未处理字段?"}
    DNext -->|"是"| DRead["按 edgeIndex 读取字段值"]
    DRead --> Visit
    DNext -->|"否"| VReturn
```

`apply` 不读取嵌套字段。`applyDeep` 对每个非容器对象先去重；首次访问时，若对象实现 `Translatable`，先执行当前对象，再遍历其字段。容器只负责拆值，不进入 `walk`，也不会因容器自身实现 `Translatable` 而执行翻译。

去重集合按线程从 `VISITED_POOL` 借还：`apply` 取一个集合，`finally` 中 clear 后归还；嵌套调用各取一个集合，互不污染。`walk` 在处理非容器对象前按对象身份去重，不使用业务对象的 `equals` / `hashCode`。容器在拆值前不写入该集合。`visit` 按递归深度计数，超过 `MAX_DEPTH = 1000` 时抛 `IllegalStateException`；该阈值只防栈溢出，正常业务图不触及。

`visit` 在容器分发之后、`walk` 之前按运行时类查 `DESCENDABLE`：基本类型及 `java.` / `javax.` / `jakarta.` 命名空间的类型直接返回，不进入去重、`instanceof Translatable` 判定与字段计划查询。该判定与 `buildPlan` 开头共用，按类用 `ClassValue` 缓存。数组元素沿维度下钻到叶子后，若为基本类型或 JDK final 非容器类型则整支跳过，其余逐个 `Array.get` 解包。

## 3. 深度字段计划

`TransObjectWalker.PLANS` 是 `ClassValue<FieldTraversalPlan>`，键为对象的运行时类。首次处理某个类时构建计划：

1. `DESCENDABLE` 排除基本类型以及类名以 `java.`、`javax.`、`jakarta.` 开头的类型；这些类型返回 `NO_EDGES`。
2. `FieldAccessors.of(type)` 获取字段访问器；结果为空时返回 `NO_EDGES`。
3. `instanceFields` 从当前类向父类收集字段，直到 `Object`，跳过 `static` 和合成字段。
4. 对每个字段调用 `getterIndexOfName`；索引小于 0 时抛出 `IllegalStateException`，否则收集为 `edgeIndexes`。
5. `walk` 按 `edgeIndexes` 调用 `accessors.get`，把每个字段值交给 `visit`。

计划只决定需要穿透哪些字段，不读取 `TransRegistry`，也不判断字段最终能否到达翻译对象。

## 4. 执行器构建与缓存

```mermaid
flowchart TD
    Get["TransExecutor.get(type)"] --> Cache{"CACHE 已有该类型?"}
    Cache -->|"是"| ReturnExecutor["返回缓存的执行器"]
    Cache -->|"否"| Build["build(type)"]
    Build --> Metas["TransRegistry.get(type)"]
    Metas --> Empty{"metas.isEmpty()?"}
    Empty -->|"是"| EmptyExecutor["accessors = null<br/>actions = 空数组"]
    Empty -->|"否"| Accessors["FieldAccessors.of(type)"]
    Accessors --> HolderEmpty{"holder.isEmpty()?"}
    HolderEmpty -->|"是"| Fail1["抛出 IllegalStateException"]
    HolderEmpty -->|"否"| Each["遍历 metas.values()"]
    Each --> Origin["getterIndexOfName(originName)"]
    Origin --> OriginCheck{"originIndex < 0?"}
    OriginCheck -->|"是"| Fail2["抛出 IllegalStateException"]
    OriginCheck -->|"否"| Target["setterIndexOfName(targetName)"]
    Target --> TargetCheck{"targetIndex < 0?"}
    TargetCheck -->|"是"| Fail3["抛出 IllegalStateException"]
    TargetCheck -->|"否"| Action["创建 TransAction<br/>originIndex + targetIndex + meta"]
    Action --> More{"还有 meta?"}
    More -->|"是"| Each
    More -->|"否"| NewExecutor["创建 TransExecutor"]
    EmptyExecutor --> Cached["写入 ClassValue 并返回"]
    NewExecutor --> Cached
```

`TransExecutor.CACHE` 按 `Translatable` 的实际类型缓存执行器。没有元数据的类型也会得到空动作执行器，调用时只进行一次空循环。

动作顺序来自注册表 Map 的值遍历，不保证按字段声明顺序排列。执行器及其动作数组构建后不再读取注册表；缓存不失效，因此某类型首次构建后新增的 `TransMeta` 不会进入已有执行器。

## 5. 单个翻译动作

```mermaid
flowchart TD
    Apply["TransAction.apply(accessors, instance)"] --> Resolver["取得 meta.resolver()"]
    Resolver --> Policy{"meta.policy()"}

    Policy -->|"FORWARD"| ORead["读取 originIndex"]
    ORead --> ONull{"code == null?"}
    ONull -->|"是"| Skip["跳过：不解析、不写入"]
    ONull -->|"否"| Resolve["resolver.resolveOne(code)"]
    Resolve --> TWrite["将返回值写入 targetIndex<br/>返回 null 时写入 null"]

    Policy -->|"REVERSE"| TRead["读取 targetIndex"]
    TRead --> TNull{"value == null?"}
    TNull -->|"是"| Skip
    TNull -->|"否"| Reverse["resolver.reverseResolveOne(value)"]
    Reverse --> OWrite["将返回值写入 originIndex<br/>返回 null 时写入 null"]
```

执行期直接使用 `TransMeta` 中持有的解析器实例，不再按声明中的 resolver 类型查询解析器缓存，也不按字段名查询索引。

解析器调用有两种后续路径：

- 实现类直接覆盖 `resolveOne` / `reverseResolveOne` 时，调用其具体实现。
- 使用接口默认方法时，`resolveOne` 以单元素集合调用 `resolveAll`，`reverseResolveOne` 以单元素集合调用 `reverseResolveAll`；未支持反向解析的实现会沿默认方法抛出 `UnsupportedOperationException`。

字典解析的底层是 `DictResolver`：`resolveAll` 按键索引取枚举值，`reverseResolveAll` 按值索引取枚举键。`TransMeta` 直接持有该实例时，默认单条方法经 `resolveOne` / `reverseResolveOne` 进入对应批量方法。若持有的是 `Dict` 枚举常量，则枚举覆盖的批量方法先经 `Dict.resolver()` 和 `TransResolver.of(enumClass)` 从 `TransResolverCache` 取得 `DictResolver`。自定义解析器是否经过 `TransResolverCache` 取决于其自身实现，不是 `TransAction` 的统一行为。

## 6. 缓存、异常与中断

| 状态 | 归属与生命周期 |
| :--- | :--- |
| 类型元数据 | `TransRegistry.transMetaCache`，按业务类型保存 `TransMeta` Map，注册时写入 |
| 执行器 | `TransExecutor.CACHE`，按运行时类型保存，首次 `get` 时构建，不失效 |
| 字段穿透计划 | `TransObjectWalker.PLANS`，按运行时类保存，首次处理该类时构建，不失效 |
| 可穿透判定 | `TransObjectWalker.DESCENDABLE`，按运行时类保存，首次判定后不变 |
| 实例去重集合 | `TransObjectWalker.VISITED_POOL` 按线程持有，每次深度调用借还并 clear，嵌套调用各取一个 |
| 数组元素判定 | `TransObjectWalker.OPAQUE_ARRAY_COMPONENTS`，按数组运行时类缓存，首次判定后不变 |
| 解析器实例 | `TransResolverCache` 按解析器类型保存；字典解析路径会读取，普通动作不直接读取 |

调用链不捕获解析器或字段访问异常。异常会中断当前动作序列或深度遍历；已经完成的字段写入不会回滚。执行器构建时找不到 origin 的 getter 或 target 的 setter，以及遍历计划构建时找不到字段 getter，都会抛出 `IllegalStateException`。
