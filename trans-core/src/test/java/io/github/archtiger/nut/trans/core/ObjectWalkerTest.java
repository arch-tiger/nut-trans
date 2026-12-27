package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.walk.ObjectWalker;
import io.github.archtiger.nut.trans.core.pkgboundary.api.ApiWrapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 对象图深度遍历的回归用例。
 */
class ObjectWalkerTest {

    public static class Item implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public String text;
    }

    public static class Wrapper {
        Item item = new Item();
    }

    public static class ContainerHolder {
        List<Item> list = new ArrayList<>(List.of(new Item()));
        public Map<String, Item> map = new LinkedHashMap<>(Map.of("k", new Item()));
        public Item[] array = {new Item()};
        public Optional<Item> optional = Optional.of(new Item());
    }

    public static class MapKeyHolder {
        public Map<Item, Item> map = new LinkedHashMap<>();
    }

    public static class SharedHolder {
        public List<Item> first;
        public List<Item> second;

        SharedHolder(List<Item> shared) {
            this.first = shared;
            this.second = shared;
        }
    }

    public static class Node {
        Item item = new Item();
        public Node next;
    }

    public static class Link {
        public Link next;
    }

    public static class ListBean extends ArrayList<Item> implements Translatable {
        public Integer code = 1;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public String text;
    }

    public static class ShadowParent {
        Item item = new Item();
    }

    public static class ShadowChild extends ShadowParent {
        Item item = new Item();
    }

    public enum Status {
        PAID
    }

    public static class ScalarHolder {
        public String text = "x";
        public BigDecimal amount = BigDecimal.ONE;
        public Status status = Status.PAID;
        Item item = new Item();
    }

    public static class ObjectHolder {
        Object payload = new Item();
    }

    public static class ListHolder {
        List<Item> items = new ArrayList<>();
    }

    public static class ScalarOnly {
        public String tag = "x";
        public int num;
        public BigDecimal amount = BigDecimal.ONE;
    }

    public static class MultiResolverBean implements Translatable {
        public Integer code = 1;
        public Integer other = 2;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public String text;
        @TransBind(from = "other", resolver = TestResolvers.Second.class)
        public String label;
    }

    public static class SameResolverBean implements Translatable {
        public Integer code = 1;
        public Integer other = 1;
        @TransBind(from = "code", resolver = TestResolvers.Forward.class)
        public String text;
        @TransBind(from = "other", resolver = TestResolvers.Forward.class)
        public String label;
    }

    public static class ResolverHolder {
        MultiResolverBean multi = new MultiResolverBean();
        MultiResolverBean multi2 = new MultiResolverBean();
        SameResolverBean same = new SameResolverBean();
    }

    public static class JdkDeepHolder {
        Date legacy = new Date();
        public Calendar calendar = Calendar.getInstance();
        public ZoneId zone = ZoneId.systemDefault();
        Item item = new Item();
    }

    public static class BizFailException extends RuntimeException {
        public String detail = "boom";
        Item inner = new Item();
    }

    public static class ExceptionHolder {
        BizFailException error = new BizFailException();
        Item item = new Item();
    }

    public static class UnregisteredHolder {
        Item item = new Item();
    }

    @BeforeAll
    static void register() {
        TestResolvers.ensureRegistered();
        // 方案3：这些包装夹具非 Translatable，须登记为可钻才会被 applyDeep 穿透
        TransTraversal.register(Wrapper.class);
        TransTraversal.register(ContainerHolder.class);
        TransTraversal.register(MapKeyHolder.class);
        TransTraversal.register(SharedHolder.class);
        TransTraversal.register(Node.class);
        TransTraversal.register(Link.class);
        TransTraversal.register(ShadowParent.class);
        TransTraversal.register(ShadowChild.class);
        TransTraversal.register(ScalarHolder.class);
        TransTraversal.register(ObjectHolder.class);
        TransTraversal.register(ListHolder.class);
        TransTraversal.register(ResolverHolder.class);
        TransTraversal.register(JdkDeepHolder.class);
        TransTraversal.register(ExceptionHolder.class);
        TransTraversal.register(BizFailException.class);
        TransTraversal.registerPackage(ApiWrapper.class.getPackageName());
    }

    // TC-EXEC-020: 嵌套字段逐层发现
    @Test
    void nestedField_discoveredAndTranslated() {
        final Wrapper wrapper = new Wrapper();

        TransKit.applyDeep(wrapper);

        assertEquals("已支付", wrapper.item.text);
    }

    // TC-EXEC-021: 三类批量容器解包（Map / Iterable / 数组）；单值包装 Optional 不解包
    @Test
    void threeBatchContainers_unpacked_singleValueWrapper_notUnpacked() {
        final ContainerHolder holder = new ContainerHolder();

        TransKit.applyDeep(holder);

        assertEquals("已支付", holder.list.get(0).text);
        assertEquals("已支付", holder.map.get("k").text);
        assertEquals("已支付", holder.array[0].text);
        // Optional 是单值包装，不属于批量容器，deep 遍历不解包，内部 Item 不翻译
        assertNull(holder.optional.get().text);
    }

    // TC-EXEC-022: Map 的 key 不参与翻译
    @Test
    void mapKeys_notTranslated() {
        final MapKeyHolder holder = new MapKeyHolder();
        final Item key = new Item();
        final Item value = new Item();
        holder.map.put(key, value);

        TransKit.applyDeep(holder);

        assertNull(key.text);
        assertEquals("已支付", value.text);
    }

    // TC-EXEC-023: 共享容器只解包一次
    @Test
    void sharedContainer_unpackedOnce() {
        final List<Item> shared = new ArrayList<>(List.of(new Item()));
        final SharedHolder holder = new SharedHolder(shared);

        TransKit.applyDeep(holder);

        assertEquals("已支付", shared.get(0).text);
    }

    // TC-EXEC-024: 自引用与互引用
    @Test
    void selfAndMutualReferences_terminate() {
        final Node first = new Node();
        final Node second = new Node();
        first.next = second;
        second.next = first;

        TransKit.applyDeep(first);

        assertEquals("已支付", first.item.text);
        assertEquals("已支付", second.item.text);
    }

    // TC-EXEC-025: 超过深度上限
    @Test
    void depthLimit_exceeded() {
        final Link root = new Link();
        Link cursor = root;
        for (int i = 0; i < 1100; i++) {
            cursor.next = new Link();
            cursor = cursor.next;
        }

        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> TransKit.applyDeep(root));
        assertTrue(e.getMessage().contains("max depth"), e.getMessage());
    }

    // TC-EXEC-026: 容器自身实现 Translatable
    @Test
    void containerItselfTranslatable_translated() {
        final ListBean bean = new ListBean();
        bean.add(new Item());

        TransKit.applyDeep(bean);

        assertEquals("已支付", bean.text);
        assertEquals("已支付", bean.get(0).text);
    }

    // TC-EXEC-027: 父子同名字段遮蔽
    @Test
    void shadowedFields_bothTranslated() {
        final ShadowChild child = new ShadowChild();

        TransKit.applyDeep(child);

        assertEquals("已支付", child.item.text);
        assertEquals("已支付", ((ShadowParent) child).item.text);
    }

    // TC-EXEC-028: JDK 标量字段
    @Test
    void jdkScalars_skippedWithoutError() {
        final ScalarHolder holder = new ScalarHolder();

        TransKit.applyDeep(holder);

        assertEquals("已支付", holder.item.text);
        assertEquals("x", holder.text);
    }

    // TC-EXEC-031: 声明类型为 Object 的字段仍穿透
    @Test
    void objectDeclaredField_stillTraversed() {
        final ObjectHolder holder = new ObjectHolder();

        TransKit.applyDeep(holder);

        assertEquals("已支付", ((Item) holder.payload).text);
    }

    // TC-EXEC-034: 按段聚键只解析一次
    @Test
    void deepTraversal_collectsKeysDuringWalk() {
        final ListHolder holder = new ListHolder();
        for (int i = 0; i < 20; i++) {
            holder.items.add(new Item());
        }
        final TestResolvers.Counting resolver = TestResolvers.of(TestResolvers.FORWARD);
        final int beforeCalls = resolver.forwardCalls.get();
        final int beforeKeys = resolver.forwardKeys.get();

        TransKit.applyDeep(holder);

        assertEquals(beforeCalls + 1, resolver.forwardCalls.get(), "遍历中聚键后仍只批量解析一次");
        assertEquals(beforeKeys + 1, resolver.forwardKeys.get(), "20 个同码值对象只登记一个键");
        assertEquals("已支付", holder.items.get(19).text);
    }

    // TC-EXEC-035: 不可翻译且无出边的对象零收集
    @Test
    void inertLeafObject_nothingCollected() {
        assertTrue(ObjectWalker.apply(new ScalarOnly()).isEmpty(),
                "不可翻译且无出边的对象零收集");
    }

    // TC-EXEC-045
    @Test
    void discoveredObjects_flatListWithoutGrouping() {

        final ResolverHolder holder = new ResolverHolder();

        final List<Translatable> found = ObjectWalker.apply(holder);

        assertEquals(3, found.size(), "多声明实例按实例去重，只出现一次");
        assertTrue(found.contains(holder.multi));
        assertTrue(found.contains(holder.multi2));
        assertTrue(found.contains(holder.same));
    }

    // TC-EXEC-046
    @Test
    void groupedResult_stillTranslatedByApplyDeep() {
        final ResolverHolder holder = new ResolverHolder();

        TransKit.applyDeep(holder);

        assertEquals("已支付", holder.multi.text);
        assertEquals("乙", holder.multi.label);
        assertEquals("乙", holder.multi2.label);
        assertEquals("已支付", holder.same.text);
        assertEquals("已支付", holder.same.label);
    }

    // TC-EXEC-047
    @Test
    void jdkNamespaceValues_stoppedAtRuntimeClass() {
        final JdkDeepHolder holder = new JdkDeepHolder();

        final List<Translatable> found = ObjectWalker.apply(holder);

        assertEquals(1, found.size(), "Date/Calendar/ZoneInfo 命中标量，不进遍历域");
        assertTrue(found.contains(holder.item));
    }

    // TC-EXEC-048
    @Test
    void businessException_jdkParentFieldsNotWalked() {
        final ExceptionHolder holder = new ExceptionHolder();

        final List<Translatable> found = ObjectWalker.apply(holder);

        assertEquals(2, found.size(), "异常自身业务字段照常下钻，JDK 父类私有字段不进遍历域");
        assertTrue(found.contains(holder.item));
        assertTrue(found.contains(holder.error.inner));
    }

    // TC-EXEC-049
    @Test
    void unregisteredWrapper_notTraversed() {
        final UnregisteredHolder holder = new UnregisteredHolder();

        final List<Translatable> found = ObjectWalker.apply(holder);

        assertTrue(found.isEmpty(), "未登记的非 Translatable 包装层判为标量，内部对象不被发现");
    }

    // TC-EXEC-050
    @Test
    void packagePrefixRegistered_wrapperTraversed() {
        final ApiWrapper bean = new ApiWrapper();

        final List<Translatable> found = ObjectWalker.apply(bean);

        assertEquals(1, found.size(), "基础包名登记的类可穿透，内部 Translatable 被发现");
        assertTrue(found.contains(bean.item));
    }

    // TC-EXEC-064: TransTraversal.register(null) 抛 NPE
    @Test
    void registerNullType_throwsNpe() {
        final NullPointerException e = assertThrows(NullPointerException.class,
                () -> TransTraversal.register(null));
        assertTrue(e.getMessage().contains("type must not be null"), e.getMessage());
    }

    // TC-EXEC-065: TransTraversal.registerPackage(null) 抛 IAE
    @Test
    void registerNullPackagePrefix_throwsIae() {
        final IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> TransTraversal.registerPackage(null));
        assertTrue(e.getMessage().contains("package prefix must not be null or empty"), e.getMessage());
    }

    // TC-EXEC-095: TransTraversal.register(JDK 类型) 抛 IAE
    @Test
    void registerJdkType_throwsIae() {
        final IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> TransTraversal.register(Optional.class));
        assertTrue(e.getMessage().contains("JDK type java.util.Optional cannot be registered as descendable"),
                e.getMessage());
    }

    // TC-EXEC-096: TransTraversal.registerPackage(JDK 基础包名) 抛 IAE
    @Test
    void registerJdkPackagePrefix_throwsIae() {
        final IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> TransTraversal.registerPackage("java.util"));
        assertTrue(e.getMessage().contains("JDK package prefix java.util cannot be registered as descendable"),
                e.getMessage());
    }

    // TC-EXEC-107: TransTraversal.register(数组类型) 抛 IAE
    @Test
    void registerArrayType_throwsIae() {
        final IllegalArgumentException jdkArray = assertThrows(IllegalArgumentException.class,
                () -> TransTraversal.register(String[].class));
        assertTrue(jdkArray.getMessage().contains("Array type")
                && jdkArray.getMessage().contains("cannot be registered as descendable"), jdkArray.getMessage());
        final IllegalArgumentException bizArray = assertThrows(IllegalArgumentException.class,
                () -> TransTraversal.register(ObjectWalkerTest[].class));
        assertTrue(bizArray.getMessage().contains("Array type")
                && bizArray.getMessage().contains("cannot be registered as descendable"), bizArray.getMessage());
    }
}
