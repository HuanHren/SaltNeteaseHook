package local.salt.netease.host;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

/** Strict field/method signature validation before any experimental Compose invocation. */
final class SidebarAbiReflection {
    static Field requireField(Class<?> owner, String name, Class<?> type, boolean isStatic) throws Exception {
        Field f = owner.getDeclaredField(name);
        if (!Modifier.isPublic(f.getModifiers()) || Modifier.isStatic(f.getModifiers()) != isStatic
                || f.getType() != type) throw new NoSuchFieldException(name);
        return f;
    }
    static Method requireMethod(Class<?> owner, String name, Class<?> result, boolean isStatic,
                                Class<?>... params) throws Exception {
        Method m = owner.getDeclaredMethod(name, params);
        if (!Modifier.isPublic(m.getModifiers()) || !Modifier.isFinal(m.getModifiers())
                || Modifier.isStatic(m.getModifiers()) != isStatic || m.getReturnType() != result
                || !Arrays.equals(m.getParameterTypes(), params)) throw new NoSuchMethodException(name);
        return m;
    }
    private SidebarAbiReflection() {}
}
