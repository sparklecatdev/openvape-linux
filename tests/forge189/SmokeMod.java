package porttest;

import java.lang.reflect.Method;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLLoadCompleteEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/** Test-only mod. Run solely in a fresh game directory with no account files. */
@Mod(modid="port_smoke", name="Port startup smoke test", version="1",
        dependencies="required-after:openvape_linux", clientSideOnly=true,
        acceptedMinecraftVersions="[1.8.9]")
public final class SmokeMod {
    private boolean worldStarted, guiOpened;
    private int ticks, frames;
    private Object game;
    private Class<?> minecraft;

    @Mod.EventHandler public void load(FMLLoadCompleteEvent event) {
        FMLCommonHandler.instance().bus().register(this);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void render(TickEvent.RenderTickEvent event) throws Exception {
        if (guiOpened && event.phase == TickEvent.Phase.END) {
            frames++;
            if (frames == 40) {
                Object framebuffer = minecraft.getMethod("func_147110_a").invoke(game);
                int width = minecraft.getField("field_71443_c").getInt(game);
                int height = minecraft.getField("field_71440_d").getInt(game);
                Class.forName("net.minecraft.util.ScreenShotHelper").getMethod("func_148260_a",
                        java.io.File.class, int.class, int.class, framebuffer.getClass())
                        .invoke(null, new java.io.File("/test/game"), width, height, framebuffer);
                System.out.println("[Port smoke] GUI screenshot saved");
            }
        }
    }
    @SuppressWarnings({"unchecked", "rawtypes"})
    @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) throws Exception {
        if (event.phase != TickEvent.Phase.END ||
                !((Boolean)Class.forName("gg.vape.forge.OpenVapeForgeMod")
                    .getMethod("isRunning").invoke(null))) return;
        if (!worldStarted) {
            worldStarted=true;
            minecraft=Class.forName("net.minecraft.client.Minecraft");
            game=minecraft.getMethod("func_71410_x").invoke(null);
            Class<?> settings=Class.forName("net.minecraft.world.WorldSettings");
            Class<?> gameType=Class.forName("net.minecraft.world.WorldSettings$GameType");
            Class<?> worldType=Class.forName("net.minecraft.world.WorldType");
            Object flat=worldType.getField("field_77138_c").get(null);
            Object creative=Enum.valueOf((Class)gameType,"CREATIVE");
            Object config=settings.getConstructor(long.class,gameType,boolean.class,boolean.class,worldType)
                    .newInstance(1L,creative,false,false,flat);
            System.out.println("[Port smoke] Starting fresh singleplayer world");
            minecraft.getMethod("func_71371_a",String.class,String.class,settings)
                    .invoke(game,"PortSmoke","Port smoke test",config);
            return;
        }
        Object player=minecraft.getField("field_71439_g").get(game);
        if (player==null) return;
        Method displayName=player.getClass().getMethod("func_145748_c_");
        if (displayName.invoke(player)==null || displayName.invoke(player)==null)
            throw new AssertionError("player display name");
        if (++ticks==30) {
            minecraft.getMethod("func_147108_a", Class.forName("net.minecraft.client.gui.GuiScreen"))
                    .invoke(game, new Object[] { null });
            Object vape=Class.forName("gg.vape.Vape").getField("INSTANCE").get(null);
            Object manager=vape.getClass().getMethod("getModManager").invoke(vape);
            Object gui=manager.getClass().getMethod("getMod",Class.class)
                    .invoke(manager,Class.forName("gg.vape.module.none.ClientSettings"));
            gui.getClass().getMethod("toggle").invoke(gui);
            System.out.println("[Port smoke] GUI input enabled="
                    + gui.getClass().getMethod("isInputEnabled").invoke(gui));
            Object stack = gui.getClass().getMethod("getActiveStack").invoke(gui);
            java.util.List<?> frames = (java.util.List<?>)gui.getClass().getMethod("getAllFrames").invoke(null);
            int visible = 0;
            for (Object frame : frames) {
                if ((Boolean)frame.getClass().getMethod("V$src$Z$1xhop3l").invoke(frame)) visible++;
            }
            System.out.println("[Port smoke] GUI stack=" + stack.getClass().getName()
                    + ", total frames=" + frames.size() + ", visible frames=" + visible);
            guiOpened=true;
            System.out.println("[Port smoke] Player name callbacks passed; GUI opened");
        }
        if (ticks>=100 && frames>=5) {
            System.out.println("[Port smoke] PASS: world ticks="+ticks+", GUI render frames="+frames);
            minecraft.getMethod("func_71400_g").invoke(game);
        }
    }
}
