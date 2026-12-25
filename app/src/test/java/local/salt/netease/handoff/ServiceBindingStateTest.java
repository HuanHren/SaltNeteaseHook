package local.salt.netease.handoff;

import org.junit.Test;
import static org.junit.Assert.*;

public class ServiceBindingStateTest {
    @Test public void disconnectPreservesFrameworkOwnedBindingUntilReconnect() {
        ServiceBindingState<Object> state = new ServiceBindingState<>();
        Object oldBinder = new Object(), newBinder = new Object();
        assertTrue(state.canBind());
        state.markBound(true);
        assertTrue(state.connect(oldBinder));
        assertTrue(state.disconnect(oldBinder));
        assertFalse(state.canBind()); // Android reconnects the original binding
        assertNull(state.current());
        assertTrue(state.connect(newBinder));
        assertSame(newBinder, state.current());
        assertFalse(state.connect(newBinder)); // duplicate callback is idempotent
    }

    @Test public void delayedOldBinderDeathCannotDisconnectReplacement() {
        ServiceBindingState<Object> state = new ServiceBindingState<>();
        Object oldBinder = new Object(), newBinder = new Object();
        state.markBound(true);
        state.connect(oldBinder);
        state.disconnect(oldBinder);
        state.connect(newBinder);
        assertFalse(state.disconnect(oldBinder));
        assertSame(newBinder, state.current());
    }

    @Test public void permanentBindingFailureRequiresExactlyOneUnbind() {
        ServiceBindingState<Object> state = new ServiceBindingState<>();
        state.markBound(true);
        assertTrue(state.takeBinding());
        assertFalse(state.takeBinding());
        assertTrue(state.canBind());
        assertFalse(state.connect(new Object())); // delayed callback after unbind
    }

    @Test public void failedBindDoesNotRequireUnbind() {
        ServiceBindingState<Object> state = new ServiceBindingState<>();
        state.markBound(false);
        assertTrue(state.canBind());
        assertFalse(state.takeBinding());
    }
}
