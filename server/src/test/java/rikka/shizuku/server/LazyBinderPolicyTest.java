package rikka.shizuku.server;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public class LazyBinderPolicyTest {
    private static final String APP = "org.example.lazy";
    private static final String MANAGER = "org.example.manager";
    private static final String PROC = APP + ":binder";
    private static final int UID = 10234;
    private static final int PID = 1234;
    private final LazyBinderPolicy policy = new LazyBinderPolicy(APP + "," + MANAGER, MANAGER);
    private final Fake platform = new Fake();

    private static LazyBinderPolicy.Target target(int pid) {
        return new LazyBinderPolicy.Target(UID, pid, PROC);
    }

    private static class Fake implements LazyBinderPolicy.Platform {
        LazyBinderPolicy.Target current = target(PID);
        int reads, grants, sends;
        boolean success = true;
        Runnable onAllow = () -> {};
        Runnable onSend = () -> {};

        public LazyBinderPolicy.Target lookup(String pkg) {
            reads++;
            return current;
        }

        public void allow(String pkg) {
            grants++;
            onAllow.run();
        }

        public boolean send(String pkg) {
            sends++;
            onSend.run();
            return success;
        }
    }

    private boolean sweep() throws Exception {
        return policy.deliver(platform, APP, 0, -1, -1);
    }

    @Test public void optInIsExactAndExcludesManagerAndProfiles() {
        assertFalse(new LazyBinderPolicy("", MANAGER).selects(APP, 0));
        assertTrue(policy.selects(APP, 0));
        assertFalse(policy.selects(APP + ".other", 0));
        assertFalse(policy.selects(APP, 10));
        assertFalse(policy.selects(MANAGER, 0));
    }

    @Test public void nonSelectedNeverEntersLazyPath() throws Exception {
        assertFalse(policy.deliver(platform, MANAGER, 0, -1, -1));
        assertFalse(policy.deliver(platform, APP, 10, -1, -1));
        assertEquals(0, platform.reads);
    }

    @Test public void providerMustBeEnabledExportedAndOwnedByTheSelectedPackage() {
        String authority = APP + ".shizuku";
        assertTrue(LazyBinderPolicy.ownsProvider(APP, APP, "other;" + authority, true, true));
        assertFalse(LazyBinderPolicy.ownsProvider(APP, APP, authority + ".other", true, true));
        assertFalse(LazyBinderPolicy.ownsProvider(APP, "other", authority, true, true));
        assertFalse(LazyBinderPolicy.ownsProvider(APP, APP, authority, false, true));
        assertFalse(LazyBinderPolicy.ownsProvider(APP, APP, authority, true, false));
        assertFalse(LazyBinderPolicy.ownsProvider(APP, APP, null, true, true));
    }

    @Test public void sharedUidAndSecondaryProcessCannotStandInForProvider() {
        String[] pkgList = {"other", APP};
        assertTrue(LazyBinderPolicy.hosts(APP, UID, PROC, UID, PROC, PID, pkgList));
        assertFalse(LazyBinderPolicy.hosts(APP, UID, PROC, UID, APP, PID, pkgList));
        assertFalse(LazyBinderPolicy.hosts(APP, UID, PROC, UID, PROC, PID, new String[]{"other"}));
        assertFalse(LazyBinderPolicy.hosts(APP, UID, PROC, UID, PROC, PID, null));
        assertFalse(LazyBinderPolicy.hosts(APP, UID, PROC, UID + 1, PROC, PID, pkgList));
        assertFalse(LazyBinderPolicy.hosts(APP, UID, PROC, UID, PROC, 0, pkgList));
        assertFalse(LazyBinderPolicy.hosts(APP, 1000, PROC, 1000, PROC, PID, pkgList));
        assertFalse(LazyBinderPolicy.hosts(APP, 99001, PROC, 99001, PROC, PID, pkgList));
    }

    @Test public void missingOrLockedClientGetsNoAllowlistAndNoProviderCall() throws Exception {
        platform.current = null;
        assertFalse(sweep());
        assertFalse(policy.deliver(platform, APP, 0, UID, -1));
        assertEquals(0, platform.grants);
        assertEquals(0, platform.sends);
        platform.current = target(PID);
        assertTrue(sweep());
        assertEquals(1, platform.sends);
    }

    @Test public void lateProcessEventCanRecoverAnEarlyUidMiss() throws Exception {
        platform.current = null;
        assertFalse(policy.deliver(platform, APP, 0, UID, -1));
        platform.current = target(PID);
        assertTrue(policy.deliver(platform, APP, 0, UID, PID));
        assertEquals(1, platform.sends);
    }

    @Test public void staleCallbackCannotDeliverToANewPidOrUid() throws Exception {
        assertFalse(policy.deliver(platform, APP, 0, UID, PID + 1));
        assertFalse(policy.deliver(platform, APP, 0, UID + 1, PID));
        assertEquals(0, platform.grants);
        assertEquals(0, platform.sends);
    }

    @Test public void rechecksAfterTemporaryAllowlist() throws Exception {
        platform.onAllow = () -> platform.current = target(PID + 1);
        assertFalse(sweep());
        assertEquals(1, platform.grants);
        assertEquals(0, platform.sends);
        assertTrue(sweep());
    }

    @Test public void deathDuringLookupInvalidatesTheAttempt() throws Exception {
        platform.onAllow = () -> policy.died(UID, PID);
        assertFalse(sweep());
        assertEquals(0, platform.sends);
    }

    @Test public void failedProviderCallDoesNotPoisonTheNextAttempt() throws Exception {
        platform.success = false;
        assertFalse(sweep());
        platform.success = true;
        assertTrue(sweep());
        assertTrue(policy.deliver(platform, APP, 0, UID, PID));
        assertEquals(2, platform.sends);
    }

    @Test public void exceptionsReleaseInFlightState() throws Exception {
        platform.onAllow = () -> { throw new IllegalStateException(); };
        assertThrows(IllegalStateException.class, this::sweep);
        assertEquals(0, platform.sends);
        platform.onAllow = () -> {};
        assertTrue(sweep());
    }

    @Test public void deathDuringSendCannotMarkReusedPidDelivered() throws Exception {
        platform.onSend = () -> policy.died(UID, PID);
        assertTrue(sweep());
        platform.onSend = () -> {};
        assertTrue(sweep());
        assertEquals(2, platform.sends);
    }

    @Test public void serverRestartAndProcessDeathPermitFreshDelivery() throws Exception {
        assertTrue(sweep());
        assertTrue(sweep());
        assertEquals(1, platform.sends);
        policy.died(UID, PID);
        assertTrue(sweep());
        assertEquals(2, platform.sends);
        assertTrue(new LazyBinderPolicy(APP, MANAGER).deliver(platform, APP, 0, -1, -1));
        assertEquals(3, platform.sends);
    }

    @Test public void parallelSweepAndObserverDoNotDoubleSendOrLockDuringIpc() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        platform.onSend = () -> {
            started.countDown();
            try {
                assertTrue(resume.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException ex) {
                throw new AssertionError(ex);
            }
        };
        FutureTask<Boolean> first = new FutureTask<>(this::sweep);
        new Thread(first).start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertFalse(policy.deliver(platform, APP, 0, UID, PID));
        } finally {
            resume.countDown();
        }
        assertTrue(first.get(5, TimeUnit.SECONDS));
        assertEquals(1, platform.sends);
        assertEquals(1, platform.grants);
    }
}
