package gg.vape.forge;

import gg.vape.runtime.LinuxBootstrap;
import gg.vape.runtime.LinuxInputBridge;
import gg.vape.runtime.NativeBridge;
import gg.vape.Vape;
import gg.vape.event.impl.EventPreRenderTick;
import gg.vape.event.impl.EventPostRenderTick;
import gg.vape.module.none.ClientSettings;
import gg.vape.ui.click.GuiScreenNativeCallbackBridge;
import gg.vape.utils.render.shader.ShaderProgram;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLLoadCompleteEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

@Mod(modid = "openvape_linux", name = "OpenVape Linux", version = "4.21-linux",
        acceptedMinecraftVersions = "[1.8.9]", clientSideOnly = true,
        acceptableRemoteVersions = "*")
public final class OpenVapeForgeMod {
    private final boolean forgeCompat = LinuxBootstrap.isForgeCompat();
    private boolean attempted;
    private static volatile boolean running;
    private long lastFallbackTick;
    private boolean fallbackReported;

    public static boolean isRunning() { return running; }

    @Mod.EventHandler
    public void loadComplete(FMLLoadCompleteEvent event) {
        LinuxBootstrap.validateRuntime();
        FMLCommonHandler.instance().bus().register(this);
        System.out.println("[OpenVape Forge] Waiting for the first completed client tick");
    }

    @SubscribeEvent
    public void clientTick(TickEvent.ClientTickEvent event) {
        if (forgeCompat && running && event.phase == TickEvent.Phase.START) {
            LinuxInputBridge.pollFocus();
        }
        if (attempted || event.phase != TickEvent.Phase.END) return;
        attempted = true;
        try {
            LinuxBootstrap.validate();
            EmbeddedNativeBridge.load();
            NativeBridge.start();
            if (forgeCompat) {
                LinuxInputBridge.initializeFocus();
            } else {
                LinuxInputBridge.install();
            }
            running = true;
            System.out.println("[OpenVape Forge] Startup complete");
        } catch (Throwable error) {
            System.err.println("[OpenVape Forge] Startup failed; remove the mod and restart before retrying");
            error.printStackTrace();
            throw new IllegalStateException("OpenVape Forge startup failed", error);
        }
    }

    @SubscribeEvent
    public void keyInput(InputEvent.KeyInputEvent event) {
        if (forgeCompat && running) LinuxInputBridge.keyboardEvent();
    }

    @SubscribeEvent
    public void mouseInput(MouseEvent event) {
        if (forgeCompat && running && LinuxInputBridge.mouseEvent()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void renderTick(TickEvent.RenderTickEvent event) {
        if (!running) return;
        if (event.phase == TickEvent.Phase.START) {
            GuiScreenNativeCallbackBridge.beginForgeRenderFrame();
            return;
        }
        // Mixins/coremods may make EntityRenderer's JVMTI rewrite unverifiable.
        // Keep the regular path when it runs; supply the GUI callbacks only in
        // frames where that path was absent, after the game's renderer returns.
        if (GuiScreenNativeCallbackBridge.receivedRenderCallback()) return;
        if (!fallbackReported) {
            fallbackReported = true;
            System.out.println("[OpenVape Forge] Using Forge GUI render fallback");
        }
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        try {
            new EventPreRenderTick(event.renderTickTime).fire();
            ClientSettings settings = Vape.INSTANCE.getModManager().getMod(ClientSettings.class);
            long now = System.nanoTime();
            if (!settings.isInputEnabled() && now - lastFallbackTick >= 50000000L) {
                lastFallbackTick = now;
                settings.onTick();
            }
            new EventPostRenderTick(event.renderTickTime).fire();
        } finally {
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
            GL11.glMatrixMode(matrixMode);
            GL20.glUseProgram(program);
            ShaderProgram.setCurrentProgramId(-1);
        }
    }
}
