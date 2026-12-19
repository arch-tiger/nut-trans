# 翻译执行路径

本文按当前源码说明 `TransKit` 从入口到字段读写、解析器调用的执行过程。`@Trans` 的拦截和参数选择由上层模块负责，本文从 `TransKit` 开始。

## 1. 调用链

```text
TransKit.apply(instance)
└─ 包装为单元素集合 → TransKit.apply(collection)

TransKit.apply(collection)
└─ 阶段1 收集：TransExecutor.collect(collection) 产出码值 Map<resolver, Set<code>>
   │  └─ collect 跳过 null 元素，按类型取执行计划读 FORWARD 字段的 origin
   ├─ 阶段2 TransContext.of(collected) 创建上下文      ← 一次任务一个上下文，返回即密封
   │  ├─ load 把码值并入待解析键
   │  └─ resolve 遍历命名空间，每个 resolver 一次 resolveAll
   │     → putAll 写入任务快照（load/resolve/putAll/keysOf 均私有）
   └─ 阶段3 只读回填：逐个 TransExecutor.get(type).apply(instance, context)
      └─ TransAction.apply(accessors, instance, context)
         ├─ FORWARD：读 origin → context.get(resolver, code) → 写 target
         └─ REVERSE：读 target → resolver.reverseResolveOne(value) → 写 origin

首次遍历到某类型时 TransExecutor.get(type) 触发 build(type)，收集与回填共用这份计划：
├─ TransRegistry.get(type)
└─ FieldAccessors 解析 origin / target 字段索引，构建 TransAction 数组并缓存

TransKit.applyDeep(root)
└─ TransObjectWalker.instance().apply(root)         ← 只收集，不翻译
   └─ visit / walk 递归遍历运行时对象图
      ├─ 遇到 Translatable：加入返回列表，不执行
      └─ 按 FieldTraversalPlan 读取实例字段，继续 visit
   └─ 返回 List<Translatable> → TransKit.apply(collection)
```

| 组件 | 执行职责 |
| :--- | :--- |
| `TransKit` | 单对象包装为集合，判空、建上下文、编排三步（收集 → 上下文构造 → 回填），不持有缓存 |
| `TransContext` | 命名空间键值缓存；构造时装入码值，并把命名空间当 `TransResolver` 批量解析写快照，返回即密封；认识解析器、不认识策略；公开面只有 `of`/`contextId`/`get`/`close` |
| `TransObjectWalker` | 解包容器、遍历实例字段、去重，返回 `Translatable` 列表，不执行翻译 |
| `TransExecutor` | 按运行时类型缓存一组 `TransAction`，收集阶段产出 FORWARD 码值数据（不接触上下文），回填阶段执行动作 |
| `TransAction` | 只做快照回填：FORWARD 按索引从快照取值写字段，REVERSE 逐条反查；不收集、不登记 |
| `TransRegistry` | 提供类型已注册的 `TransMeta`，执行器构建时读取 |
| `TransMeta` | 提供字段名、解析器实例和 `FORWARD` / `REVERSE` 策略 |

## 2. 总体流程

```mermaid
flowchart TD
    Start(["调用方"]) --> Kit{"TransKit 入口"}

    Kit -->|"apply(instance)"| A0{"instance == null?"}
    A0 -->|"是"| End0(["直接返回"])
    A0 -->|"否"| Wrap["包装为单元素集合"]
    Wrap --> Ctx

    Kit -->|"apply(collection)"| L0{"集合 == null 或空?"}
    L0 -->|"是"| End0
    L0 -->|"否"| Collect["阶段1：TransExecutor.collect(collection)<br/>复用执行计划、跳过 null<br/>FORWARD 读 origin 产出码值 Map"]
    Collect --> Load["阶段2：TransContext.of(collected)<br/>创建上下文、装入码值<br/>每个 resolver 一次 resolveAll 写快照<br/>返回即密封，只读"]
    Load --> Backfill["阶段3：只读回填，逐个 executor.apply(instance, context)<br/>跳过 null；FORWARD 查快照回填；REVERSE 逐条反查"]
    Backfill --> LEnd(["apply 返回"])

    Kit -->|"applyDeep(root)"| D0{"root == null?"}
    D0 -->|"是"| End0
    D0 -->|"否"| DApply["TransObjectWalker.apply(root) 返回列表"]
    DApply --> Visit["visit(root, visited, found, 0)<br/>depth > 1000 抛 IllegalStateException"]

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
    VKind -->|"其他对象"| Walk["walk(instance, visited, found, depth)"]
    Walk --> Seen{"visited.add(instance)"}
    Seen -->|"false"| VReturn
    Seen -->|"true"| IsTrans{"instance instanceof Translatable?"}
    IsTrans -->|"是"| Collect["加入 found 列表，不执行"]
    Collect --> DPlan
    IsTrans -->|"否"| DPlan["获取运行时类的 FieldTraversalPlan"]
    DPlan --> DNext{"还有未处理字段?"}
    DNext -->|"是"| DRead["按 edgeIndex 读取字段值"]
    DRead --> Visit
    DNext -->|"否"| VReturn
    VReturn --> Done["收集完成，返回 found → apply(collection)"]
```

`apply(Translatable)` 不读取嵌套字段。`applyDeep` 对每个非容器对象先去重；首次访问时，若对象实现 `Translatable`，只加入返回列表，不执行翻译；收集完成后统一按列表顺序批量执行。容器只负责拆值，不进入 `walk`，也不会因容器自身实现 `Translatable` 而被收集。

去重集合在每次 `walker.apply` 内独立创建，不跨调用复用；`walk` 按对象身份去重，不使用业务对象的 `equals` / `hashCode`。容器在拆值前不写入该集合。`visit` 按递归深度计数，超过 `MAX_DEPTH = 1000` 时抛 `IllegalStateException`；该阈值只防栈溢出，正常业务图不触及。

`visit` 在容器分发之后、`walk` 之前按运行时类查 `DESCENDABLE`：基本类型及 `java.` / `javax.` / `jakarta.` 命名空间的类型直接返回，不进入去重、`instanceof Translatable` 判定与字段计划查询。该判定与 `buildPlan` 开头共用，按类用 `ClassValue` 缓存。数组元素沿维度下钻到叶子后，若为基本类型或 JDK final 非容器类型则整支跳过，其余逐个 `Array.get` 解包。

收集列表按 DFS 先序排列，同一实例只出现一次；`TransKit.apply(collection)` 按该顺序分三阶段处理，元素为 null 时跳过，同一元素重复出现会重复收集与回填。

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

收集由 `TransExecutor.collect` 产出数据，`TransContext.of(collected)` 在创建上下文时装入并完成批量解析，`TransAction` 只做结果写入。collect 不接触上下文，生产方与消费方只通过上下文传递信息。

```mermaid
flowchart TD
    Collect["TransExecutor.collect(collection)"] --> Inst["遍历集合，跳过 null 元素"]
    Inst --> Each["按类型取执行计划，遍历 FORWARD 动作"]
    Each --> CRead["按 originIndex 读码值"]
    CRead --> CNull{"code == null?"}
    CNull -->|"是"| CSkip["跳过登记"]
    CNull -->|"否"| Register["并入 Map&lt;resolver, Set&lt;code&gt;&gt;"]
    Register --> Load["TransKit 调 TransContext.of(collected)<br/>创建、装入并批量解析"]

    Apply["TransAction.apply(accessors, instance, context)"] --> APolicy{"meta.policy()"}
    APolicy -->|"FORWARD"| ORead["读取 originIndex"]
    ORead --> ONull{"code == null?"}
    ONull -->|"是"| Skip["跳过：不查表、不写入"]
    ONull -->|"否"| Lookup["context.get(resolver, code)"]
    Lookup --> TWrite["将快照值写入 targetIndex<br/>未命中写入 null"]

    APolicy -->|"REVERSE"| TRead["读取 targetIndex"]
    TRead --> TNull{"value == null?"}
    TNull -->|"是"| Skip
    TNull -->|"否"| Reverse["resolver.reverseResolveOne(value)"]
    Reverse --> OWrite["将返回值写入 originIndex<br/>返回 null 时写入 null"]
```

批量解析在 `TransContext.of(collected)` 内完成：命名空间即解析器实例，构造时对每个命名空间调用一次 `resolveAll`，结果 Map 写回该命名空间的快照。命名空间按实例身份区分，不用 `equals` 合并；同一枚举的不同 `Dict` 常量各占一组。上下文因此认识 `TransResolver`（根包依赖 `resolver` 包），但不认识策略。`of` 返回后上下文密封：装载、解析与内部集合全部私有，对外只剩取值与关闭，回填阶段无法再改动快照。

FORWARD 的解析输入来自任务快照，回填期不访问解析器；REVERSE 仍逐条调用 `reverseResolveOne`，其默认方法以单元素集合调用 `reverseResolveAll`，未支持反向解析的实现会抛 `UnsupportedOperationException`。

字典解析的底层是 `DictResolver`：`resolveAll` 按键索引取枚举值，`reverseResolveAll` 按值索引取枚举键。若 `TransMeta` 持有的是 `Dict` 枚举常量，批量方法先经 `Dict.resolver()` 和 `TransResolver.of(enumClass)` 从 `TransResolverCache` 取得 `DictResolver`。自定义解析器是否经过 `TransResolverCache` 取决于其自身实现，不是执行链的统一行为。

## 6. 缓存、异常与中断

| 状态 | 归属与生命周期 |
| :--- | :--- |
| 类型元数据 | `TransRegistry.transMetaCache`，按业务类型保存 `TransMeta` Map，注册时写入 |
| 执行器 | `TransExecutor.CACHE`，按运行时类型保存，首次 `get` 时构建，不失效 |
| 字段穿透计划 | `TransObjectWalker.PLANS`，按运行时类保存，首次处理该类时构建，不失效 |
| 可穿透判定 | `TransObjectWalker.DESCENDABLE`，按运行时类保存，首次判定后不变 |
| 实例去重集合 | `TransObjectWalker.apply` 内每次调用独立创建，调用结束随栈回收，不跨调用复用 |
| 执行上下文 | `TransContext.of(collected)` 在 `TransKit.apply(Collection)` 内、阶段1 收集之后创建，一次任务一个实例，构造时装入收集数据并完成批量解析，返回后只读；待解析码值与快照由 try-with-resources 的 `close()` 显式清空；解析器接口不接收它 |
| 数组元素判定 | `TransObjectWalker.OPAQUE_ARRAY_COMPONENTS`，按数组运行时类缓存，首次判定后不变 |
| 解析器实例 | `TransResolverCache` 按解析器类型保存；字典解析路径会读取，普通动作不直接读取 |

调用链不捕获解析器或字段访问异常。FORWARD 的批量解析在上下文构造时、任何字段写入之前完成，解析异常导致本次任务零写入；REVERSE 逐条回填的异常会中断当前序列，已经完成的写入不回滚。执行器构建时找不到 origin 的 getter 或 target 的 setter，以及遍历计划构建时找不到字段 getter，都会抛出 `IllegalStateException`。
