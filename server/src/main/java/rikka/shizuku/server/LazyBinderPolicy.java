package rikka.shizuku.server;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Per-server state. Only the selected user-0 clients go through this path. */
final class LazyBinderPolicy {
    interface Platform {
        // Return null when the user, provider or process cannot be verified.
        Target lookup(String packageName) throws Exception;
        void allow(String packageName);
        boolean send(String packageName);
    }

    static final class Target {
        final int uid, pid;
        final String process;

        Target(int uid, int pid, String process) {
            this.uid = uid;
            this.pid = pid;
            this.process = process;
        }

        boolean matches(Target other) {
            return other != null && uid == other.uid && pid == other.pid && process.equals(other.process);
        }
    }

    private final Set<String> selected = new HashSet<>();
    private final Map<String, Target> delivered = new HashMap<>();
    private final Map<String, Target> sending = new HashMap<>();

    LazyBinderPolicy(String packages, String manager) {
        if (!packages.isEmpty()) selected.addAll(Arrays.asList(packages.split(",")));
        selected.remove(manager);
        selected.remove("");
    }

    boolean selects(String pkg, int userId) {
        return userId == 0 && selected.contains(pkg);
    }

    static boolean ownsProvider(String pkg, String owner, String authority, boolean enabled,
                                boolean exported) {
        return pkg.equals(owner) && enabled && exported && authority != null
                && Arrays.asList(authority.split(";")).contains(pkg + ".shizuku");
    }

    static boolean hosts(String pkg, int uid, String process, int runningUid, String runningName,
                         int pid, String[] packages) {
        return uid >= 10000 && uid < 20000 && uid == runningUid && pid > 0
                && process != null && !process.isEmpty() && process.equals(runningName)
                && packages != null && Arrays.asList(packages).contains(pkg);
    }

    synchronized void died(int uid, int pid) {
        if (selected.isEmpty()) return;
        delivered.values().removeIf(t -> t.uid == uid && t.pid == pid);
        sending.values().removeIf(t -> t.uid == uid && t.pid == pid);
    }

    // Negative uid / pid mean there is no corresponding observer constraint (sweep).
    // Only successful provider calls are remembered. No lock is held over IPC.
    boolean deliver(Platform platform, String pkg, int userId, int uid, int pid) throws Exception {
        if (!selects(pkg, userId)) return false;
        Target target = platform.lookup(pkg);
        if (target == null || target.uid < 10000 || target.uid >= 20000 || target.pid <= 0
                || (uid >= 0 && uid != target.uid) || (pid >= 0 && pid != target.pid)) return false;
        synchronized (this) {
            if (target.matches(delivered.get(pkg))) return true;
            if (sending.containsKey(pkg)) return false;
            sending.put(pkg, target);
        }
        boolean ok = false;
        try {
            platform.allow(pkg);
            // Narrow the race with process death during the allowlist IPC. Android can
            // still kill the process between the last check and acquiring the provider.
            if (!target.matches(platform.lookup(pkg))) return false;
            synchronized (this) {
                if (sending.get(pkg) != target) return false;
            }
            ok = platform.send(pkg);
            return ok;
        } finally {
            synchronized (this) {
                if (sending.get(pkg) == target) {
                    sending.remove(pkg);
                    if (ok) delivered.put(pkg, target);
                }
            }
        }
    }
}
