# `Dict` 枚举「启动期自动注册」可行性评估

> 范围：只做设计分析，未修改任何生产代码，未执行 git 写操作。
> 方法：静态阅读 `trans-base` 9 个源文件、`trans-core` 9 个源文件与 42 个测试、`README.md`、`AGENTS.md` 及 `docs/`（索引、设计规范、执行路径）。本机无 JDK / Maven（`java: command not found`），未做编译与运行验证；结论来自代码与契约文本。
> 本文是评审产物，不进入 `docs/` 文档体系，不改动 `README.md`。

## 0. 结论

1. **严格目标不可达**：JDK 17 没有「JVM 启动时初始化全部枚举」的钩子，库也无法在自身启动时枚举下游模块中的枚举。任何看起来像「启动期自动注册」的实现，都必须引入一个外部触发点（应用显式调用、`-javaagent`、启动期扫描），注册者始终不是 JVM。
2. **等价目标可达且推荐**：把注册时机从「枚举 `<clinit>` 末尾」挪到「首次取解析器」，使用方零调用、零侵入，对翻译结果没有任何可观察差异。改动集中在 `TransResolverCache.get` 的未命中分支，约 10 行。
3. **如坚持「启动即完成」**：可行路径是 APT 生成索引 + 装配层一次 `DictBootstrap.load()` 调用；在 module path 上还需逐模块补 `provides` 或逐模块读资源，且不覆盖依赖 jar 中的枚举。成本显著，仅当「必须在启动栈上暴露字典冲突」是明确需求时才值得。
4. **否决**：`-javaagent` 改写 `<clinit>`、运行期 classpath 扫描、把扫描塞进 `TransKit` 静态块。三者都以复杂度、启动副作用和类初始化毒化风险，换取并不存在的收益。

## 1. 现状核对（与任务描述的两处偏差）

| 项 | 任务描述 | 工作区实际 |
| :--- | :--- | :--- |
| `Dict#resolver` | 先查 `TransResolverCache.find`，未命中再懒注册 | 无 `find`，也无懒注册：[Dict.java](file:///workspace/nut-trans-svl1c163/trans-base/src/main/java/io/github/archtiger/nut/trans/base/Dict.java#L40-L43) 直接 `TransResolver.of(enumClass)`；未命中由 [TransResolverCache.get](file:///workspace/nut-trans-svl1c163/trans-base/src/main/java/io/github/archtiger/nut/trans/base/TransResolverCache.java#L26-L33) 抛 `IllegalStateException` |
| 测试护栏 | 42 个测试通过 | 42 个测试属实（7+7+2+7+7+12），但 `trans-core/src/test` 中**没有任何 `Dict` 引用**；`Dict`/`DictResolver` 位于 `trans-base`，该模块无 `src/test` |

两点后果：

- 「懒注册」不是现状，而是本评估的推荐方案；采纳即新增行为，而非回退已有行为。
- 自动注册的时序目前无测试覆盖，采纳时必须补用例（见 4.5）。

附带发现：`README.md` 第 51 行与 `docs/文档索引.md` 仍把 `Dict` 记在 `trans-core` 的 `.dict` 包、`DictResolver` 记在 `.internal`，实际两者都在 `trans-base` 根包且包内可见。文档已漂移，需要单独收敛（本文不动）。

## 2. 决定可行性的四个事实

1. **注册就是写一个格子**。`TransResolverCache` 是静态 `ClassValue<AtomicReference<...>>`，键是类，没有「全部键」视图，因此「启动期集中注册」在数据结构上就没有落点。
2. **枚举 `<clinit>` 时序是硬约束**。常量构造期间 `$VALUES` 未赋值：`getEnumConstants()` 返回 null、`values()` 抛 NPE；`DictResolver` 构造遍历常量即 NPE。异常发生在 `<clinit>` 内会被包装为 `ExceptionInInitializerError`，按 JVMS 5.5 该类在此加载器内**永久不可用**（再次访问抛 `NoClassDefFoundError`）。所以注册动作只能由外部线程在 `<clinit>` 完成之后触发——这正是现状要求「静态块末尾」的原因，也是所有激进方案必须绕开的坑。
3. **JPMS 封住了扫描路线**。`trans-base` 零依赖、单包导出。classpath 扫描在命名模块下不成立；命名模块忽略 `META-INF/services`，只认 `module-info` 的 `provides`；APT 不能生成或修改 `module-info`。任何「索引 + 引导」方案在 module path 上都要人工补配置，与「零侵入」直接冲突。
4. **类加载器隔离使全局钩子必然漏**。静态缓存按 ClassLoader 隔离。父加载器中的 agent/引导器看不到子加载器里的枚举；应用服务器、热部署、多租户场景下「全局注册」无法成立。因此库行为不能依赖全局可见性。

## 3. 方案对比

| 方案 | 触发时机 | 失败形态 | 使用方侵入 | 构建/运行复杂度 | 判定 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| A. 静态块锚点（现状） | 枚举 `<clinit>` 末尾 | 忘记写 → 首次解析抛 `IllegalStateException`（可恢复） | 每个枚举 3 行 | 无 | 可用，但样板与遗漏风险常在 |
| B. 首次取用即注册 | `TransResolver.of(enum)` 未命中 / `Dict` 默认方法首次调用 | 冲突在首次使用期抛 `IllegalStateException`，可捕获可重试 | 无 | 约 10 行，无构建变化 | **推荐** |
| C. APT 索引 + 显式引导 | 装配层调用 `DictBootstrap.load()` | 启动栈上聚合抛出；索引缺失则静默漏注册 | 装配层一次调用；构建需挂 processor | 新模块 + 构建配置 + 模块路径人工 `provides` | 仅在必须启动期失败时采用 |
| D. `ServiceLoader` | `ServiceLoader.load` 被调用时 | 同上，provider 初始化失败在加载时暴露 | 每个枚举加 provider 方法，或逐模块 `provides` | 中高 | 只能作为 C 在 module path 下的加载手段 |
| E. `-javaagent` 改写 `<clinit>` | JVM `premain` | 改写错误 → 类初始化毒化，整库不可用 | 启动脚本加 `-javaagent` | 最高：新 jar、ASM 或手写 class 解析、模块可见性 | 否决 |
| F. 运行期 classpath 扫描 | 库首次使用 | 扫描失败/漏扫，顺序不可控 | 无 | 高：自写 class 解析，命名模块不可见 | 否决 |

## 4. 推荐方案 B：首次取用即注册

### 4.1 改动点

单点改动 `TransResolverCache.get`：未命中时若类型是「枚举且实现 `Dict`」，交给 `Dict.register` 建索引；否则维持原异常。`Dict#resolver`、`TransBindingScanner`、`TransMeta` 均无需改动。

```java
package io.github.archtiger.nut.trans.base;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * 解析器实例缓存：按解析器类型缓存实例，与类型同生共死。
 */
final class TransResolverCache {

    private static final ClassValue<AtomicReference<TransResolver<?, ?>>> CACHE = new ClassValue<>() {
        @Override
        protected AtomicReference<TransResolver<?, ?>> computeValue(Class<?> type) {
            return new AtomicReference<>();
        }
    };

    private TransResolverCache() {
    }

    static TransResolver<?, ?> get(Class<?> type) {
        Objects.requireNonNull(type, "type must not be null");
        final TransResolver<?, ?> resolver = CACHE.get(type).get();
        if (resolver != null) {
            return resolver;
        }
        final TransResolver<?, ?> registered = autoRegister(type);
        if (registered != null) {
            return registered;
        }
        throw new IllegalStateException("Resolver " + type.getName() + " not registered");
    }

    /**
     * 字典枚举无需显式注册：首次取用时按常量建索引并缓存。
     * 非枚举或未实现 Dict 的类型返回 null，由调用方抛未注册异常。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static TransResolver<?, ?> autoRegister(Class<?> type) {
        if (!type.isEnum() || !Dict.class.isAssignableFrom(type)) {
            return null;
        }
        return Dict.register((Class) type);
    }

    /**
     * 获取解析器实例；未注册时调用工厂创建并缓存。
     * <p>
     * 已注册时不调用工厂；并发首次创建可能多建实例，最终只缓存一个。
     */
    static TransResolver<?, ?> register(Class<?> type, Supplier<? extends TransResolver<?, ?>> factory) {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(factory, "factory must not be null");
        final AtomicReference<TransResolver<?, ?>> ref = CACHE.get(type);
        final TransResolver<?, ?> registered = ref.get();
        if (registered != null) {
            return registered;
        }
        final TransResolver<?, ?> created = Objects.requireNonNull(factory.get(), "factory returned null");
        return ref.compareAndSet(null, created) ? created : ref.get();
    }
}
```

为什么放在缓存层而不是 `Dict`：`TransResolver.of` 是三条入口（注解扫描、手动 `of`、`Dict` 默认方法）的唯一汇合点，其未命中分支只在 `get` 里；放在这里不需要 `TransResolver` 反向依赖 `Dict`，也不改变 `of` 的成功/失败语义对非字典类型的结果。

### 4.2 行为差异

| 场景 | 现状 A | 方案 B |
| :--- | :--- | :--- |
| 枚举定义 | 必须写静态块 | 不写；写了也幂等无害 |
| 枚举 `<clinit>` | 构建索引；键/值重复 → `ExceptionInInitializerError`，类永久不可用 | 只初始化常量，不做任何事 |
| 首次 `TransResolver.of(Enum.class)` | 已注册返回，否则 `IllegalStateException` | 自动建索引返回 |
| 首次 `dict.resolveOne(...)` | 同上，未注册即抛 | 自动建索引 |
| 键/值重复 | 类初始化期，`ExceptionInInitializerError` | 首次使用期，`IllegalStateException`，可捕获，重试仍抛 |
| 未实现 `Dict` 的枚举 | `IllegalStateException` | 不变 |
| 并发首次 | CAS 保留一个，可能多建 | 同（复用既有 `register` 语义） |
| 翻译热路径 | 无额外开销 | 无额外开销；`isEnum` + `isAssignableFrom` 只在每类首次未命中时各一次 |

差异只有「时机 + 异常类型」，且 B 把不可恢复的 `ExceptionInInitializerError`（类毒化）换成了可恢复的 `IllegalStateException`，属改善。

### 4.3 覆盖性论证

三条可能取解析器的路径全部经过缓存未命中分支：

| 入口 | 位置 | 是否覆盖 |
| :--- | :--- | :--- |
| 注解扫描 | [TransBindingScanner.java#L58](file:///workspace/nut-trans-svl1c163/trans-core/src/main/java/io/github/archtiger/nut/trans/core/internal/TransBindingScanner.java#L58) `TransResolver.of(binding.resolver())` | 是 |
| 手动声明 | `TransMeta.of(origin, target, resolver)`，调用方传入实例；若传 `TransResolver.of(...)` | 是 |
| `Dict` 默认方法 | [Dict.java#L40-L43](file:///workspace/nut-trans-svl1c163/trans-base/src/main/java/io/github/archtiger/nut/trans/base/Dict.java#L40-L43) `resolver()` | 是 |

注解声明 `resolver = OrderStatusDict.class` 的那一刻，等价于「该枚举即将被用作解析器」，注册没有理由再提前。启动期注册唯一能多给的是「未被任何翻译引用的字典也存在重复键」，这种校验价值有限，却是 C 方案全部成本的来源。

### 4.4 契约影响（只列出，不修改）

`README.md` 需同步的位置：第 61 行（调用方）、第 65 行（硬性要求）、第 116-133 行（示例静态块）、第 138 行（「枚举类加载时自动注册」的注释）、第 264 行、第 297 行（「需提前注册」的表述）。`Dict#register` 的 javadoc 中「在枚举静态初始化块中、所有常量声明之后调用」不再是必须条件。

向后兼容性：已写静态块的项目不受影响（`register` 幂等，返回同一实例）。变更属「放宽约束」，不是破坏性变更；但仍是对外行为契约变更，需你确认后单独提交 README + CHANGELOG。

### 4.5 需补的测试（采纳后，本次不写）

```java
package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.Dict;
import io.github.archtiger.nut.trans.base.TransResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DictAutoRegistrationTest {

    enum StatusDict implements Dict<Integer, String> {
        PAID(2, "已支付"),
        CANCELLED(3, "已取消");

        private final int code;
        private final String text;

        StatusDict(int code, String text) {
            this.code = code;
            this.text = text;
        }

        @Override
        public Integer getKey() {
            return code;
        }

        @Override
        public String getValue() {
            return text;
        }
    }

    enum DuplicateKeyDict implements Dict<Integer, String> {
        A(1, "甲"),
        B(1, "乙");

        private final int code;
        private final String text;

        DuplicateKeyDict(int code, String text) {
            this.code = code;
            this.text = text;
        }

        @Override
        public Integer getKey() {
            return code;
        }

        @Override
        public String getValue() {
            return text;
        }
    }

    enum PlainEnum {
        A
    }

    @Test
    void registersOnFirstLookup() {
        assertEquals("已支付", TransResolver.of(StatusDict.class).resolveOne(2));
        assertEquals(Integer.valueOf(2), TransResolver.of(StatusDict.class).reverseResolveOne("已支付"));
    }

    @Test
    void reusesCachedInstance() {
        assertEquals(TransResolver.of(StatusDict.class), TransResolver.of(StatusDict.class));
    }

    @Test
    void duplicateKeySurfacesOnFirstLookup() {
        assertThrows(IllegalStateException.class, () -> TransResolver.of(DuplicateKeyDict.class));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void plainEnumStillUnregistered() {
        assertThrows(IllegalStateException.class, () -> TransResolver.of((Class) PlainEnum.class));
    }
}
```

另需一条：常量专属类体（`PAID { ... }`）经 `Dict#resolver()` 调用时归一为声明类，验证「匿名子类不会另建一份索引」。

### 4.6 成本

约 10 行生产代码 + 5 个用例；不新增依赖、不改 `module-info`、不改构建；不进入翻译热路径。

## 5. 若必须「启动期」：方案 C 的完整落地与代价

### 5.1 组成

- 新模块 `trans-dict-processor`：仅依赖 `java.compiler`（JDK 自带），不污染 `trans-base` 的零依赖约束。
- 注解处理器扫描本轮编译的根元素，把「枚举且实现 `Dict`」的 binary name 写入 `META-INF/nut-trans/dict-enums`。
- `DictBootstrap.load(ClassLoader)`：读取全部索引并注册；由装配层（`trans-mybatis-plus` 或应用 `main`）调用一次。
- 不新增注解除外：使用 `@SupportedAnnotationTypes("*")` 免去对枚举加标记注解，避免扩大对外契约。

### 5.2 注解处理器（完整代码）

```java
package io.github.archtiger.nut.trans.processor;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.annotation.processing.SupportedSourceVersion;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.tools.FileObject;
import javax.tools.StandardLocation;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Set;
import java.util.TreeSet;

/**
 * 把实现 Dict 的枚举写入 META-INF/nut-trans/dict-enums，供启动期引导加载。
 */
@SupportedAnnotationTypes("*")
@SupportedSourceVersion(SourceVersion.RELEASE_17)
public final class DictIndexProcessor extends AbstractProcessor {

    private static final String DICT = "io.github.archtiger.nut.trans.base.Dict";
    private static final String RESOURCE = "META-INF/nut-trans/dict-enums";

    private final Set<String> names = new TreeSet<>();

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
        if (round.processingOver()) {
            write();
            return false;
        }
        for (Element root : round.getRootElements()) {
            if (root.getKind() == ElementKind.ENUM && implementsDict((TypeElement) root)) {
                names.add(processingEnv.getElementUtils().getBinaryName((TypeElement) root).toString());
            }
        }
        return false;
    }

    private boolean implementsDict(TypeElement type) {
        final Deque<TypeMirror> pending = new ArrayDeque<>(type.getInterfaces());
        while (!pending.isEmpty()) {
            final TypeMirror current = pending.poll();
            if (current.getKind() != TypeKind.DECLARED) {
                continue;
            }
            final TypeElement element = (TypeElement) ((DeclaredType) current).asElement();
            if (element.getQualifiedName().contentEquals(DICT)) {
                return true;
            }
            pending.addAll(element.getInterfaces());
        }
        return false;
    }

    private void write() {
        if (names.isEmpty()) {
            return;
        }
        try {
            final FileObject file = processingEnv.getFiler()
                    .createResource(StandardLocation.CLASS_OUTPUT, "", RESOURCE);
            try (Writer writer = file.openWriter()) {
                for (String name : names) {
                    writer.write(name);
                    writer.write('\n');
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write " + RESOURCE, e);
        }
    }
}
```

Maven 侧需在用户模块配置 `annotationProcessorPaths`（Gradle 用 `annotationProcessor`）；仓库根 `pom.xml` 目前无 `maven-compiler-plugin` 配置，属于新增构建面。

### 5.3 引导加载器（完整代码）

```java
package io.github.archtiger.nut.trans.base;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 字典索引引导：读取各 jar 中 META-INF/nut-trans/dict-enums 并注册。
 * 须在首次翻译前由装配层调用一次；重复调用幂等。
 */
public final class DictBootstrap {

    private static final String INDEX = "META-INF/nut-trans/dict-enums";

    private DictBootstrap() {
    }

    /**
     * @return 索引中的枚举类数量；无索引时为 0
     * @throws IllegalStateException 索引不可读、类缺失，或任一枚举建索引失败
     */
    public static int load(ClassLoader loader) {
        final Set<String> names = new LinkedHashSet<>();
        try {
            final Enumeration<URL> resources = loader.getResources(INDEX);
            while (resources.hasMoreElements()) {
                read(resources.nextElement(), names);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read " + INDEX, e);
        }
        int count = 0;
        for (String name : names) {
            final Class<?> type;
            try {
                // 不在此处初始化：注册时由 getEnumConstants() 触发，初始化点集中在本次调用
                type = Class.forName(name, false, loader);
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("Indexed dict enum not found: " + name, e);
            }
            register(type);
            count++;
        }
        return count;
    }

    private static void read(URL url, Set<String> names) throws IOException {
        try (InputStream in = url.openStream();
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                final String name = line.trim();
                if (!name.isEmpty() && !name.startsWith("#")) {
                    names.add(name);
                }
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void register(Class<?> type) {
        try {
            Dict.register((Class) type);
        } catch (Throwable e) {
            throw new IllegalStateException("Failed to register dict enum " + type.getName(), e);
        }
    }
}
```

### 5.4 代价与限制

- **模块路径不可用**：`ClassLoader.getResources` 看不到命名模块内的资源；命名模块忽略 `META-INF/services`，只认 `module-info` 的 `provides`。APT 不能生成 `module-info`，因此每个用户模块都要人工补配置——与「零侵入」直接矛盾。此时只能退化为 D（每模块 `provides` + `ServiceLoader`）。
- **覆盖面天然不完整**：只索引当前模块参与编译的枚举；依赖 jar 必须各自带索引并在同一次引导中聚合，否则漏注册且不报错。
- **启动副作用前移**：所有字典枚举在启动期初始化，顺序由索引决定；枚举静态初始化若读配置、连库，会被提前到启动栈上；单个枚举失败会中断整次引导。
- **索引与增量构建不同步**：删除或改名枚举后 `Filer` 不清理旧资源，旧行会导致 `ClassNotFoundException`，需清理构建产物。
- **新增对外 API**：`DictBootstrap` 是 public，属于契约新增，README 必须同步声明。

结论：C 只解决「启动期暴露字典冲突」这一个问题，其余收益 B 已覆盖；在没有该明确需求前不建议落地。

## 6. 其余方案否决理由

- **D `ServiceLoader`**：provider 必须是可实例化类型或 provider 方法；枚举没有 public 构造器，只能给每个枚举加 `public static Dict<?, ?> provider()`（比静态块更啰嗦），或由 APT 生成 provider 类——后者仍受命名模块只认 `provides` 的限制。成本与 C 相同，收益相同，故只作为 C 在 module path 下的加载手段。
- **E `-javaagent`**：需要改启动脚本、新增 agent jar、依赖 ASM 或手写 class 结构解析（破坏「零第三方依赖」）；改写 `<clinit>` 还必须区分声明枚举与常量专属子类——匿名子类的 `<clinit>` 会在枚举 `<clinit>` 中途执行，此时 `getEnumConstants()` 仍为 null，直接回到毒化路径；且 bootstrap 加载器中的 agent 覆盖不到子加载器。复杂度最高、失败面最大。
- **F 运行期 classpath 扫描**：零依赖意味着自写 class 文件解析（常量池 + `interfaces` 遍历）；命名模块下不可见；要判断 `implements Dict` 必须加载类，加载即初始化，顺序不可控、副作用提前；扫描成本随 classpath 线性增长。
- **G 扫描塞进 `TransKit` 静态块**：库入口被下游枚举的静态初始化绑架，异常变成 `ExceptionInInitializerError` / `NoClassDefFoundError`，整个库在该加载器内不可用；且仍需 F 的扫描能力。

补充：采纳 B 后，静态块锚点**不必删除**——它变成可选且幂等，存量代码继续工作。

## 7. 推荐结论

| 顺序 | 动作 | 理由 |
| :--- | :--- | :--- |
| 1 | 采纳 B：`TransResolverCache.get` 未命中时对「枚举 + `Dict`」自动注册 | 零依赖、零构建变化、幂等、无热路径开销，覆盖全部三条入口 |
| 2 | 同步 README 六处与 `Dict#register` 的 javadoc，并登记 CHANGELOG | 属契约放宽，需授权后单独提交 |
| 3 | 补 4.5 的用例 | 当前 `Dict` 路径无任何测试护栏 |
| 4 | 仅当「必须启动期暴露非法字典」成为明确需求时再做 C | 接受 module path 人工配置与启动副作用前移 |

一句话：**目标里的「启动期」可以放弃，「自动」可以保留；代价从「每枚举 3 行样板」降为「缓存层 10 行代码」。**

## 8. 需要你决定的分歧

1. **验收口径**：是「使用方不再写 `register`」（B 可达），还是「进程启动即完成注册」（必须 C/agent，且 module path 下无法零侵入）？
2. **是否授权改 `README.md`**：第 65 行目前是硬性要求，不改则 B 与契约冲突。
3. **冲突暴露时机**：接受首次使用期抛 `IllegalStateException`（B），还是坚持启动期失败（C）？
4. **文档收敛**：`Dict`/`DictResolver` 实际在 `trans-base`，README 与 `docs/文档索引.md` 仍记为 `trans-core` 的 `.dict`/`.internal`，是否一并修正（需授权改 README 与索引）？
