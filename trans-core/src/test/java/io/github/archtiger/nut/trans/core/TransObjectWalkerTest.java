package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.internal.TransObjectWalker;
import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.Translatable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TC-EXEC-020 ~ 028、031、034 ~ 035：对象图深度遍历。
 */
class TransObjectWalkerTest {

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

    private static final TestResolvers.Counting ITEM_RESOLVER =
            TestResolvers.forwardOnly(Map.of(1, "已支付"));

    @BeforeAll
    static void register() {
        TransRegistry.register(Item.class, List.of(new TransMeta<Integer, String>("code", "text", ITEM_RESOLVER, TransPolicy.FORWARD)));
        TransRegistry.register(ListBean.class, List.of(new TransMeta<Integer, String>("code", "text", ITEM_RESOLVER, TransPolicy.FORWARD)));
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
        ITEM_RESOLVER.forwardCalls.set(0);
        ITEM_RESOLVER.forwardKeys.set(0);

        TransKit.applyDeep(holder);

        assertEquals(1, ITEM_RESOLVER.forwardCalls.get(), "遍历中聚键后仍只批量解析一次");
        assertEquals(1, ITEM_RESOLVER.forwardKeys.get(), "20 个同码值对象只登记一个键");
        assertEquals("已支付", holder.items.get(19).text);
    }

    @Test
    void inertLeafObject_nothingCollected() {
        assertEquals(List.of(), TransObjectWalker.apply(new ScalarOnly()),
                "不可翻译且无出边的对象零收集");
    }
}
