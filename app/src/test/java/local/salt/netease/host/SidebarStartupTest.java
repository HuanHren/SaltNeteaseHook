package local.salt.netease.host;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class SidebarStartupTest {
    private final SidebarStartup startup = new SidebarStartup();
    private final List<Runnable> queue = new ArrayList<>();
    private final List<String> events = new ArrayList<>();

    @Test public void verificationCompletedButMainMessageIsBehindActivityLaunch() throws Exception {
        Thread worker = new Thread(() -> startup.verified(() -> events.add("install"), queue::add));
        worker.start();
        worker.join();
        assertTrue(events.isEmpty());
        startup.onMainActivity();
        events.add("setContent");
        startup.onMainActivity();
        queue.forEach(Runnable::run);
        assertEquals(List.of("install", "setContent"), events);
    }

    @Test public void serviceOnlyProcessDoesNotInstallUiHooks() {
        startup.verified(() -> events.add("install"), queue::add);
        queue.forEach(Runnable::run);
        assertTrue(events.isEmpty());
        startup.onMainActivity();
        startup.onMainActivity();
        assertEquals(List.of("install"), events);
    }

    @Test public void lateVerificationInstallsOnceWithoutRecreatingTheFirstBody() {
        startup.onMainActivity();
        events.add("existing");
        startup.verified(() -> events.add("install"), queue::add);
        assertEquals(List.of("existing"), events);
        queue.forEach(Runnable::run);
        startup.onMainActivity();
        assertEquals(List.of("existing", "install"), events);
    }

    @Test public void absentVerificationCannotActivateEvenAfterRepeatedStarts() {
        for (int i = 0; i < 5; i++) startup.onMainActivity();
        assertTrue(queue.isEmpty());
        assertTrue(events.isEmpty());
    }

    @Test public void coldProviderCanFinishWithinBoundedBeforeContentWait() throws Exception {
        Thread worker = new Thread(() -> {
            try { Thread.sleep(30); } catch (InterruptedException e) { throw new AssertionError(e); }
            startup.verified(() -> events.add("install"), queue::add);
        });
        worker.start();
        assertTrue(startup.beforeContent(1000));
        events.add("setContent");
        worker.join();
        startup.onMainActivity();
        queue.forEach(Runnable::run);
        assertEquals(List.of("install", "setContent"), events);
    }

    @Test public void failedVerificationCompletesWithoutInstalling() {
        startup.unavailable();
        assertTrue(startup.beforeContent(1000));
        assertTrue(events.isEmpty());
    }

    @Test public void deadlineExpiresAndNeverWaitsAgainInSameProcess() {
        assertFalse(startup.beforeContent(0));
        assertFalse(startup.beforeContent(1000));
        startup.verified(() -> events.add("install"), queue::add);
        queue.forEach(Runnable::run);
        assertEquals(List.of("install"), events);
    }
}