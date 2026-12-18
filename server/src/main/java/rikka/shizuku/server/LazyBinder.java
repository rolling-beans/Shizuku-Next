package rikka.shizuku.server;

import android.app.ActivityManager.RunningAppProcessInfo;
import android.app.IActivityManager;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.os.Binder;
import android.os.Build;
import android.os.ServiceManager;
import android.util.Log;

import java.util.Arrays;
import java.util.List;

import moe.shizuku.server.BuildConfig;
import rikka.shizuku.server.ktx.HandlerKt;
import rikka.shizuku.server.util.Android17Compat;
import rikka.shizuku.server.util.UsersCompat;

/** Optional user-0 delivery policy. Never acquire a provider to probe its liveness. */
final class LazyBinder implements LazyBinderPolicy.Platform {
    static final LazyBinderPolicy POLICY = new LazyBinderPolicy(
            Build.VERSION.SDK_INT >= 33 ? BuildConfig.LAZY_BINDER_PACKAGES : "",
            ShizukuService.MANAGER_APPLICATION_ID);

    private final Binder binder;

    private LazyBinder(Binder binder) {
        this.binder = binder;
    }

    static boolean deliver(Binder binder, String pkg, int uid, int pid) {
        try {
            return POLICY.deliver(new LazyBinder(binder), pkg, 0, uid, pid);
        } catch (Exception | LinkageError error) {
            Log.w("LazyBinder", "Skipping unverified client " + pkg, error);
            return false;
        }
    }

    // A UID event may arrive before the process has attached. The process-start
    // callback is independent of BinderSender's seen-UID and seen-PID lists.
    static void started(Binder binder, String pkg, int uid, int pid) {
        HandlerKt.getWorkerHandler().postDelayed(() -> {
            if (!deliver(binder, pkg, uid, pid)) {
                HandlerKt.getWorkerHandler().postDelayed(() -> deliver(binder, pkg, uid, pid), 1000);
            }
        }, 250);
    }

    @Override
    public LazyBinderPolicy.Target lookup(String pkg) throws Exception {
        if (!Boolean.TRUE.equals(UsersCompat.isUserUnlocked(0))) return null;
        PackageInfo info = Android17Compat.getPackageInfo(pkg,
                PackageManager.GET_PROVIDERS | PackageManager.GET_PERMISSIONS, 0);
        if (info == null || !pkg.equals(info.packageName) || info.applicationInfo == null
                || !info.applicationInfo.enabled || info.providers == null
                || info.requestedPermissions == null
                || !Arrays.asList(info.requestedPermissions).contains(ServerConstants.PERMISSION)) {
            return null;
        }
        for (ProviderInfo provider : info.providers) {
            if (provider != null && LazyBinderPolicy.ownsProvider(pkg, provider.packageName,
                    provider.authority, provider.enabled, provider.exported)) {
                return findProcess(pkg, info.applicationInfo.uid, provider.processName);
            }
        }
        return null;
    }

    private static LazyBinderPolicy.Target findProcess(String pkg, int uid, String process)
            throws ReflectiveOperationException {
        // hidden-compat 4.4.0 exposes the binder but omits this single method.
        IActivityManager am = IActivityManager.Stub.asInterface(ServiceManager.getService("activity"));
        if (am == null) return null;
        Object rows = IActivityManager.class.getMethod("getRunningAppProcesses").invoke(am);
        if (!(rows instanceof List<?>)) return null;
        for (Object row : (List<?>) rows) {
            if (!(row instanceof RunningAppProcessInfo)) continue;
            RunningAppProcessInfo item = (RunningAppProcessInfo) row;
            if (LazyBinderPolicy.hosts(pkg, uid, process, item.uid, item.processName, item.pid,
                    item.pkgList)) {
                return new LazyBinderPolicy.Target(uid, item.pid, process);
            }
        }
        return null;
    }

    @Override
    public void allow(String pkg) {
        ShizukuService.allowClient(pkg, 0);
    }

    @Override
    public boolean send(String pkg) {
        return ShizukuService.callProvider(binder, pkg, 0);
    }
}
