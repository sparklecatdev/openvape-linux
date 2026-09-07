package gg.vape.module.blatant.scaffold;

import gg.vape.config.ClientSettings;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventPostTick;
import gg.vape.event.impl.EventPreEntityUpdate;
import gg.vape.input.KeyBindingHelper;
import gg.vape.module.Mod;
import gg.vape.module.SubModule;
import gg.vape.module.blatant.Scaffold;
import gg.vape.rotation.RotationManager;
import gg.vape.utils.TimerUtil;
import gg.vape.value.BooleanValue;
import gg.vape.value.RandomValue;
import gg.vape.wrapper.impl.AxisAlignedBB;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.ForgeVersion;
import gg.vape.wrapper.impl.GameSettings;
import gg.vape.wrapper.impl.KeyBinding;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.MovementInput;
import gg.vape.wrapper.impl.WorldClient;
import java.util.List;

public class LegitScaffoldMode
extends SubModule<Scaffold> {
    private long sneakDelayMs;
    private boolean sneakKeyWasDown;
    private Scaffold scaffold;
    private final TimerUtil standDelayTimer;
    protected final BooleanValue requireSneak;
    private final RandomValue sneakDelay = RandomValue.createWithDescription(this, "Sneak delay", "#", "", 0.0, 100.0, 200.0, 500.0, 1.0, "Delay until standing after sneaking");
    private final TimerUtil edgeSneakTimer;
    private final TimerUtil logTimer;

    private static void logScaffold(String message) {
        System.out.println("[Vape][Scaffold][Legit] " + message);
    }

    private void logScaffoldThrottled(String message) {
        if (this.logTimer.hasTimeElapsed(250L)) {
            this.logTimer.reset();
            logScaffold(message);
        }
    }

    public boolean shouldScaffold(EntityPlayerSP player) {
        if (Minecraft.currentScreen().isNotNull()) {
            return false;
        }
        if (player == null || player.isNull()) {
            logScaffold("shouldScaffold: player is null; skipping");
            return false;
        }
        if (this.requireSneak.getEffectiveValue().booleanValue()) {
            KeyBinding sneakKey = Minecraft.gameSettings().d$src$Lgg_vape_wrapper_impl_KeyBinding_$adn2z0();
            if (sneakKey == null || sneakKey.isNull() || !ClientSettings.isPhysicalKeyDown(sneakKey)) {
                return false;
            }
        }
        if (player.S$src$Z$151gttj()) {
            return false;
        }
        if (this.scaffold.isPitchCheckEnabled() && (double)player.V() < this.scaffold.getPitchThreshold()) {
            return false;
        }
        return ((Scaffold)this.getParent()).canActivate();
    }


    public LegitScaffoldMode(Mod parent, String name) {
        super(parent, name);
        this.requireSneak = BooleanValue.create(this, "Require sneak", false, "Must be holding sneak to scaffold");
        this.scaffold = (Scaffold)this.getParent();
        this.edgeSneakTimer = new TimerUtil();
        this.standDelayTimer = new TimerUtil();
        this.logTimer = new TimerUtil();
        this.addValue(this.sneakDelay, this.requireSneak);
    }

    @Override
    public void onEnable() {
        this.sneakDelayMs = (long)this.sneakDelay.getRandomValue();
        logScaffold("Legit mode enabled");
    }

    @EventHandler
    public void onPreEntityUpdate(EventPreEntityUpdate eventPreEntityUpdate) {
        try {
            this.processPreEntityUpdate(eventPreEntityUpdate);
        }
        catch (Throwable error) {
            logScaffold("Exception in onPreEntityUpdate: " + error);
            error.printStackTrace(System.err);
        }
    }

    private void processPreEntityUpdate(EventPreEntityUpdate eventPreEntityUpdate) {
        boolean atEdge;
        if (!eventPreEntityUpdate.getEntity().equals(Minecraft.thePlayer())) {
            return;
        }
        String threadName = "Client thread";
        if (ForgeVersion.MC_1_16_5.d()) {
            threadName = "Render thread";
        }
        if (!Thread.currentThread().getName().equals(threadName)) {
            return;
        }
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player.isNull()) {
            logScaffold("Player is null; skipping tick");
            return;
        }
        WorldClient world = Minecraft.theWorld();
        if (world == null || world.isNull()) {
            logScaffold("World is null; skipping tick");
            return;
        }
        if (!this.shouldScaffold(player)) {
            return;
        }
        MovementInput movementInput = player.movementInput();
        if (movementInput == null || movementInput.isNull()) {
            logScaffold("Movement input is null; skipping tick");
            return;
        }
        GameSettings gameSettings = Minecraft.gameSettings();
        if (gameSettings == null || gameSettings.isNull()) {
            logScaffold("Game settings are null; skipping tick");
            return;
        }
        KeyBinding sneakKey = gameSettings.d$src$Lgg_vape_wrapper_impl_KeyBinding_$adn2z0();
        if (sneakKey == null || sneakKey.isNull()) {
            logScaffold("Sneak key binding is null; skipping tick");
            return;
        }
        this.sneakKeyWasDown = ClientSettings.isPhysicalKeyDown(sneakKey);
        boolean shouldSneak = false;
        float forwardInput = movementInput.D();
        if (RotationManager.INSTANCE.hasAdaptiveController()) {
            forwardInput = 0.0f;
            if (ClientSettings.isPhysicalKeyDown(gameSettings.Y())) {
                forwardInput += 1.0f;
            }
            if (ClientSettings.isPhysicalKeyDown(gameSettings.s())) {
                forwardInput -= 1.0f;
            }
        }
        atEdge = forwardInput <= 0.0f;
        if (forwardInput > 0.0f) {
            atEdge = false;
        }
        if (atEdge && player.b$src$Z$fqlxe4()) {
            AxisAlignedBB boundingBox;
            if (ForgeVersion.MC_1_8_9.d()) {
                boundingBox = player.R$src$Lgg_vape_wrapper_impl_AxisAlignedBB_$r19dfl();
            } else {
                AxisAlignedBB currentBox = player.R$src$Lgg_vape_wrapper_impl_AxisAlignedBB_$r19dfl();
                boundingBox = currentBox.copy();
            }
            double motionX = player.t();
            double offsetY = -1.0;
            double motionZ = player.T();
            AxisAlignedBB checkBox = boundingBox.expand(-0.2, 0.0, -0.2).k(motionX, offsetY, motionZ);
            List<Object> collisions = world.i(player, checkBox);
            if (collisions == null) {
                logScaffold("Collision list is null at edge; forcing sneak");
                shouldSneak = true;
            } else {
                int collisionCount = collisions.size();
                logScaffoldThrottled("Edge check collisions=" + collisionCount + " motionX=" + motionX + " motionZ=" + motionZ);
                if (collisionCount == 0) {
                    shouldSneak = true;
                }
            }
        }
        boolean skipTimerReset = false;
        if (!shouldSneak && !this.edgeSneakTimer.hasTimeElapsed(this.sneakDelayMs) && this.sneakDelayMs > 30L) {
            shouldSneak = true;
            skipTimerReset = true;
        }
        if (player.b$src$Z$fqlxe4()) {
            if (shouldSneak) {
                if (!player.P()) {
                    this.sneakDelayMs = (long)this.sneakDelay.getRandomValue();
                }
                KeyBindingHelper.setPressedAndTick(sneakKey, true);
                this.standDelayTimer.reset();
                if (!skipTimerReset) {
                    this.edgeSneakTimer.reset();
                }
                logScaffoldThrottled("sneak ON (atEdge=" + atEdge + " skipTimerReset=" + skipTimerReset + ")");
            } else if (this.requireSneak.getEffectiveValue().booleanValue()) {
                if (!this.standDelayTimer.hasTimeElapsed(1000L) && forwardInput < 0.0f) {
                    KeyBindingHelper.setPressedAndTick(sneakKey, false);
                    logScaffoldThrottled("sneak OFF (require-sneak stand delay)");
                }
            } else if (!this.sneakKeyWasDown) {
                KeyBindingHelper.setPressedAndTick(sneakKey, false);
                logScaffoldThrottled("sneak OFF (key released)");
            }
        }
    }

    @EventHandler
    public void onPostTick(EventPostTick eventPostTick) {
        try {
            this.processPostTick(eventPostTick);
        }
        catch (Throwable error) {
            logScaffold("Exception in onPostTick: " + error);
            error.printStackTrace(System.err);
        }
    }

    private void processPostTick(EventPostTick eventPostTick) {
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player == null || player.isNull()) {
            return;
        }
        if (!this.shouldScaffold(player)) {
            return;
        }
        GameSettings gameSettings = Minecraft.gameSettings();
        if (gameSettings == null || gameSettings.isNull()) {
            return;
        }
        KeyBinding sneakKey = gameSettings.d$src$Lgg_vape_wrapper_impl_KeyBinding_$adn2z0();
        if (sneakKey == null || sneakKey.isNull()) {
            return;
        }
        KeyBindingHelper.setPressedAndTick(sneakKey, this.sneakKeyWasDown);
    }
}
