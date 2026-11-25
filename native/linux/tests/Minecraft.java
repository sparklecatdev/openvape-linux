package net.minecraft.client;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import gg.vape.runtime.NativeBridge;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

public final class Minecraft {
    private static final Minecraft INSTANCE = new Minecraft();
    private static final LinkedBlockingQueue<FutureTask<?>> TASKS = new LinkedBlockingQueue<FutureTask<?>>();
    public static Minecraft getMinecraft() { return INSTANCE; }
    public FutureTask<?> addScheduledTask(Runnable task) {
        FutureTask<?> future = new FutureTask<Object>(task, null);
        TASKS.add(future);
        return future;
    }
    public void runTick() {
        while (Mouse.next()) { Mouse.gameEvents++; }
        while (Keyboard.next()) { Keyboard.gameEvents++; }
    }
    public static void loop() throws Exception {
        FutureTask<?> task = TASKS.take();
        task.run();
        task.get();
        // JVMTI redefinitions take effect on the next invocation, not the
        // already active frame which scheduled the change.
        INSTANCE.runTick();
        NativeBridge.verify();
        System.out.println("FIXTURE_PASSED");
    }
}
