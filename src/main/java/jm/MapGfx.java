package jm;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Движок карты как в JourneyMap: мир режется на регионы 128x128 блоков, каждый регион — готовая картинка (текстура).
 * Рисуем только видимые регионы: сдвиг и зум мгновенные, обновляются только изменившиеся регионы (в фоне).
 * 1 пиксель картинки = 1 блок, на экране рисуется в реальных пикселях (без крупных квадратов).
 */
public final class MapGfx {
    private MapGfx() {}

    static final int R = 128;

    static final class Reg {
        Identifier id;
        volatile boolean building, dead;
        boolean dirty = true;
        long lastBuild, lastUse;
    }

    static final Map<String, Map<Long, Reg>> layers = new HashMap<>();
    static Map<Long, Reg> regs = new HashMap<>();
    static String regKey = "";
    static int builtType = -1, frames, counter;
    static final ConcurrentLinkedQueue<Object[]> ready = new ConcurrentLinkedQueue<>();
    static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "atlasnova-map");
        t.setDaemon(true);
        return t;
    });

    static void trash(Reg r) {
        r.dead = true;
        if (r.id != null) Fx.trash.add(new Object[] {r.id, System.currentTimeMillis()});
        r.id = null;
    }

    static void resetAll() {
        for (Map<Long, Reg> m : layers.values()) for (Reg r : m.values()) trash(r);
        layers.clear();
        regs = layers.computeIfAbsent(regKey, k -> new HashMap<>());
    }

    /** Новый мир / выход из мира. */
    public static void reset() {
        resetAll();
    }

    static void select(String key, int type) {
        if (type != builtType) {
            builtType = type;
            resetAll();
        }
        if (!key.equals(regKey)) {
            regKey = key;
            regs = layers.computeIfAbsent(key, k -> new HashMap<>());
        }
    }

    /** Чанк пересканирован — регион нужно перерисовать. */
    public static void markDirty(int cx, int cz) {
        select(Data.curKey, Cfg.type);
        Reg r = regs.get(Data.key(Math.floorDiv(cx, 8), Math.floorDiv(cz, 8)));
        if (r != null) r.dirty = true;
    }

    static void queue(Reg r, int rx, int rz, long now) {
        r.building = true;
        r.dirty = false;
        r.lastBuild = now;
        final Map<Long, Data.Tile> m = Data.cur;
        final int type = Cfg.type;
        final boolean cave = Data.curKey.contains("#c");
        POOL.execute(() -> {
            try {
                int[] px = new int[R * R];
                Data.Sampler s = new Data.Sampler(m);
                boolean any = false;
                for (int j = 0; j < R; j++) {
                    for (int i = 0; i < R; i++) {
                        int c = Fx.texel(s, rx * R + i, rz * R + j, type);
                        if (c != 0) {
                            any = true;
                            if (cave) {
                                int rr = Math.min(255, (int) (((c >> 16) & 255) * 0.85f)), gg = Math.min(255, (int) (((c >> 8) & 255) * 0.92f)), bb = Math.min(255, (int) ((c & 255) * 1.08f));
                                c = (c & 0xFF000000) | (rr << 16) | (gg << 8) | bb;
                            }
                        }
                        px[j * R + i] = c;
                    }
                }
                if (!any) {
                    ready.add(new Object[] {r, null});
                    return;
                }
                BufferedImage im = new BufferedImage(R, R, BufferedImage.TYPE_INT_ARGB);
                im.setRGB(0, 0, R, R, px, 0, R);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                ImageIO.write(im, "png", bo);
                ready.add(new Object[] {r, bo.toByteArray()});
            } catch (Throwable e) {
                r.building = false;
            }
        });
    }

    static void pump(Minecraft mc) {
        for (int n = 0; n < 3; n++) {
            Object[] o = ready.poll();
            if (o == null) break;
            Reg r = (Reg) o[0];
            byte[] png = (byte[]) o[1];
            r.building = false;
            if (r.dead || png == null) continue;
            try {
                NativeImage ni = NativeImage.read(new ByteArrayInputStream(png));
                DynamicTexture t = new DynamicTexture(() -> "atlasnova region", ni);
                Identifier nid = Identifier.fromNamespaceAndPath("jmlite", "reg/" + (counter++));
                mc.getTextureManager().register(nid, t);
                if (r.id != null) Fx.trash.add(new Object[] {r.id, System.currentTimeMillis()});
                r.id = nid;
            } catch (Throwable e) {
                // пропускаем
            }
        }
        if (++frames % 240 == 0) {
            long now = System.currentTimeMillis();
            for (Map<Long, Reg> m : layers.values()) {
                m.values().removeIf(r -> {
                    if (now - r.lastUse > 20000 && !r.building) {
                        trash(r);
                        return true;
                    }
                    return false;
                });
            }
        }
    }

    /**
     * Рисует карту в прямоугольник GUI (gx, gy, gw, gh). Центр вида — блок (cx, cz), ppb — реальных пикселей на блок.
     * shape: 0 — прямоугольник, 1 — круг.
     */
    public static void draw(GuiGraphicsExtractor g, double cx, double cz, double ppb, int gx, int gy, int gw, int gh, int shape, int bg) {
        Minecraft mc = Minecraft.getInstance();
        double gs = mc.getWindow().getGuiScale();
        select(Data.curKey, Cfg.type);
        pump(mc);
        ArrayList<int[]> bands = new ArrayList<>();
        if (shape == 1) {
            for (int j = 0; j < gh; j += 2) {
                double dy = (j + 1.0 - gh / 2.0) / (gh / 2.0);
                double half = Math.sqrt(Math.max(0, 1 - dy * dy)) * gw / 2.0;
                int x0 = (int) Math.round(gx + gw / 2.0 - half), x1 = (int) Math.round(gx + gw / 2.0 + half);
                if (x1 > x0) bands.add(new int[] {x0, gy + j, x1, gy + Math.min(gh, j + 2)});
            }
        } else {
            bands.add(new int[] {gx, gy, gx + gw, gy + gh});
        }
        for (int[] b : bands) g.fill(b[0], b[1], b[2], b[3], bg);
        double cxr = (gx + gw / 2.0) * gs, cyr = (gy + gh / 2.0) * gs;
        double hx = gw * gs / ppb / 2 + 2, hz = gh * gs / ppb / 2 + 2;
        int rx0 = Math.floorDiv((int) Math.floor(cx - hx), R), rx1 = Math.floorDiv((int) Math.floor(cx + hx), R);
        int rz0 = Math.floorDiv((int) Math.floor(cz - hz), R), rz1 = Math.floorDiv((int) Math.floor(cz + hz), R);
        long now = System.currentTimeMillis();
        ArrayList<Object[]> vis = new ArrayList<>();
        for (int rz = rz0; rz <= rz1; rz++) {
            for (int rx = rx0; rx <= rx1; rx++) {
                long key = Data.key(rx, rz);
                Reg r = regs.get(key);
                if (r == null) {
                    r = new Reg();
                    regs.put(key, r);
                }
                r.lastUse = now;
                if (r.dirty && !r.building && now - r.lastBuild > 350) queue(r, rx, rz, now);
                if (r.id == null) continue;
                int x0 = (int) Math.floor(cxr + (rx * (double) R - cx) * ppb), x1 = (int) Math.floor(cxr + ((rx + 1) * (double) R - cx) * ppb);
                int y0 = (int) Math.floor(cyr + (rz * (double) R - cz) * ppb), y1 = (int) Math.floor(cyr + ((rz + 1) * (double) R - cz) * ppb);
                vis.add(new Object[] {r.id, x0, y0, x1 - x0, y1 - y0});
            }
        }
        float inv = (float) (1.0 / gs);
        for (int[] b : bands) {
            g.enableScissor(b[0], b[1], b[2], b[3]);
            g.pose().pushMatrix();
            g.pose().scale(inv, inv);
            for (Object[] v : vis) {
                g.blit(RenderPipelines.GUI_TEXTURED, (Identifier) v[0], (Integer) v[1], (Integer) v[2], 0f, 0f, (Integer) v[3], (Integer) v[4], R, R, R, R);
            }
            g.pose().popMatrix();
            g.disableScissor();
        }
        if (shape == 1) {
            for (int[] b : bands) {
                g.fill(b[0] - 2, b[1], b[0], b[3], 0xFF000000);
                g.fill(b[2], b[1], b[2] + 2, b[3], 0xFF000000);
            }
            if (!bands.isEmpty()) {
                int[] f = bands.get(0), l = bands.get(bands.size() - 1);
                g.fill(f[0], f[1] - 2, f[2], f[1], 0xFF000000);
                g.fill(l[0], l[3], l[2], l[3] + 2, 0xFF000000);
            }
        } else {
            Fx.frame(g, gx - 1, gy - 1, gw + 2, gh + 2, 0xFF000000);
            Fx.frame(g, gx - 2, gy - 2, gw + 4, gh + 4, 0xFF000000);
        }
    }
}
