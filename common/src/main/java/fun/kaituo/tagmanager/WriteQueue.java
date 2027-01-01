package fun.kaituo.tagmanager;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Serializes load, change, save and notification for each player without blocking a server thread. */
final class WriteQueue<K> {
    private final Map<K, CompletableFuture<Void>> tails = new HashMap<>();

    <T> CompletableFuture<T> submit(K id, Supplier<CompletableFuture<T>> operation) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        CompletableFuture<Void> previous;
        synchronized (tails) {
            previous = tails.put(id, done);
        }
        if (previous == null) previous = CompletableFuture.completedFuture(null);
        return previous.thenCompose(ignored -> operation.get()).whenComplete((result, failure) -> {
            synchronized (tails) {
                tails.remove(id, done);
            }
            // Failed saves must not prevent later commands from running.
            done.complete(null);
        });
    }

    /** A delete must wait for already-started assignments before searching storage. */
    CompletableFuture<Void> pending() {
        synchronized (tails) {
            return CompletableFuture.allOf(tails.values().toArray(CompletableFuture[]::new));
        }
    }
}
