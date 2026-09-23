package gg.vape.input;

import gg.vape.Vape;
import gg.vape.event.impl.EventTickBase;
import gg.vape.event.impl.SyntheticAttackRequestEvent;
import gg.vape.input.KeyBindingHelper;
import gg.vape.module.Mod;
import gg.vape.runtime.NativeBridge;
import gg.vape.wrapper.impl.ForgeVersion;
import gg.vape.wrapper.impl.KeyBinding;
import gg.vape.wrapper.impl.Minecraft;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class AttackKeyController {
    public static void releaseAttackKey() {
        if (AttackKeyController.shouldRunOnClientTick()) {
            EventTickBase.PRE_TICK_EXECUTOR.execute(AttackKeyController::releaseAttackKeyNow);
            return;
        }
        AttackKeyController.releaseAttackKeyNow();
    }

    private static void releaseAttackKeyNow() {
        KeyBinding attackKey = Minecraft.a_w3_0_S().F();
        KeyBindingHelper.updateKeyBinding(attackKey, false, false);
    }

    public static boolean requestSyntheticAttack(Mod module) {
        if (NativeBridge.isBadlion189Runtime()
                && !AttackKeyController.isClientThread()) {
            long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(1L);
            FutureTask<Boolean> task = new FutureTask<Boolean>(
                    () -> AttackKeyController.pressAttackBefore(
                            module, deadlineNanos));
            EventTickBase.PRE_TICK_EXECUTOR.execute(task);
            try {
                return task.get(2L, TimeUnit.SECONDS);
            }
            catch (InterruptedException exception) {
                task.cancel(false);
                Thread.currentThread().interrupt();
                return false;
            }
            catch (TimeoutException exception) {
                task.cancel(false);
                return false;
            }
            catch (ExecutionException exception) {
                Vape.logThrowable(exception.getCause());
                return false;
            }
        }
        if (AttackKeyController.shouldRunOnClientTick()) {
            EventTickBase.PRE_TICK_EXECUTOR.execute(
                    () -> AttackKeyController.requestSyntheticAttackNow(module));
            return true;
        }
        return AttackKeyController.requestSyntheticAttackNow(module);
    }

    private static boolean requestSyntheticAttackNow(Mod module) {
        if (!AttackKeyController.isAttackAllowed(module)) {
            return false;
        }
        AttackKeyController.pressAttackKeyNow();
        return true;
    }

    private static boolean pressAttackBefore(Mod module, long deadlineNanos) {
        if (System.nanoTime() >= deadlineNanos
                || !AttackKeyController.isAttackAllowed(module)
                || System.nanoTime() >= deadlineNanos) {
            return false;
        }
        AttackKeyController.pressAttackKeyNow();
        return true;
    }

    private static boolean isAttackAllowed(Mod module) {
        return !new SyntheticAttackRequestEvent(module).fire();
    }

    private static boolean isClientThread() {
        return Thread.currentThread().equals(
                EventTickBase.PRE_TICK_EXECUTOR.getOwnerThread());
    }

    public static void pressAttackKey() {
        if (AttackKeyController.shouldRunOnClientTick()) {
            EventTickBase.PRE_TICK_EXECUTOR.execute(AttackKeyController::pressAttackKeyNow);
            return;
        }
        AttackKeyController.pressAttackKeyNow();
    }

    private static void pressAttackKeyNow() {
        KeyBindingHelper.updateKeyBinding(Minecraft.a_w3_0_S().F(), true, true);
    }

    private static boolean shouldRunOnClientTick() {
        if (!ForgeVersion.MC_26_2.d()) {
            return false;
        }
        Thread ownerThread = EventTickBase.PRE_TICK_EXECUTOR.getOwnerThread();
        return ownerThread == null || !Thread.currentThread().equals(ownerThread);
    }
}
