package local.salt.netease.host;

import org.junit.Test;
import static org.junit.Assert.*;

public class SidebarAbiReflectionTest {
    public static class FakeComposer {
        public long parentKey;
        public static boolean wrongField;
        public final void start(int key, Object data) {}
        public final void end(boolean node) {}
        public void nonFinal(int key, Object data) {}
        private final void privateEnd(boolean node) {}
        public static final int wrongReturn(int key, Object data) { return 0; }
    }

    @Test public void acceptsStrictGroupAndFieldSignatures() throws Exception {
        assertNotNull(SidebarAbiReflection.requireField(FakeComposer.class, "parentKey", long.class, false));
        assertNotNull(SidebarAbiReflection.requireMethod(FakeComposer.class, "start", void.class, false,
                int.class, Object.class));
        assertNotNull(SidebarAbiReflection.requireMethod(FakeComposer.class, "end", void.class, false,
                boolean.class));
    }

    @Test public void rejectsWrongFieldNonFinalPrivateAndWrongReturnMethods() {
        assertThrows(NoSuchFieldException.class, () ->
                SidebarAbiReflection.requireField(FakeComposer.class, "wrongField", boolean.class, false));
        assertThrows(NoSuchFieldException.class, () ->
                SidebarAbiReflection.requireField(FakeComposer.class, "parentKey", int.class, false));
        assertThrows(NoSuchMethodException.class, () ->
                SidebarAbiReflection.requireMethod(FakeComposer.class, "nonFinal", void.class, false,
                        int.class, Object.class));
        assertThrows(NoSuchMethodException.class, () ->
                SidebarAbiReflection.requireMethod(FakeComposer.class, "privateEnd", void.class, false, boolean.class));
        assertThrows(NoSuchMethodException.class, () ->
                SidebarAbiReflection.requireMethod(FakeComposer.class, "wrongReturn", void.class, true,
                        int.class, Object.class));
    }
}
