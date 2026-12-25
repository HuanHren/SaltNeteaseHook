package local.salt.netease.audio;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Shares one loader and cancels its I/O only after every waiter has left. */
public final class SingleFlight<K, V> implements AutoCloseable {
    public interface Loader<V> {
        V load(CancellationToken token) throws Exception;
    }

    private final Object lock = new Object();
    private final Executor executor;
    private final Map<K, Flight<V>> flights = new HashMap<>();
    private boolean closed;

    public SingleFlight(Executor executor) {
        if (executor == null) {
            throw new NullPointerException("executor == null");
        }
        this.executor = executor;
    }

    public V call(K key, Loader<V> loader, CancellationToken callerToken) throws Exception {
        if (key == null || loader == null || callerToken == null) {
            throw new NullPointerException("SingleFlight arguments are required");
        }
        callerToken.throwIfCancelled();
        Flight<V> flight;
        boolean schedule = false;
        synchronized (lock) {
            if (closed) {
                throw new IOException("SingleFlight is closed");
            }
            flight = flights.get(key);
            if (flight == null) {
                flight = new Flight<>();
                flights.put(key, flight);
                schedule = true;
            }
            flight.waiters++;
        }
        final Flight<V> callbackFlight = flight;
        AtomicBoolean released = new AtomicBoolean();
        CancellationToken.Registration cancellationRegistration = callerToken.onCancel(() -> {
            if (released.compareAndSet(false, true)) {
                release(key, callbackFlight);
            }
        });
        if (schedule) {
            final Flight<V> scheduledFlight = flight;
            try {
                executor.execute(() -> run(key, scheduledFlight, loader));
            } catch (RuntimeException e) {
                scheduledFlight.future.completeExceptionally(e);
                remove(key, scheduledFlight);
            }
        }
        try {
            while (true) {
                try {
                    return flight.future.get(50L, TimeUnit.MILLISECONDS);
                } catch (TimeoutException ignored) {
                    callerToken.throwIfCancelled();
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof Exception) {
                        throw (Exception) cause;
                    }
                    if (cause instanceof Error) {
                        throw (Error) cause;
                    }
                    throw new IOException(cause);
                } catch (java.util.concurrent.CancellationException e) {
                    callerToken.throwIfCancelled();
                    throw new IOException("Shared audio operation was cancelled", e);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while waiting for audio");
        } finally {
            cancellationRegistration.close();
            if (released.compareAndSet(false, true)) {
                release(key, flight);
            }
        }
    }

    private void run(K key, Flight<V> flight, Loader<V> loader) {
        try {
            flight.future.complete(loader.load(flight.cancellation));
        } catch (Throwable error) {
            flight.future.completeExceptionally(error);
        } finally {
            remove(key, flight);
        }
    }

    private void release(K key, Flight<V> flight) {
        boolean cancel = false;
        synchronized (lock) {
            if (flight.waiters > 0) {
                flight.waiters--;
            }
            if (flight.waiters == 0 && !flight.future.isDone()) {
                cancel = true;
            }
        }
        if (cancel) {
            flight.cancellation.cancel();
        }
    }

    private void remove(K key, Flight<V> flight) {
        synchronized (lock) {
            if (flights.get(key) == flight) {
                flights.remove(key);
            }
        }
    }

    boolean hasInFlight() {
        synchronized (lock) { return !flights.isEmpty(); }
    }

    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
            for (Flight<V> flight : flights.values()) {
                flight.cancellation.cancel();
                flight.future.cancel(false);
            }
            flights.clear();
        }
    }

    private static final class Flight<V> {
        private final CompletableFuture<V> future = new CompletableFuture<>();
        private final AudioCancellation cancellation = new AudioCancellation();
        private int waiters;
    }
}
