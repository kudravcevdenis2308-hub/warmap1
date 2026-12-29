package warmap;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

@Mod(value = "warmap", dist = Dist.CLIENT)
public class WarMap {
    static final KeyMapping KEY = new KeyMapping("Открыть карту WarMap",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, "WarMap");
    static final MapData DATA = new MapData();
    private int ticks;

    public WarMap(IEventBus modBus) {
        modBus.addListener(RegisterKeyMappingsEvent.class, e -> e.register(KEY));
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, this::tick);
        NeoForge.EVENT_BUS.addListener(RenderGuiEvent.Post.class, this::hud);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> DATA.close());
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        DATA.open(mc);
        ticks++;
        if (ticks % 2 == 0) DATA.scan(mc);
        if (ticks % 1200 == 0) DATA.save();
        while (KEY.consumeClick()) {
            if (mc.screen == null) mc.setScreen(new MapScreen());
        }
        if (ticks % 5 == 0 && DATA.hasWaypoint()) trail(mc);
    }

    /** Particles from the player towards the waypoint. */
    private void trail(Minecraft mc) {
        double px = mc.player.getX(), pz = mc.player.getZ();
        double dx = DATA.wayX - px, dz = DATA.wayZ - pz;
        double len = Math.sqrt(dx * dx + dz * dz);
        for (double d = 2; d < Math.min(len, 40); d += 1.5) {
            double x = px + dx / len * d, z = pz + dz / len * d;
            double y = mc.player.getY() + 0.3;
            if (!mc.level.dimensionType().hasCeiling()) {
                int ground = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z));
                if (Math.abs(ground - y) < 12) y = ground + 0.3;
            }
            mc.level.addParticle(ParticleTypes.END_ROD, x, y, z, 0, 0, 0);
        }
    }

    private void hud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || !DATA.hasWaypoint()) return;
        double dx = DATA.wayX - mc.player.getX(), dz = DATA.wayZ - mc.player.getZ();
        int dist = (int) Math.sqrt(dx * dx + dz * dz);
        float target = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float rel = Mth.wrapDegrees(target - mc.player.getYRot());
        String arrow = String.valueOf("↑↗→↘↓↙←↖".charAt(Math.floorMod(Math.round(rel / 45f), 8)));
        String text = arrow + " " + DATA.wayName + ": " + dist + " м";
        event.getGuiGraphics().drawCenteredString(mc.font, text,
                mc.getWindow().getGuiScaledWidth() / 2, 6, 0xFFFFE066);
    }
}
