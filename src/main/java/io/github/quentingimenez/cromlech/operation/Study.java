/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.world.CopiedScene;
import io.github.quentingimenez.cromlech.world.Scene;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * Something about many blocks, worked out beside the server, which only copies what is read and goes on with the game
 * meanwhile.
 */
public final class Study<T> {
    /** What to work out. It may not touch the world but through the scene. */
    @FunctionalInterface
    public interface Work<T> {
        T run(Scene scene) throws Refusal;
    }

    private static final int THREADS_TO_LOOK = 2;
    /** For what is only looked at. */
    public static final Executor LOOKS = threads("Cromlech preview ", THREADS_TO_LOOK);
    /** For the changes, which stop a place meanwhile: they do not wait for the previews. */
    public static final Executor WORKS = threads("Cromlech work ", 1);

    private final Executor beside;
    private final CopiedScene scene;
    private final int start;
    private final Work<T> work;
    private boolean isStarted = false;
    private final CompletableFuture<T> result = new CompletableFuture<>();
    private final Consumer<T> onEnd;
    private final Consumer<Refusal> onRefusal;

    private static Executor threads(String name, int count) {
        return Executors.newFixedThreadPool(count,
                Thread.ofPlatform().name(name, 1).daemon().priority(Thread.MIN_PRIORITY + 1).factory());
    }

    /**
     * @param beside
     *            where it is worked out
     * @param start
     *            the tick before which nothing is done
     * @param onCopy
     *            told each time before something of a chunk is read
     * @param onEnd
     *            told the result, on the thread of the server
     */
    public Study(Executor beside, ServerLevel level, int start, Consumer<ChunkPos> onCopy, Work<T> work,
            Consumer<T> onEnd, Consumer<Refusal> onRefusal) {
        this.scene = new CopiedScene(level, onCopy);
        this.beside = beside;
        this.start = start;
        this.work = work;
        this.onEnd = onEnd;
        this.onRefusal = onRefusal;
    }

    private void run() {
        try {
            result.complete(work.run(scene));
        } catch (CancellationException stopped) {
            result.cancel(false);
        } catch (Refusal refusal) {
            result.completeExceptionally(refusal);
        } catch (CopiedScene.Gone gone) {
            result.completeExceptionally(new NotLoaded(gone.getChunk()));
        } catch (RuntimeException | Error defect) {
            Cromlech.LOGGER.error("A large project cannot be worked out", defect);
            result.completeExceptionally(new Refusal("defect"));
        }
    }

    /** How many ticks ago it started. */
    public int age(int now) {
        return now - start;
    }

    /** Once a tick. Whether it is over. */
    public boolean tick(int now, long deadline) {
        if (now < start)
            return false;
        if (!isStarted) {
            isStarted = true;
            beside.execute(this::run);
        }
        scene.serve(deadline);
        if (!result.isDone())
            return false;
        if (result.isCancelled())
            return true;
        try {
            onEnd.accept(result.join());
        } catch (CompletionException refused) {
            onRefusal.accept((Refusal) refused.getCause());
        } catch (RuntimeException defect) {
            Cromlech.LOGGER.error("What was worked out cannot be used", defect);
            onRefusal.accept(new Refusal("defect"));
        }
        return true;
    }

    public void cancel() {
        scene.cancel();
        result.cancel(false);
    }
}
