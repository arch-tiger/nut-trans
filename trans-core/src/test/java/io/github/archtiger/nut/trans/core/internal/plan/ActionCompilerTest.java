package io.github.archtiger.nut.trans.core.internal.plan;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.core.CompilerFixture;
import io.github.archtiger.nut.trans.core.internal.decl.TransDeclaration;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Action 编译期防御校验的回归用例。
 */
class ActionCompilerTest {

    static final class DupResolver implements TransResolver<Integer, String> {
        @Override
        public Map<Integer, String> resolveAll(Collection<Integer> codes) {
            return Map.of();
        }
    }

    // TC-EXEC-061: 同一写字段被两条声明共享（注解入口下同名字段子类在前先到先得，编译期仍防御性拒绝）
    @Test
    void duplicateWriteTarget_rejected() throws Exception {
        TransResolver.register(DupResolver.class, DupResolver::new);
        final FieldAccessors accessors = FieldAccessors.of(CompilerFixture.class).orElseThrow();
        final TransDeclaration first = new TransDeclaration("code", "text", DupResolver.class, false,
                Integer.class, String.class, CompilerFixture.class.getField("code"),
                CompilerFixture.class.getField("text"), false, false);
        final TransDeclaration second = new TransDeclaration("other", "text", DupResolver.class, false,
                Integer.class, String.class, CompilerFixture.class.getField("other"),
                CompilerFixture.class.getField("text"), false, false);
        final IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> ActionCompiler.compile(CompilerFixture.class, accessors, List.of(first, second)));
        assertTrue(e.getMessage().contains("written by more than one declaration"), e.getMessage());
    }
}
