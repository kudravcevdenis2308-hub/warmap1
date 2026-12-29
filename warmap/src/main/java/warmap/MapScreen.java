package warmap;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public class MapScreen extends Screen {
    private static double scale = 0.5; // screen pixels per block
    private double camX, camZ;
    private EditBox seedBox;
    private final List<SeedFinder.Found> visible = new ArrayList<>();

    public MapScreen() { super(Component.literal("WarMap")); }

    @Override
    protected void init() {
        if (seedBox == null) center();
        seedBox = new EditBox(font, 6, height - 24, 150, 18, Component.literal("seed"));
        seedBox.setMaxLength(64);
        seedBox.setHint(Component.literal("Сид мира"));
        if (WarMap.DATA.seed != null) seedBox.setValue(String.valueOf(WarMap.DATA.seed));
        addRenderableWidget(seedBox);
        addRenderableWidget(Button.builder(Component.literal("Применить"), b -> WarMap.DATA.setSeed(seedBox.getValue()))
                .bounds(160, height - 25, 70, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Убрать метку"), b -> WarMap.DATA.clearWaypoint())
                .bounds(234, height - 25, 90, 20).build());
    }

    private void center() {
        camX = minecraft.player.getX();
        camZ = minecraft.player.getZ();
    }

    private int sx(double x) { return (int) Math.round(width / 2.0 + (x - camX) * scale); }
    private int sz(double z) { return (int) Math.round(height / 2.0 + (z - camZ) * scale); }
    private double wx(double x) { return camX + (x - width / 2.0) / scale; }
    private double wz(double z) { return camZ + (z - height / 2.0) / scale; }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, 0xFF10130F);
        var data = WarMap.DATA;
        int cell = 3;
        for (int px = 0; px < width; px += cell) {
            for (int py = 0; py < height; py += cell) {
                int x = (int) Math.floor(wx(px + 1)), z = (int) Math.floor(wz(py + 1));
                int[] seen = data.chunks.get(ChunkPos.asLong(x >> 4, z >> 4));
                int color = 0;
                if (seen != null) color = seen[((z & 15) / 4) * 4 + (x & 15) / 4];
                else if (data.finder != null) color = data.finder.color(x >> 4, z >> 4);
                if (color != 0) g.fill(px, py, px + cell, py + cell, color);
            }
        }
        drawStructures(g);
        if (data.hasWaypoint()) {
            line(g, sx(minecraft.player.getX()), sz(minecraft.player.getZ()), sx(data.wayX), sz(data.wayZ));
            marker(g, sx(data.wayX), sz(data.wayZ), 0xFFFF3030, "X");
        }
        marker(g, sx(minecraft.player.getX()), sz(minecraft.player.getZ()), 0xFFFFFFFF, "Я");

        g.fill(0, 0, width, 14, 0xAA000000);
        g.drawString(font, "X " + (int) wx(mx) + "  Z " + (int) wz(my)
                + "   колесо: масштаб, ЛКМ: двигать, ПКМ: метка, R: к себе", 4, 3, 0xFFFFFFFF);
        if (data.finder == null) {
            g.drawString(font, data.seed == null ? "Введи сид, чтобы видеть постройки" : "Постройки только в обычном мире",
                    6, height - 36, 0xFFFFE066);
        }
        for (var f : visible) {
            if (Math.abs(mx - sx(f.x())) < 6 && Math.abs(my - sz(f.z())) < 6) {
                g.renderTooltip(font, Component.literal(f.kind().name() + " (" + f.x() + ", " + f.z() + ")"), mx, my);
                break;
            }
        }
    }

    private void drawStructures(GuiGraphics g) {
        visible.clear();
        var finder = WarMap.DATA.finder;
        if (finder == null) return;
        for (var kind : SeedFinder.KINDS) {
            int spacing = kind.placement().spacing();
            int x0 = Math.floorDiv((int) wx(0) >> 4, spacing), x1 = Math.floorDiv((int) wx(width) >> 4, spacing);
            int z0 = Math.floorDiv((int) wz(0) >> 4, spacing), z1 = Math.floorDiv((int) wz(height) >> 4, spacing);
            if ((long) (x1 - x0 + 1) * (z1 - z0 + 1) > 600) continue; // zoomed out too far
            for (int rx = x0; rx <= x1; rx++) {
                for (int rz = z0; rz <= z1; rz++) {
                    var f = finder.structure(kind, rx * spacing, rz * spacing);
                    if (f == null) continue;
                    visible.add(f);
                    marker(g, sx(f.x()), sz(f.z()), kind.color(), kind.icon());
                }
            }
        }
    }

    private void marker(GuiGraphics g, int x, int y, int color, String letter) {
        g.fill(x - 6, y - 6, x + 6, y + 6, 0xFF000000);
        g.fill(x - 5, y - 5, x + 5, y + 5, color);
        g.drawCenteredString(font, letter, x, y - 4, color == 0xFFFFFFFF ? 0xFF000000 : 0xFFFFFFFF);
    }

    private void line(GuiGraphics g, int x0, int y0, int x1, int y1) {
        int steps = Math.min(2000, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
        for (int i = 0; i <= steps; i += 3) {
            int x = x0 + (x1 - x0) * i / Math.max(1, steps), y = y0 + (y1 - y0) * i / Math.max(1, steps);
            g.fill(x - 1, y - 1, x + 1, y + 1, 0xFFFFE066);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (button != 1) return false;
        for (var f : visible) {
            if (Math.abs(mx - sx(f.x())) < 7 && Math.abs(my - sz(f.z())) < 7) {
                WarMap.DATA.setWaypoint(f.x(), f.z(), f.kind().name());
                return true;
            }
        }
        WarMap.DATA.setWaypoint(wx(mx), wz(my), "Метка");
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (button == 0) {
            camX -= dx / scale;
            camZ -= dy / scale;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        scale = Math.max(0.04, Math.min(4, scale * (sy > 0 ? 1.25 : 0.8)));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (!seedBox.isFocused()) {
            if (key == GLFW.GLFW_KEY_R) { center(); return true; }
            if (WarMap.KEY.matches(key, scan)) { onClose(); return true; }
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
