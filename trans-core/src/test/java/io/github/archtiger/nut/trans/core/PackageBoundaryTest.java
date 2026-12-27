package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.internal.walk.DescendableCache;
import io.github.archtiger.nut.trans.core.internal.walk.ObjectWalker;
import io.github.archtiger.nut.trans.core.pkgboundary.api.ApiWrapper;
import io.github.archtiger.nut.trans.core.pkgboundary.api.sub.SubApiWrapper;
import io.github.archtiger.nut.trans.core.pkgboundary.apiv2.ApiV2Wrapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 基础包名按包边界匹配的回归用例。
 */
class PackageBoundaryTest {

    private static final String API_PACKAGE = ApiWrapper.class.getPackageName();

    // TC-EXEC-105: 基础包名按包边界匹配，不命中半段同名包
    @Test
    void basePackage_matchesOnlyPackageAndSubpackages() {
        TransTraversal.registerPackage(API_PACKAGE);

        assertTrue(DescendableCache.isRegistered(ApiWrapper.class));
        assertTrue(DescendableCache.isRegistered(SubApiWrapper.class));
        assertFalse(DescendableCache.isRegistered(ApiV2Wrapper.class));
        assertEquals(1, ObjectWalker.apply(new ApiWrapper()).size());
        assertEquals(1, ObjectWalker.apply(new SubApiWrapper()).size());
        assertTrue(ObjectWalker.apply(new ApiV2Wrapper()).isEmpty());
    }

    // TC-EXEC-106: 宽基础包名与 JDK 包重叠即拒，非边界字符串前缀不误拒
    @Test
    void basePackage_jdkOverlapBoundary() {
        final IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> TransTraversal.registerPackage("com"));
        assertTrue(e.getMessage().contains("JDK package prefix com cannot be registered as descendable"),
                e.getMessage());
        assertDoesNotThrow(() -> TransTraversal.registerPackage("java.ut"));
    }
}
