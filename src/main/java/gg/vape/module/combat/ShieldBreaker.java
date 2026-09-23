package gg.vape.module.combat;

import gg.vape.event.Event;
import gg.vape.event.EventHandler;
import gg.vape.event.EventPriority;
import gg.vape.event.impl.EventKeyPress;
import gg.vape.event.impl.EventMouseButton;
import gg.vape.event.impl.EventPreTick;
import gg.vape.event.impl.SyntheticAttackRequestEvent;
import gg.vape.input.AttackKeyController;
import gg.vape.mapping.MappedClasses;
import gg.vape.module.Category;
import gg.vape.module.Mod;
import gg.vape.rotation.RotationManager;
import gg.vape.unmap.ItemLimitData;
import gg.vape.utils.ItemStackScoreUtil;
import gg.vape.utils.RotationUtil;
import gg.vape.value.BooleanValue;
import gg.vape.value.LimitValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityOtherPlayerMP;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.EnumHand;
import gg.vape.wrapper.impl.InventoryPlayer;
import gg.vape.wrapper.impl.ItemStack;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RayTraceResult;

public class ShieldBreaker extends Mod {
    private static final int MODULE_ID = -16732037;

    private final NumberValue swapDelay = NumberValue.create(this, "Swap delay", "#", "ticks",
            0.0, 0.0, 10.0, 1.0, "Delay between swapping to an axe and attacking");
    private final NumberValue swapBackDelay = NumberValue.create(this, "Swap back delay", "#", "ticks",
            1.0, 2.0, 10.0, 1.0, "Delay between attacking and swapping back to the original slot");
    private final BooleanValue doubleClick = BooleanValue.create(this, "Double click", false,
            "Attacks again immediately after breaking the shield to knock the target back");
    private final BooleanValue limitToItems = BooleanValue.create(this, "Limit to items", false,
            "ShieldBreaker functions only while holding selected items");
    private final LimitValue allowedItems = LimitValue.create(this, "shieldbreaker-alloweditems", "Allowed Items",
            LimitValue.ALLOW_LIST_COLOR, new ItemLimitData("swords"));
    private boolean active;
    private boolean waitingToAttack;
    private boolean releasePending;
    private int originalSlot = -1;
    private int axeSlot = -1;
    private int swapTicks;
    private int restoreTicks;

    public ShieldBreaker() {
        super("ShieldBreaker", MODULE_ID, Category.UTILITY,
                "Swaps to an axe when attacking a player with a raised shield");
        this.limitToItems.addDependentValues(this.allowedItems);
        this.limitToItems.setCompactListValue(this.allowedItems);
        this.addValue(this.swapDelay, this.swapBackDelay, this.doubleClick, this.limitToItems, this.allowedItems);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onKeyPress(EventKeyPress event) {
        if (event.isKeybinding(Minecraft.gameSettings().F()) && event.isDown()) {
            this.handleAttack(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onMouseButton(EventMouseButton event) {
        if (event.isKeybinding(Minecraft.gameSettings().F()) && event.isDown()) {
            this.handleAttack(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSyntheticAttack(SyntheticAttackRequestEvent event) {
        Mod source = event.getSource();
        if (source != this && !(source instanceof HitSwap) && !(source instanceof AutoMace)) {
            this.handleAttack(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTick(EventPreTick event) {
        EntityPlayerSP player = event.getThePlayer();
        if (this.releasePending) {
            AttackKeyController.releaseAttackKey();
            this.releasePending = false;
        }
        if (player.isNull()) {
            this.reset(null, false);
            return;
        }
        if (!this.active) {
            return;
        }
        if (!this.isStateValid(player)) {
            this.restoreSlot(player);
            this.reset(player, false);
            return;
        }
        if (this.waitingToAttack) {
            if (this.swapTicks++ >= this.swapDelay.getValue().intValue()) {
                this.attack();
                this.waitingToAttack = false;
                this.restoreTicks = 0;
            }
            return;
        }
        if (this.restoreTicks++ >= this.swapBackDelay.getValue().intValue()) {
            this.restoreSlot(player);
            this.reset(player, false);
        }
    }

    private void handleAttack(Event event) {
        if (event.isCanceled() || this.active || Minecraft.currentScreen().isNotNull()) {
            return;
        }
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player.isNull() || !this.canUseHeldItem(player) || !this.isAttackingRaisedShield()) {
            return;
        }
        InventoryPlayer inventory = player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6();
        int selectedSlot = inventory.v();
        if (this.isAxe(inventory.c(selectedSlot))) {
            if (this.doubleClick.getEffectiveValue()) {
                this.releasePending = AttackKeyController.requestSyntheticAttack(this);
            }
            return;
        }
        int foundAxeSlot = this.findAxeSlot(inventory);
        if (foundAxeSlot < 0) {
            return;
        }
        event.setCancelled(true);
        this.originalSlot = selectedSlot;
        this.axeSlot = foundAxeSlot;
        inventory.g(foundAxeSlot);
        this.active = true;
        this.waitingToAttack = true;
        this.swapTicks = 0;
        this.restoreTicks = 0;
        if (this.swapDelay.getValue().intValue() == 0) {
            this.attack();
            this.waitingToAttack = false;
        }
    }

    private void attack() {
        AttackKeyController.releaseAttackKey();
        this.releasePending = AttackKeyController.requestSyntheticAttack(this);
        if (this.doubleClick.getEffectiveValue() && this.releasePending) {
            AttackKeyController.releaseAttackKey();
            this.releasePending = AttackKeyController.requestSyntheticAttack(this);
        }
    }

    private boolean isStateValid(EntityPlayerSP player) {
        return Minecraft.currentScreen().isNull()
                && player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().v() == this.axeSlot
                && (!this.waitingToAttack || this.isAttackingRaisedShield());
    }

    private boolean canUseHeldItem(EntityPlayerSP player) {
        return !this.limitToItems.getEffectiveValue()
                || this.allowedItems.isValid(player.getHeldItemHand(), false);
    }

    private boolean isAttackingRaisedShield() {
        RayTraceResult rayTrace = RotationManager.INSTANCE.getExtendedReachRayTrace();
        if (rayTrace == null || !rayTrace.isEntityHit()) {
            return false;
        }
        Entity target = rayTrace.getEntity();
        if (target == null || target.isNull() || !target.isInstance(MappedClasses.lG)) {
            return false;
        }
        EntityOtherPlayerMP targetPlayer = new EntityOtherPlayerMP(target.getObject());
        EnumHand shieldHand = RotationUtil.q(targetPlayer);
        return shieldHand != null && RotationUtil.f(targetPlayer, shieldHand) >= 5.0f;
    }

    public boolean hasAxeInHotbar() {
        EntityPlayerSP player = Minecraft.thePlayer();
        return player.isNotNull()
                && this.findAxeSlot(player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6()) >= 0;
    }

    private int findAxeSlot(InventoryPlayer inventory) {
        for (int slot = 0; slot < 9; ++slot) {
            if (this.isAxe(inventory.c(slot))) {
                return slot;
            }
        }
        return -1;
    }

    private boolean isAxe(ItemStack stack) {
        return stack != null && stack.isNotNull() && stack.getItem().isNotNull()
                && ItemStackScoreUtil.T(stack.getItem());
    }

    private void restoreSlot(EntityPlayerSP player) {
        if (player == null || player.isNull() || this.originalSlot < 0 || this.axeSlot < 0) {
            return;
        }
        InventoryPlayer inventory = player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6();
        if (inventory.v() == this.axeSlot) {
            inventory.g(this.originalSlot);
        }
    }

    private void reset(EntityPlayerSP player, boolean restore) {
        if (restore) {
            this.restoreSlot(player);
        }
        if (this.releasePending) {
            AttackKeyController.releaseAttackKey();
        }
        this.active = false;
        this.waitingToAttack = false;
        this.releasePending = false;
        this.originalSlot = -1;
        this.axeSlot = -1;
        this.swapTicks = 0;
        this.restoreTicks = 0;
    }

    @Override
    public void onDisable() {
        this.reset(Minecraft.thePlayer(), true);
    }
}
