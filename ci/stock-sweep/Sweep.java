package org.example.sweep;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Binder;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

// Invoke the original static sweep on one real, installed fixture. A plain Binder
// tests transport only and exposes no Shizuku service or privileged operations.
public final class Sweep {
    public static void main(String[] args) throws Exception {
        String pkg = "org.example.sweep";
        Class<?> compat = Class.forName("rikka.shizuku.server.util.Android17Compat");
        Method read = compat.getMethod("getPackageInfo", String.class, long.class, int.class);
        PackageInfo info = (PackageInfo) read.invoke(null, pkg, (long) PackageManager.GET_PERMISSIONS, 0);
        if (info == null || !Arrays.asList(info.requestedPermissions)
                .contains("moe.shizuku.manager.permission.API_V23")) throw new AssertionError("fixture");
        Class<?> service = Class.forName("rikka.shizuku.server.ShizukuService");
        try {
            Method state = Class.forName("rikka.hidden.compat.ActivityManagerApis").getMethod(
                    "getPackageProcessState", String.class, int.class, String.class);
            System.out.println("uidState=" + state.invoke(null, pkg, 0, "com.android.shell"));
        } catch (ReflectiveOperationException e) {
            System.out.println("state query failed: " + e.getCause());
        }
        try {
            Method gate = service.getDeclaredMethod("isAppRunning", String.class, int.class);
            gate.setAccessible(true);
            System.out.println("stockGate=" + gate.invoke(null, pkg, 0));
        } catch (NoSuchMethodException absent) {
            System.out.println("stockGate=absent");
        }
        Method sweep = service.getDeclaredMethod("sendBinderToClient", Binder.class, int.class, List.class);
        sweep.setAccessible(true);
        sweep.invoke(null, new Binder(), 0, Collections.singletonList(info));
        System.out.println("sweep completed");
    }
}
