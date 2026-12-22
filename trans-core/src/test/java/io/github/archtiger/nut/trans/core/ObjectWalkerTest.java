package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.internal.ObjectWalker;
import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.TransSource;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.TransDeclaration;
import io.github.archtiger.nut.trans.core.internal.TransDeclarationRegistry;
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
        Integer code = 1;
        String text;
    }

    public static class Wrapper {
        Item item = new Item();
    }

    public static class ContainerHolder {
        List<Item> list = new ArrayList<>(List.of(new Item()));
        Map<String, Item> map = new LinkedHashMap<>(Map.of("k", new Item()));
        Item[] array = {new Item()};
        Optional<Item> optional = Optional.of(new Item());
    }

    public static class MapKeyHolder {
        Map<Item, Item> map = new LinkedHashMap<>();
    }

    public static class SharedHolder {
        List<Item> first;
        List<Item> second;

        SharedHolder(List<Item> shared) {
            this.first = shared;
            this.second = shared;
        }
    }

    public static class Node {
        Item item = new Item();
        Node next;
    }

    public static class Link {
        Link next;
    }

    public static class ListBean extends ArrayList<Item> implements Translatable {
        Integer code = 1;
        String text;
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
        String text = "x";
        BigDecimal amount = BigDecimal.ONE;
        Status status = Status.PAID;
        Item item = new Item();
    }

    public static class ObjectHolder {
        Object payload = new Item();
    }

    public static class ListHolder {
        List<Item> items = new ArrayList<>();
    }

    public static class ScalarOnly {
        String tag = "x";
        int num;
        BigDecimal amount = BigDecimal.ONE;
    }

    public static class MultiResolverBean implements Translatable {
        Integer code = 1;
        Integer other = 2;
        String text;
        String label;
    }

    public static class SameResolverBean implements Translatable {
        Integer code = 1;
        Integer other = 1;
        String text;
        String label;
    }

    public static class ResolverHolder {
        MultiResolverBean multi = new MultiResolverBean();
        MultiResolverBean multi2 = new MultiResolverBean();
        SameResolverBean same = new SameResolverBean();
    }

    public static class JdkDeepHolder {
        Date legacy = new Date();
        Calendar calendar = Calendar.getInstance();
        ZoneId zone = ZoneId.systemDefault();
        Item item = new Item();
    }

    public static class BizFailException extends RuntimeException {
        String detail = "boom";
        Item inner = new Item();
    }

    public static class ExceptionHolder {
        BizFailException error = new BizFailException();
        Item item = new Item();
    }

    public static class UnregisteredHolder {
        Item item = new Item();
    }

    public static class PkgBean {
        Item item = new Item();
    }

    private static final Class<? extends TransSource> ITEM_RESOLVER = TestResolvers.FORWARD;
    private static final Class<? extends TransSource> OTHER_RESOLVER = TestResolvers.SECOND;

    @BeforeAll
    static void register() {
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
        TransTraversal.registerPackage(PkgBean.class.getName());

        TransDeclarationRegistry.register(Item.class, List.of(new TransDeclaration("code", "text", ITEM_RESOLVER, TransPolicy.FORWARD)));
        TransDeclarationRegistry.register(ListBean.class, List.of(new TransDeclaration("code", "text", ITEM_RESOLVER, TransPolicy.FORWARD)));
        TransDeclarationRegistry.register(MultiResolverBean.class, List.of(
                new TransDeclaration("code", "text", ITEM_RESOLVER, TransPolicy.FORWARD),
                new TransDeclaration("other", "label", OTHER_RESOLVER, TransPolicy.FORWARD)));
        TransDeclarationRegistry.register(SameResolverBean.class, List.of(
                new TransDeclaration("code", "text", ITEM_RESOLVER, TransPolicy.FORWARD),
                new TransDeclaration("other", "label", ITEM_RESOLVER, TransPolicy.FORWARD)));
    }

    @Test
    void nestedField_discoveredAndTranslated() {
        final Wrapper wrapper = new Wrapper();

        TransKit.applyDeep(wrapper);

        assertEquals("已支付", wrapper.item.text);
    }

    @Test
    void fourContainerKinds_unpacked() {
        final ContainerHolder holder = new ContainerHolder();

        TransKit.applyDeep(holder);

        assertEquals("已支付", holder.list.get(0).text);
        assertEquals("已支付", holder.map.get("k").text);
        assertEquals("已支付", holder.array[0].text);
        assertEquals("已支付", holder.optional.get().text);
    }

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

    @Test
    void sharedContainer_unpackedOnce() {
        final List<Item> shared = new ArrayList<>(List.of(new Item()));
        final SharedHolder holder = new SharedHolder(shared);

        TransKit.applyDeep(holder);

        assertEquals("已支付", shared.get(0).text);
    }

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

    @Test
    void containerItselfTranslatable_translated() {
        final ListBean bean = new ListBean();
        bean.add(new Item());

        TransKit.applyDeep(bean);

        assertEquals("已支付", bean.text);
        assertEquals("已支付", bean.get(0).text);
    }

    @Test
    void shadowedFields_bothTranslated() {
        final ShadowChild child = new ShadowChild();

        TransKit.applyDeep(child);

        assertEquals("已支付", child.item.text);
        assertEquals("已支付", ((ShadowParent) child).item.text);
    }

    @Test
    void jdkScalars_skippedWithoutError() {
        final ScalarHolder holder = new ScalarHolder();

        TransKit.applyDeep(holder);

        assertEquals("已支付", holder.item.text);
        assertEquals("x", holder.text);
    }

    @Test
    void objectDeclaredField_stillTraversed() {
        final ObjectHolder holder = new ObjectHolder();

        TransKit.applyDeep(holder);

        assertEquals("已支付", ((Item) holder.payload).text);
    }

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
        final PkgBean bean = new PkgBean();

        final List<Translatable> found = ObjectWalker.apply(bean);

        assertEquals(1, found.size(), "包前缀登记的类可穿透，内部 Translatable 被发现");
        assertTrue(found.contains(bean.item));
    }
}
