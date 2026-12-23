# 翻译执行路径

本文按当前源码说明 `TransKit` 从入口到字段读写、解析器调用的执行过程。`@NutTrans` 的拦截和参数选择由上层模块负责，本文从 `TransKit` 开始。

## 1. 调用链

```text
TransKit.apply(instance)
└─ 包装为单元素集合 → TransKit.applyAll(collection)

TransKit.apply(instance) / applyAll(collection)
└─ new TranslationTask(collection).run()

TransKit.applyDeep(root)
└─ ObjectWalker.apply(root)            ← 只发现，不分组、不聚键
   └─ visit / walk 递归遍历运行时对象图
      ├─ 遇到 Translatable：加入返回列表，不执行翻译
      └─ 按节点元数据 NODES 读取实例字段，继续 visit
   └─ 返回 List<Translatable> → new TranslationTask(list).run()

TranslationTask.run(collection)
├─ 分组：按实例声明分组，复用 Executor.get(type) 构建期按解析器分好的动作，每组持有条目、聚合键与结果表
├─ 阶段1 聚键：Action.readKey(instance) 返回本动作的输入键（空输入返回 null）
│  ├─ 调用方判空后按解析器、按方向并入 Set<键>（方向分表）
│  └─ 键集合解析后即释放
├─ 阶段2 批量解析并建表：每个解析器正向一次 resolveAll、反向一次 reverseResolveAll，结果非空才建任务内私有的正/反结果表
└─ 阶段3 只读回填：Action.apply(instance, tableOfDirection)
   ├─ 每动作重读输入字段查调用方传入的结果表；无结果表的方向整组跳过
   ├─ 正向：origin → 表取值 → 写 target
   └─ 反向：target → 表取值 → 写 origin

首次遍历到某类型时 Executor.get(type) 触发 build(type)，分组、聚键与回填共用这份计划：
├─ TransDeclarationRegistry.get(type)：首次调用用 ReflectUtil.getFields 扫描 @TransBind 并缓存 Optional；empty 表示无声明
├─ empty → actions = 空表，不生成 FieldAccessors
└─ present → FieldAccessors 解析读/写索引并封装为 FieldBinding（含 bytebean 读写与写字段名），读恒取 getter 索引、写恒取 setter 索引（MutableValue 容器写取 getter 索引后经 set() 原地更新）；按声明的类解析解析器实例作为分组键、按方向把 Action 分入正/反两组，构建按解析器分组的动作表并缓存
```

| 组件 | 执行职责 |
| :--- | :--- |
| `TransKit` | 对外只暴露 `apply` / `applyAll` / `applyDeep` 三个入口：判空、单对象包装、把发现列表或给定集合交给一次 `TranslationTask`，不持有缓存与任务状态 |
| `TranslationTask` | 一次任务一个实例：按解析器分组并复用执行器构建好的动作表，按构建期编码的方向把聚键集合与结果表交给 `Action` 消费；驱动 `Action.readKey` 聚键、批量解析建任务内私有的正/反结果表（空结果不建表）与 `Action.apply` 回填，自持任务内聚合表 |
| `ObjectWalker` | 唯一入口输入 root：解包容器（同一容器只解包一次，容器自身实现 `Translatable` 时一并收集）、遍历实例字段、去重，返回 `Translatable` 列表，不分组、不执行翻译、不聚键 |
| `Executor` | 按运行时类型缓存按解析器身份分组、组内按方向分开的 `Action` 表，供 `TranslationTask` 取用；不参与任务编排 |
| `FieldBinding` | 字段绑定：封装 bytebean 字段读写——该类型的 `FieldAccessors`、单条声明的输入 getter 索引、输出 setter 或容器 getter 索引与写字段名；`MutableValue` 字段经 `get()`/`set()` 读写内值（容器为 null 时跳过）；`read` 供聚键使用，`write` 带字段名异常；不持有解析器、不认识方向 |
| `Action` | 只持有 `FieldBinding`，纯编排：`readKey` 读出本动作的输入并返回（空输入返回 null），`apply` 读输入字段查结果表后写回，不缓存输入键；不持有解析器、不认识方向、不碰 bytebean 细节、不解析、不登记、不分组、不判方向、不修改调用方集合 |
| `TransDeclarationRegistry` | 类级声明扫描与缓存：首次 `get` 用 ByteBean `ReflectUtil.getFields` 扫描 `@TransBind`（子类在前，同名字段取子类），有声明缓存不可变 Map，无声明缓存 `Optional.empty()`；同一目标字段多条声明即抛 |
| `TransDeclaration` | 提供字段名、解析器类型、`forward` 方向（true 正向 / false 反向）、有效值类型（`MutableValue<T>` 取 `T`）与容器标记 |

## 2. 总体流程

```mermaid
flowchart TD
    Start(["调用方"]) --> Kit{"TransKit 入口"}

    Kit -->|"apply(instance)"| A0{"instance == null?"}
    A0 -->|"是"| End0(["直接返回"])
    A0 -->|"否"| Wrap["包装为单元素集合"]
    Wrap --> Group

    Kit -->|"applyAll(collection)"| L0{"集合 == null 或空?"}
    L0 -->|"是"| End0
    L0 -->|"否"| Group["分组：TranslationTask 按实例声明<br/>把实例登记到每个解析器（身份去重）<br/>跳过 null 元素与无声明实例"]
    Group --> Collect

    Kit -->|"applyDeep(root)"| D0{"root == null?"}
    D0 -->|"是"| End0
    D0 -->|"否"| DApply["ObjectWalker.apply(root) 返回可翻译对象列表<br/>由 TranslationTask.group 分组"]
    DApply --> Visit["visit(root, 0)<br/>depth > 1000 抛 IllegalStateException"]

    Visit --> VNull{"value == null?"}
    VNull -->|"是"| VReturn["结束当前分支"]
    VNull -->|"否"| VKind{"NODES.get(运行时类) 的类别"}
    VKind -->|"数组"| VArray["元素类型不可承载翻译声明时该类记为标量<br/>否则身份去重后按 (Object[]) 下标逐个取元素"]
    VKind -->|"Map"| VMap["自身是 Translatable 时先收集自身<br/>再遍历 map.values()"]
    VKind -->|"Iterable"| VIterable["自身是 Translatable 时先收集自身<br/>再逐个取元素"]
    VKind -->|"Optional"| VOptional["有值时取出"]
    VArray --> Visit
    VMap --> Visit
    VIterable --> Visit
    VOptional --> Visit

    VKind -->|"标量（未登记非容器类型）"| Skip["直接返回"]
    VKind -->|"OBJECT（Translatable 或已登记可钻）"| Walk["walk(instance, node, depth)"]
    Walk --> DTrans{"节点可翻译?"}
    DTrans -->|"是"| Seen{"首次写入身份集合?"}
    Seen -->|"false"| VReturn
    Seen -->|"true"| DFound["加入 found，不分组、不执行"]
    DFound --> DPlan
    DTrans -->|"否"| DEdges{"edges 为空?"}
    DEdges -->|"是"| VReturn
    DEdges -->|"否"| Seen2{"首次写入身份集合?"}
    Seen2 -->|"false"| VReturn
    Seen2 -->|"true"| DPlan["按节点 edges 读取字段值"]
    DPlan --> DNext{"还有未处理字段?"}
    DNext -->|"是"| DRead["按 edgeIndex 读取字段值"]
    DRead --> Visit
    DNext -->|"否"| DCollected["发现列表完成"]
    DCollected --> Group

    Collect["阶段1：对每个解析器组，Action.readKey(instance)<br/>只处理该解析器的动作，返回本动作的输入键<br/>调用方判空后按方向并入聚合表"]
    Collect --> Load["阶段2：批量解析<br/>每个 resolver 正向一次 resolveAll、反向一次 reverseResolveAll<br/>结果非空才建成任务内私有的正/反结果表"]
    Load --> Backfill["阶段3：只读回填<br/>对每个解析器组逐实例，Action.apply 重读输入字段查表<br/>无结果表的方向整组跳过，命中才写"]
    Backfill --> LEnd(["apply 返回"])
```

`apply(Translatable)` 不读取嵌套字段。`applyDeep` 先收集列表，再由 `TranslationTask.group` 按声明分组；`applyAll` 对给定实例直接分组，两者产出同构的「解析器 → 可翻译对象列表」表，随后走同一执行链：按组聚键、批量解析、按组回填。发现阶段对非容器对象先去重；首次访问时若对象实现 `Translatable`，加入返回列表，不分组、不执行翻译、不聚键；分组后同一实例涉及多个解析器时分别进入各组，各组只处理自己解析器的动作。容器只负责拆值，不进入 `walk`：`Map` / `Iterable` 自身实现 `Translatable`（仅业务自定义实现可能，数组与 `Optional` 语义上不可能）时先收集自身再解包，其自身字段不参与下钻。

去重集合在每次 `walker.apply` 内独立创建，不跨调用复用；`walk` 与容器分支都按对象身份去重（含数组、Map、Iterable），不使用业务对象的 `equals` / `hashCode`：直接对 `IdentityHashMap` 写入占位常量，返回非 null 即已访问（比 `Set` 包装层少一次不可内联的调用）。容器在拆值前写入身份集合，同一容器被多处引用时只解包一次，自引用容器第二次进入即返回。不可翻译且无出边的对象不进集合：既收集不到也没有出边，重复访问无副作用，省掉一次身份写入。`visit` 按递归深度计数，超过 `MAX_DEPTH = 1000` 时抛 `IllegalStateException`；该阈值只防栈溢出，正常业务图不触及。

`visit` 按运行时类查 `NODES` 一次得到节点元数据（分发类别 + 是否 `Translatable` + 字段穿透计划），不再逐值做接口 `instanceof`：标量直接返回，不进入去重与字段下钻；可翻译判定随之变成一次字段读取。节点类别为 OBJECT 的前提是运行时类可钻——即 `Translatable` 实现类，或经 `TransTraversal` 登记的类型 / 包前缀；未登记的非容器类型判为标量。数组元素沿维度下钻到叶子后，若为基本类型或 JDK 命名模块中的 final 非容器类型，该数组类整体记为标量，其余逐个 `Array.get` 解包。字段计划同样跳过声明类型可证明不可承载的字段（基本类型、JDK 模块 final 非容器类型）与声明类位于 JDK 命名模块的字段，`Object`、接口与非 final 的业务字段照常穿透。

遍历列表按 DFS 先序排列，同一实例只出现一次；`TranslationTask.group` 再按声明把每个实例登记到各解析器，同一实例在每个解析器名下只出现一次。`applyAll(collection)` 与 `applyDeep` 共用同一套上下文构造与回填：元素为 null 时跳过，同一元素重复出现时会重复登记与回填。分组时按实例类型查一次执行器，复用其构建期按解析器分好的动作表，聚键与回填复用同一任务条目。

## 3. 节点元数据

`ObjectWalker.NODES` 是 `ClassValue<Node>`，键为对象的运行时类。首次处理某个类时构建元数据：

1. 数组类型的元素沿维度下钻到叶子；不可承载（`isOpaque`）时直接记为标量类别。
2. `Map` / `Iterable` / `Optional` 按接口可赋值性记为对应容器类别。
3. 非可钻类型记为标量类别：可钻 = `Translatable` 实现类 ∪ `DescendableCache` 登记的运行时类 ∪ 登记包前缀下的类；四类容器已在第 2 步单独归类，不参与可钻判定。
4. 可钻类型由 `instanceFields` 沿继承链收集实例字段；ByteBean `ReflectUtil` 收集时已尝试开放访问，保留的字段直接作为 `edges`——遍历不生成字节码访问器，访问器只由 `Executor` 在构建执行计划时生成。
5. 跳过 `static` 和合成字段；声明类位于 JDK 命名模块的字段（如 `Throwable.backtrace`，模块规则下不可读且承载不了翻译声明）与声明类型可证明不可承载的字段（基本类型、JDK 模块 final 非容器类型）一并跳过。
6. 字段读取失败时由遍历器抛出 `IllegalStateException`，不静默跳过。
7. `Translatable.class.isAssignableFrom(type)` 记为 `translatable`，`walk` 据此分流，不再逐值 `instanceof`。

`walk` 按 `edges` 调用 `Field.get` 读取字段值，把每个值交给 `visit`；访问检查已在构建期完成。元数据只决定分发与需要穿透哪些字段，不读取 `TransDeclarationRegistry`，也不判断字段最终能否到达翻译对象。

## 4. 执行器构建与缓存

```mermaid
flowchart TD
    Get["Executor.get(type)"] --> Cache{"CACHE 已有该类型?"}
    Cache -->|"是"| ReturnExecutor["返回缓存的执行器"]
    Cache -->|"否"| Build["build(type)"]
    Build --> Metas["TransDeclarationRegistry.get(type)<br/>首次扫描并缓存 Optional"]
    Metas --> Empty{"present?"}
    Empty -->|"否"| EmptyExecutor["actions = 空表<br/>不生成 FieldAccessors"]
    Empty -->|"是"| Accessors["FieldAccessors.of(type)"]
    Accessors --> HolderEmpty{"holder.isEmpty()?"}
    HolderEmpty -->|"是"| Fail1["抛出 IllegalStateException"]
    HolderEmpty -->|"否"| Each["遍历 metas.get().values()"]
    Each --> Direction["按 forward 定读字段与写字段<br/>正向读 origin 写 target、反向读 target 写 origin"]
    Direction --> ReadIdx["读索引 = getterIndexOfName(读字段)"]
    ReadIdx --> ReadCheck{"readIndex < 0?"}
    ReadCheck -->|"是"| Fail2["抛出 IllegalStateException<br/>读字段不可读"]
    ReadCheck -->|"否"| WriteIdx["写索引 = setterIndexOfName(写字段)"]
    WriteIdx --> WriteCheck{"writeIndex < 0?"}
    WriteCheck -->|"是"| Fail3["抛出 IllegalStateException<br/>写字段不可写"]
    WriteCheck -->|"否"| Same{"readIndex == writeIndex?"}
    Same -->|"是"| Fail4["抛出 IllegalStateException<br/>origin 与 target 是同一字段"]
    Same -->|"否"| Unique{"写索引已登记?"}
    Unique -->|"是"| Fail5["抛出 IllegalStateException<br/>同一字段被多条声明写入"]
    Unique -->|"否"| Register["登记读索引 reads.add(readIndex)"]
    Register --> Action["创建 FieldBinding(accessors, readIndex, writeIndex, writeName) → Action<br/>按 meta.resolver 类取解析器实例，作为动作分组键"]
    Action --> More{"还有 meta?"}
    More -->|"是"| Each
    More -->|"否"| Cross{"写索引与另一条声明的读索引重合?"}
    Cross -->|"是"| Fail6["抛出 IllegalStateException<br/>写入字段被另一条声明读取，结果依赖动作顺序"]
    Cross -->|"否"| TypeCheck{"origin 类型可赋值 K 且 target 类型可赋值 V?"}
    TypeCheck -->|"否"| Fail7["抛出 IllegalStateException<br/>字段类型与解析器 K/V 不兼容"]
    TypeCheck -->|"是"| NewExecutor["创建 Executor"]
    EmptyExecutor --> Cached["写入 ClassValue 并返回"]
    NewExecutor --> Cached
```

`Executor.CACHE` 按 `Translatable` 的实际类型缓存执行器。`TransDeclarationRegistry.get` 返回 `Optional.empty()` 时直接得到空动作执行器，不生成字段访问器。

动作顺序来自注册表 Map 的值遍历，不保证按字段声明顺序排列；同组内的动作保持该顺序。读索引恒取读字段的 getter 索引、写索引恒取写字段的 setter 索引，各自只按 bytebean 的 get/set 场景负责，不混用；`MutableValue<T>` 容器字段例外：写索引取容器字段的 getter 索引（允许 final 字段），执行期经 `set()` 原地更新而不替换字段引用。索引为 -1 即该场景不可用，直接据此判不可读/不可写，不另加校验层。构建期校验全部集中在此、执行期不重复判断：读字段与写字段不得是同一槽位；写索引不得重复，也不得与另一条声明的读索引重合；写字段必须可写；origin 有效值类型必须可赋值给解析器 `keyType()`，target 有效值类型必须可赋值给解析器 `valueType()`（`MutableValue<T>` 取 `T`，`T` 或解析器 K/V 未具体化时按 `Object` 处理，任意类型放行）。违反任一项均抛 `IllegalStateException`。执行器及其按解析器分组的动作表构建后不再读取注册表；缓存不失效，因此某类型首次使用后的注解变化不会进入已有执行器。

## 5. 单个翻译动作

方向在构建期编码进动作分组，执行期由生产方 `TranslationTask` 路由：`Action` 不持有解析器、不认识方向、不分组，只做返回键与查表写入。收集阶段对每个解析器组按正/反两组分别推进，正向动作读码值返回键、反向动作读译文返回键，由 `TranslationTask` 按方向合并进 codes/values；`TranslationTask` 对每个解析器各批量解析一次，结果非空才建成任务内私有的正/反结果表；回填阶段正向动作收正向表、反向动作收反向表，`Action.apply` 重读输入字段查表并写回，不缓存输入键。构建期读写交叉校验保证回填写入不影响任何输入字段，且聚键与回填之间无实例写入，因此重读值与聚键值一致。聚键不接触结果表，生产方与消费方只通过这两张表传递信息。

```mermaid
flowchart TD
    Collect["对每个解析器组的每个实例：<br/>Action.readKey(instance) 返回本动作的输入键"] --> Split["按构建期方向分组取动作"]
    Split -->|"正向"| CRead["按 readIndex 读码值（origin）"]
    Split -->|"反向"| TRead0["按 readIndex 读译文（target）"]
    CRead --> CNull{"code == null?"}
    TRead0 --> VNull{"value == null?"}
    CNull -->|"是"| CEmpty["返回 null，不改缓存槽"]
    VNull -->|"是"| CEmpty
    CNull -->|"否"| Register["并入 codes"]
    VNull -->|"否"| RegisterRev["并入 values"]
    Register --> Load["TranslationTask 对每个 resolver 分方向批量解析<br/>结果非空才建成任务内私有的正/反结果表"]
    RegisterRev --> Load

    Apply["对每个解析器组的每个实例：<br/>Action.apply(instance, table)"] --> ASplit["按构建期方向分组取动作与表<br/>无结果表的方向整组跳过"]
    ASplit -->|"正向"| Lookup["按 readIndex 重读 origin 查正向表<br/>键为 null 或未命中不写入"]
    Lookup --> TWrite["按 writeIndex 写 target<br/>未命中不写入，保留原值"]

    ASplit -->|"反向"| Reverse["按 readIndex 重读 target 查反向表<br/>键为 null 或未命中不写入"]
    Reverse --> OWrite["按 writeIndex 写 origin<br/>未命中不写入，保留原值"]
```

批量解析在 `TranslationTask` 的 `batchResolve` 方法内完成：对每个解析器正向调用一次 `resolveAll`、反向调用一次 `reverseResolveAll`，结果非空才按解析器实例身份存进任务内私有的 `forwardTable` / `reverseTable`，聚合键集合解析后即释放。命名空间按实例身份区分，不用 `equals` 合并；同一枚举的不同 `Dict` 常量各占一组。结果表只在类型上依赖 `TransResolver`（作为命名空间），不调用其方法、也不认识方向。两张表随填充完成即进入只读使用，回填阶段无法再改动结果。

两个方向的解析输入都来自任务内的工作集，回填期不访问解析器：正向查正向表，反向查反向表。未实现 `reverseResolveAll` 的解析器在批量反向解析时抛 `UnsupportedOperationException`，因早于任何写入，不会留下部分写入。

`MutableValue<T>` 容器由 `FieldBinding` 透明处理：`read` 取容器 `get()`、`write` 调容器 `set()`，容器为 null 时跳过；`Action` 与 `TranslationTask` 不感知容器，读写交叉与类型兼容校验照常在构建期执行。

字典解析的底层是 `DictResolver`：`resolveAll` 按键索引取枚举值，`reverseResolveAll` 按值索引取枚举键。`TransDeclaration` 与 `@TransBind` 一样持有解析器类，构建期统一由 `TransResolver.get(类)` 取实例：字典枚举按枚举类建索引并注册，自定义解析器取已注册实例。同一解析器因此只有一个实例参与执行，不会因声明来源不同而分裂成多组。

## 6. 缓存、异常与中断

| 状态 | 归属与生命周期 |
| :--- | :--- |
| 类型元数据 | `TransDeclarationRegistry.CACHE`，按业务类型保存 `Optional<Map<String, TransDeclaration>>`；首次 `get` 扫描注解写入，有声明为不可变 Map，无声明为 `Optional.empty()`，之后不失效 |
| 执行器 | `Executor.CACHE`，按运行时类型保存按解析器身份分组、组内按方向分开的动作表（字段访问器封装在 `Action` 的 `FieldBinding` 中），首次 `get` 时构建，不失效；分组时按实例类型取用，聚键与回填复用任务条目 |
| 节点元数据 | `ObjectWalker.NODES`，按运行时类保存（分发类别、是否可翻译、字段穿透计划），首次处理该类时构建，不失效 |
| 实例去重集合 | `ObjectWalker.apply` 内每次调用独立创建，对象与容器共用，调用结束随栈回收，不跨调用复用 |
| 任务结果表与聚合键集合 | `TranslationTask` 任务内私有：聚键阶段按方向累积键集合，解析后即释放；先对每个解析器分方向各批量解析一次，结果非空才建表，填充完成即只读使用；随任务结束由栈回收，不清理解析器返回的表；解析器接口不接收它。无待解析键或解析结果全空时不建表、对应方向不回填 |
| 解析器实例 | `TransResolverCache` 按解析器类型保存；字典解析路径会读取，普通动作不直接读取 |

调用链不捕获解析器或字段访问异常。两个方向的批量解析都在回填之前完成，解析异常导致本次任务零写入；回填按解析器组逐实例推进，字段访问或写入异常会中断当前任务，已经完成的写入不回滚，本次任务剩余动作与对象不再执行。执行器构建时读字段的 getter 索引或写字段的 setter 索引为 -1（字段不可读/不可写），以及遍历期字段读取失败，都会抛出 `IllegalStateException`。
