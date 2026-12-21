package io.github.bogdanvelicu.kelpie.gametest.mixin;

import net.fabricmc.fabric.impl.client.gametest.threading.ThreadingImpl;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.concurrent.CompletableFuture;

/**
 * Tests only: closing a world cannot hang. Fabric's test runner lets client and server run in step, each waiting for the
 * other at the end of a tick. When a world closes, the client blocks until the server has run one more task; a server
 * that had just finished its tick was then waiting for the client, forever. Here the client keeps in step meanwhile.
 */
@Mixin(IntegratedServer.class)
public abstract class IntegratedServerMixin {
    @Redirect(method = "halt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/server/IntegratedServer;executeBlocking(Ljava/lang/Runnable;)V"))
    private void kelpieTest$inStep(IntegratedServer server, Runnable task) throws InterruptedException {
        if (ThreadingImpl.testThread == null || server.isSameThread()) {
            server.executeBlocking(task);
            return;
        }
        CompletableFuture<Void> done = server.submit(task);
        while (!done.isDone()) {
            ThreadingImpl.enterPhase(ThreadingImpl.PHASE_TEST);
            while (ThreadingImpl.testThread != null) {
                ThreadingImpl.CLIENT_SEMAPHORE.acquire();
                if (ThreadingImpl.taskToRun == null) {
                    break;
                }
                ThreadingImpl.taskToRun.run();
            }
            ThreadingImpl.enterPhase(ThreadingImpl.PHASE_TICK);
        }
        done.join();
    }
}
