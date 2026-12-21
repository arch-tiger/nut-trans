package io.github.archtiger.nut.trans.core;

import io.github.archtiger.bytebean.core.FieldAccessors;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Record final 字段的写入能力验证。
 */
class RecordWriteabilityTest {

    public record User(Integer code, String label) {}

    @Test
    void recordField_isFinal() throws Exception {
        Field codeField = User.class.getDeclaredField("code");
        Field labelField = User.class.getDeclaredField("label");
        System.out.println("code: final=" + Modifier.isFinal(codeField.getModifiers()) + " record=" + User.class.isRecord());
        System.out.println("label: final=" + Modifier.isFinal(labelField.getModifiers()));
    }

    @Test
    void bytebean_setterIndexOfRecordField_returnsNegOne() {
        Optional<FieldAccessors> holder = FieldAccessors.of(User.class);
        assertTrue(holder.isPresent());
        FieldAccessors fa = holder.get();
        System.out.println("getterIndexOfName 'code': " + fa.getterIndexOfName("code"));
        System.out.println("setterIndexOfName 'code': " + fa.setterIndexOfName("code"));
        System.out.println("setterIndexOfName 'label': " + fa.setterIndexOfName("label"));
        assertEquals(-1, fa.setterIndexOfName("label"), "bytebean 认为 record final 字段不可写");
    }

    @Test
    void reflection_setAccessible_canWriteRecordFinalField() throws Exception {
        User u = new User(1, null);
        Field label = User.class.getDeclaredField("label");
        label.setAccessible(true);
        label.set(u, "hello");
        assertEquals("hello", u.label());
        System.out.println("反射绕过成功: User(1, " + u.label() + ")");
    }
}
