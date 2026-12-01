package jm;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;

/** Миникарта + маяки меток на экране + большая карта + призрак-камера. */
public final class UI {
    private UI() {}

    static String d1(double v) {
        return String.valueOf(Math.round(v * 10) / 10.0);
    }

    // =====================================================================
    //          ПРИЗРАК: свободная камера (мышь крутит как обычно)
    // =====================================================================
    public static boolean ghostOn;
    static Entity ghostCam;
    static double gX, gY, gZ, gPX, gPY, gPZ;

    public static void ghostBegin() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (!ghostOn || ghostCam == null) {
            ghostCam = new net.minecraft.world.entity.Marker(EntityTypes.MARKER, mc.level);
            gX = mc.player.getX();
            gY = mc.player.getEyeY();
            gZ = mc.player.getZ();
            gPX = gX;
            gPY = gY;
            gPZ = gZ;
        }
        ghostOn = true;
        ghostFrame(mc, 1f);
        mc.setCameraEntity(ghostCam);
    }

    public static void ghostEnd() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.setCameraEntity(mc.player);
        ghostOn = false;
        ghostCam = null;
    }

    /** Каждый кадр: камера-призрак стоит в интерполированной позиции, смотрит туда же, куда игрок. */
    public static void ghostFrame(Minecraft mc, float pt) {
        if (!ghostOn || ghostCam == null || mc.player == null) return;
        double x = gPX + (gX - gPX) * pt, y = gPY + (gY - gPY) * pt, z = gPZ + (gZ - gPZ) * pt;
        ghostCam.setPos(x, y - ghostCam.getEyeHeight(), z);
        ghostCam.setYRot(mc.player.getYRot());
        ghostCam.setXRot(mc.player.getXRot());
        ghostCam.setOldPosAndRot();
    }

    /** Раз в тик: полёт сквозь блоки. Область 100x100 вокруг игрока, по высоте +-15. */
    public static void ghostStep(Minecraft mc, boolean w, boolean a, boolean s, boolean d, boolean up, boolean dn, boolean fast) {
        gPX = gX;
        gPY = gY;
        gPZ = gZ;
        double yw = Math.toRadians(mc.player.getYRot()), pc = Math.toRadians(mc.player.getXRot());
        double sy = Math.sin(yw), cy = Math.cos(yw), sp = Math.sin(pc), cp = Math.cos(pc);
        double fx = -sy * cp, fy = -sp, fz = cy * cp, rx = -cy, rz = -sy;
        double mx = 0, my = 0, mz = 0;
        if (w) { mx += fx; my += fy; mz += fz; }
        if (s) { mx -= fx; my -= fy; mz -= fz; }
        if (d) { mx += rx; mz += rz; }
        if (a) { mx -= rx; mz -= rz; }
        if (up) my += 1;
        if (dn) my -= 1;
        double v = 0.45 * (fast ? 4 : 1);
        gX += mx * v;
        gY += my * v;
        gZ += mz * v;
        double px = mc.player.getX(), py = mc.player.getY(), pz = mc.player.getZ();
        gX = Math.max(px - 50, Math.min(px + 50, gX));
        gZ = Math.max(pz - 50, Math.min(pz + 50, gZ));
        gY = Math.max(py - 15, Math.min(py + 16.6, gY));
        if (!Jm.under) {
            int hs = mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(gX), (int) Math.floor(gZ));
            gY = Math.max(gY, hs + 0.5);
        }
    }

    public static void ghostMarker(Minecraft mc) {
        Data.Marker m = new Data.Marker();
        m.x = (int) Math.floor(gX);
        m.y = (int) Math.floor(gY);
        m.z = (int) Math.floor(gZ);
        m.dim = Data.dim;
        m.color = PRESET[Data.markers.size() % PRESET.length];
        mc.gui.setScreen(new MapScreen(m));
    }

    // =====================================================================
    //                 HUD: миникарта + маяки меток в мире
    // =====================================================================
    static final Fx.MapTex miniTex = new Fx.MapTex();
    static int mSig = Integer.MIN_VALUE, mScan = -1;
    static long mT;

    public static void hud(GuiGraphicsExtractor g, DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        float pt = dt.getGameTimeDeltaPartialTick(true);
        ghostFrame(mc, pt);
        if (mc.gui.screen() instanceof MapScreen) return;
        Fx.flushTrash();
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
        if (Cfg.beacons) {
            try {
                beacons(g, mc, pt, sw, sh);
            } catch (Throwable e) {
                // не ломаем HUD
            }
        }
        try {
            pathArrows(g, mc, pt, sw, sh);
        } catch (Throwable e) {
            // не ломаем HUD
        }
        if (ghostOn) {
            String h1 = "ПРИЗРАК:  WASD, Space/C — лететь сквозь блоки,  Shift — быстрее";
            String h2 = "Enter — поставить метку здесь,  J — выйти  (область 100x100, вверх и вниз по 15)";
            g.fill(0, sh - 92, sw, sh - 66, 0x80000000);
            Fx.ts(g, h1, (sw - Fx.w(h1)) / 2, sh - 88, 0xFFFFFFFF);
            Fx.ts(g, h2, (sw - Fx.w(h2)) / 2, sh - 77, 0xFFCCCCCC);
        }
        if (!Cfg.mini) return;
        double gs = mc.getWindow().getGuiScale();
        int base = new int[] {96, 128, 160}[Cfg.size];
        int pw = Cfg.shape == 2 ? base * 3 / 2 : base, ph = Cfg.shape == 2 ? base * 2 / 3 : base;
        int m = 6;
        int x = (Cfg.corner == 0 || Cfg.corner == 2) ? m : sw - pw - m;
        int y = Cfg.corner < 2 ? m + (Cfg.corner == 1 ? 24 : 0) : sh - ph - 44;
        double[] vb = {64, 128, 192, 256};
        double ppb = pw * gs / vb[Math.max(0, Math.min(3, Cfg.zoom))];
        double k = ppb / gs;
        Entity cam = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
        double cxp = cam.getX(), czp = cam.getZ();
        MapGfx.draw(g, cxp, czp, ppb, x, y, pw, ph, Cfg.shape == 1 ? 1 : 0, Fx.BG[Cfg.type]);
        if (Cfg.mobs) {
            for (Jm.MobPt o : Jm.mobs) {
                int mx = (int) Math.round(x + pw / 2.0 + (o.x - cxp) * k), my = (int) Math.round(y + ph / 2.0 + (o.z - czp) * k);
                if (!inShape(mx - x, my - y, pw, ph, Cfg.shape)) continue;
                Fx.drawHead(g, o.type, mx, my, o.hostile, 10);
            }
        }
        if (Cfg.markers) {
            for (Data.Marker mk : Data.markers) {
                if (!mk.dim.equals(Data.dim)) continue;
                int mx = (int) Math.round(x + pw / 2.0 + (mk.x + 0.5 - cxp) * k), my = (int) Math.round(y + ph / 2.0 + (mk.z + 0.5 - czp) * k);
                if (!inShape(mx - x, my - y, pw, ph, Cfg.shape)) continue;
                Fx.ICONS[mk.icon % Fx.ICONS.length].draw(g, mx - 4, my - 4, 1, 0xFF000000 | mk.color);
            }
        }
        int px = x + pw / 2, py = y + ph / 2;
        double yaw = Math.toRadians(cam.getYRot());
        Fx.line(g, px, py, px + (int) (-Math.sin(yaw) * 7), py + (int) (Math.cos(yaw) * 7), 0xFFFFFFFF, 2);
        g.fill(px - 2, py - 2, px + 2, py + 2, 0xFF000000);
        g.fill(px - 1, py - 1, px + 1, py + 1, 0xFFFFFFFF);
        if (Jm.under) Fx.ts(g, "Пещеры", x + 4, y + 4, 0xFF9FD8FF);
        if (Cfg.coords) {
            String s = (int) Math.floor(cxp) + " " + (int) cam.getY() + " " + (int) Math.floor(czp);
            Fx.ts(g, s, x + (pw - Fx.w(s)) / 2, y + ph + 3, 0xFFFFFFFF);
        }
    }

    static boolean inShape(int rx, int ry, int pw, int ph, int shape) {
        if (rx < 0 || ry < 0 || rx >= pw || ry >= ph) return false;
        if (shape != 1) return true;
        double dx = (rx - pw / 2.0) / (pw / 2.0), dy = (ry - ph / 2.0) / (ph / 2.0);
        return dx * dx + dy * dy <= 1.0;
    }

    /** Проекция точки мира на экран. b = {fx,fy,fz, rx,rz, ux,uy,uz}. Возвращает {x, y, глубина} или null. */
    static double[] proj(double px, double py, double pz, Vec3 ep, double[] b, double tanH, double asp, int sw, int sh) {
        double dx = px - ep.x, dy = py - ep.y, dz = pz - ep.z;
        double zc = dx * b[0] + dy * b[1] + dz * b[2];
        if (zc < 0.1) return null;
        double xc = dx * b[3] + dz * b[4];
        double yc = dx * b[5] + dy * b[6] + dz * b[7];
        double sx = sw / 2.0 + (xc / (zc * tanH * asp)) * sw / 2.0;
        double sy = sh / 2.0 - (yc / (zc * tanH)) * sh / 2.0;
        return new double[] {sx, sy, zc};
    }

    /** Путь: стрелки прямо на нужных блоках мира (впереди по маршруту). Пройденные скрыты, при возврате снова видны. */
    static void pathArrows(GuiGraphicsExtractor g, Minecraft mc, float pt, int sw, int sh) {
        Data.Path3 p = Data.path;
        if (p == null || p.x.length < 2 || !p.dim.equals(Data.dim)) return;
        Entity cam = mc.getCameraEntity();
        if (cam == null) return;
        Vec3 ep = cam.getEyePosition(pt);
        double yw = Math.toRadians(cam.getViewYRot(pt)), pc = Math.toRadians(cam.getViewXRot(pt));
        double sy = Math.sin(yw), cy = Math.cos(yw), sp = Math.sin(pc), cp = Math.cos(pc);
        double[] b = {-sy * cp, -sp, cy * cp, -cy, -sy, -sy * sp, cp, cy * sp};
        double tanH = Math.tan(Math.toRadians(mc.options.fov().get()) / 2.0), asp = sw / (double) sh;
        int best = Math.max(0, Math.min(p.x.length - 1, Data.pathBest));
        for (int i = best + 1; i < Math.min(p.x.length - 1, best + 45); i += 2) {
            double[] a = proj(p.x[i] + 0.5, p.y[i] + 0.03, p.z[i] + 0.5, ep, b, tanH, asp, sw, sh);
            double[] n = proj(p.x[i + 1] + 0.5, p.y[i + 1] + 0.03, p.z[i + 1] + 0.5, ep, b, tanH, asp, sw, sh);
            if (a == null || n == null) continue;
            if (a[0] < -20 || a[0] > sw + 20 || a[1] < -20 || a[1] > sh + 20) continue;
            double dx = n[0] - a[0], dy = n[1] - a[1], len = Math.sqrt(dx * dx + dy * dy);
            if (len < 0.5) continue;
            dx /= len;
            dy /= len;
            double s = Math.max(4, Math.min(16, 140 / a[2]));
            double ppx = -dy, ppy = dx;
            int tx = (int) (a[0] + dx * s), ty = (int) (a[1] + dy * s);
            int lx = (int) (a[0] - dx * s * 0.6 + ppx * s * 0.8), ly = (int) (a[1] - dy * s * 0.6 + ppy * s * 0.8);
            int rx = (int) (a[0] - dx * s * 0.6 - ppx * s * 0.8), ry = (int) (a[1] - dy * s * 0.6 - ppy * s * 0.8);
            Fx.line(g, tx, ty, lx, ly, 0xFF000000, 4);
            Fx.line(g, tx, ty, rx, ry, 0xFF000000, 4);
            Fx.line(g, tx, ty, lx, ly, 0xFFFFD040, 2);
            Fx.line(g, tx, ty, rx, ry, 0xFFFFD040, 2);
        }
    }

    /** Маяки меток: луч вверх, значок, название и расстояние — прямо поверх мира. */
    static void beacons(GuiGraphicsExtractor g, Minecraft mc, float pt, int sw, int sh) {
        Entity cam = mc.getCameraEntity();
        if (cam == null || Data.markers.isEmpty()) return;
        Vec3 ep = cam.getEyePosition(pt);
        double yw = Math.toRadians(cam.getViewYRot(pt)), pc = Math.toRadians(cam.getViewXRot(pt));
        double sy = Math.sin(yw), cy = Math.cos(yw), sp = Math.sin(pc), cp = Math.cos(pc);
        double[] b = {-sy * cp, -sp, cy * cp, -cy, -sy, -sy * sp, cp, cy * sp};
        double tanH = Math.tan(Math.toRadians(mc.options.fov().get()) / 2.0), asp = sw / (double) sh;
        for (Data.Marker m : Data.markers) {
            if (!m.dim.equals(Data.dim)) continue;
            double[] top = proj(m.x + 0.5, m.y + 1.9, m.z + 0.5, ep, b, tanH, asp, sw, sh);
            if (top == null) continue;
            int ix = (int) top[0], iy = (int) top[1];
            if (ix < -60 || ix > sw + 60 || iy < -400 || iy > sh + 60) continue;
            double[] base = proj(m.x + 0.5, m.y, m.z + 0.5, ep, b, tanH, asp, sw, sh);
            int col = m.color & 0xFFFFFF;
            int bw = (int) Math.max(2, Math.min(12, 90 / top[2]));
            int by = base != null ? (int) base[1] : iy;
            if (by > 0) {
                g.fill(ix - bw / 2, 0, ix - bw / 2 + bw, by, 0x50000000 | col);
                g.fill(ix, 0, ix + 1, by, 0x90FFFFFF);
            }
            Fx.ICONS[m.icon % Fx.ICONS.length].draw(g, ix - 8, iy - 8, 2, 0xFF000000 | col);
            double dx = m.x + 0.5 - ep.x, dy = m.y - ep.y, dz = m.z + 0.5 - ep.z;
            String dist = (int) Math.sqrt(dx * dx + dy * dy + dz * dz) + " м";
            if (!m.name.isEmpty()) Fx.ts(g, m.name, ix - Fx.w(m.name) / 2, iy + 10, 0xFFFFFFFF);
            Fx.ts(g, dist, ix - Fx.w(dist) / 2, iy + (m.name.isEmpty() ? 10 : 20), 0xFFCCCCCC);
        }
    }

    // =====================================================================
    //                            ЭКРАН КАРТЫ
    // =====================================================================
    static final String[] TIPS = {
        "Настройки", "Тип карты", "Метка (клик по карте / Enter)", "Карандаш", "Ластик", "Линейка (расстояние)",
        "Путь стрелками (клик по цели/метке)", "Призрак: лететь по миру (100x100, вверх/вниз по 15)", "3D (ЛКМ+ПКМ и вниз)", "Скриншоты F2",
        "Форма миникарты", "К игроку", "Убрать путь и линейку"
    };
    static final int NBTN = 13;
    static final int[] PRESET = {0xFFFF3030, 0xFFFF9020, 0xFFFFE030, 0xFF40D040, 0xFF30C0FF, 0xFF4060FF, 0xFFB050FF, 0xFFFFFFFF, 0xFF000000, 0xFF8B5A2B};

    public static final class MapScreen extends Screen {
        enum Tool {NONE, PIN, PEN, ERASE, MEASURE, PATH}

        enum Panel {NONE, SETTINGS, MARKER, GALLERY, VIEWER}

        Tool tool = Tool.NONE;
        Panel panel = Panel.NONE;
        boolean fromGhost;
        double cx, cz;
        int zi = 1;
        float tilt = 0f, yaw = 0f;
        boolean lmb, rmb, panning;
        int curMx, curMy;
        final Fx.Rects rects = new Fx.Rects();
        final Fx.MapTex bigTex = new Fx.MapTex();
        long lastBuildMs;
        static final int[] CELLS = {4, 3, 2};
        int bkIcon, bkColor;
        boolean rmbPending;
        double rmbX, rmbY;
        final StringBuilder fX = new StringBuilder(), fY = new StringBuilder(), fZ = new StringBuilder();
        int lastSig = Integer.MIN_VALUE, lastScan = -1, frame, lastBuild;
        int mapX, mapY, mapW, mapH, cp, gw, gh, ox, oy, cols, gw3, gh3, midX, midY, baseH;
        static final int CP3 = 14;
        int mState;
        double ax, az, bx, bz;
        Data.Stroke curStroke;
        final Fx.Pick pen = new Fx.Pick();
        int penSize = 2, penTab;
        // редактор метки
        Data.Marker em;
        boolean emNew;
        final StringBuilder fName = new StringBuilder(), fDesc = new StringBuilder();
        int fld, edScroll;
        final Set<String> attached = new LinkedHashSet<>();
        List<String> edShots = new ArrayList<>();
        // галерея
        int gpage;
        List<String> gnames = new ArrayList<>();
        String viewer = "";
        long toastUntil;
        String toast = "";
        Data.Marker hoverM;

        public MapScreen() {
            super(Component.literal("Atlas Nova"));
            Minecraft mc = Minecraft.getInstance();
            cx = mc.player.getX();
            cz = mc.player.getZ();
            zi = 0;
            pen.set(0xFFFF3030);
        }

        /** Открывается из режима призрака сразу с редактором новой метки. */
        public MapScreen(Data.Marker pending) {
            this();
            fromGhost = true;
            cx = pending.x;
            cz = pending.z;
            openEditor(pending, true);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        double ppb = 3;

        double gs() {
            return Minecraft.getInstance().getWindow().getGuiScale();
        }

        int step() {
            return 2;
        }

        void toast(String s) {
            toast = s;
            toastUntil = System.currentTimeMillis() + 2500;
        }

        void exit() {
            Data.saveMeta();
            Cfg.save();
            Minecraft.getInstance().gui.setScreen(null);
        }

        // ---------- раскладка ----------
        void layout() {
            cols = Math.max(1, (int) Math.ceil(NBTN * 28.0 / Math.max(60, height - 8)));
            mapX = 0;
            mapY = 0;
            mapW = Math.max(60, width);
            mapH = Math.max(60, height);
            cp = CELLS[Cfg.quality];
            gw = (mapW / cp) & ~1;
            gh = (mapH / cp) & ~1;
            ox = mapX + (mapW - gw * cp) / 2;
            oy = mapY + (mapH - gh * cp) / 2;
            gw3 = Math.max(4, (mapW / CP3) & ~1);
            float k = 1f - 0.5f * Math.max(tilt, 0.5f);
            gh3 = Math.max(4, (int) (mapH / (CP3 * k)) & ~1);
            midX = mapX + mapW / 2;
            midY = mapY + (int) (mapH * 0.6f);
            baseH = (int) Minecraft.getInstance().player.getY();
        }

        boolean d3() {
            return tilt > 0.03f;
        }

        boolean inMap(double mx, double my) {
            return mx >= mapX && my >= mapY && mx < mapX + mapW && my < mapY + mapH;
        }

        double toBX(double px) {
            return cx + (px - (mapX + mapW / 2.0)) * gs() / ppb;
        }

        double toBZ(double py) {
            return cz + (py - (mapY + mapH / 2.0)) * gs() / ppb;
        }

        int[] P(double bx, double by, double bz) {
            if (!d3()) {
                double k = ppb / gs();
                return new int[] {(int) Math.round(mapX + mapW / 2.0 + (bx - cx) * k), (int) Math.round(mapY + mapH / 2.0 + (bz - cz) * k)};
            }
            double dx = (bx - cx) / step(), dz = (bz - cz) / step();
            double cs = Math.cos(yaw), sn = Math.sin(yaw);
            double rx = dx * cs - dz * sn, rz = dx * sn + dz * cs;
            double k = 1.0 - 0.5 * tilt, vs = CP3 / (double) step() * 0.8 * tilt;
            return new int[] {(int) (midX + rx * CP3), (int) (midY + rz * CP3 * k - (by - baseH) * vs)};
        }

        void rebuild() {
            lastBuildMs = System.currentTimeMillis();
            if (d3()) Fx.build3D(rects, (int) Math.floor(cx), (int) Math.floor(cz), step(), gw3, gh3, CP3, Cfg.type, tilt, yaw, midX, midY, baseH);
            lastBuild = frame;
        }

        // ---------- кнопки слева ----------
        int bxOf(int i) {
            int per = Math.max(1, (height - 8) / 28);
            return 4 + (i / per) * 28;
        }

        int byOf(int i) {
            int per = Math.max(1, (height - 8) / 28);
            return 4 + (i % per) * 28;
        }

        int buttonAt(double mx, double my) {
            for (int i = 0; i < NBTN; i++) if (mx >= bxOf(i) && mx < bxOf(i) + 26 && my >= byOf(i) && my < byOf(i) + 26) return i;
            return -1;
        }

        boolean btnActive(int i) {
            switch (i) {
                case 2: return tool == Tool.PIN;
                case 3: return tool == Tool.PEN;
                case 4: return tool == Tool.ERASE;
                case 5: return tool == Tool.MEASURE;
                case 6: return tool == Tool.PATH;
                case 7: return ghostOn;
                case 8: return d3();
                case 0: return panel == Panel.SETTINGS;
                case 9: return panel == Panel.GALLERY;
                default: return false;
            }
        }

        void setTool(Tool t) {
            tool = tool == t ? Tool.NONE : t;
            curStroke = null;
            mState = 0;
        }

        void doButton(int i) {
            switch (i) {
                case 0: panel = panel == Panel.SETTINGS ? Panel.NONE : Panel.SETTINGS; break;
                case 1:
                    Cfg.type = (Cfg.type + 1) % Cfg.TYPES.length;
                    Cfg.save();
                    toast("Тип карты: " + Cfg.TYPES[Cfg.type]);
                    break;
                case 2: setTool(Tool.PIN); break;
                case 3: setTool(Tool.PEN); break;
                case 4: setTool(Tool.ERASE); break;
                case 5: setTool(Tool.MEASURE); break;
                case 6:
                    setTool(Tool.PATH);
                    if (tool == Tool.PATH) toast("Нажми на карте цель или на метку");
                    break;
                case 7:
                    ghostBegin();
                    exit();
                    break;
                case 8: tilt = d3() ? 0f : 0.7f; break;
                case 9: openGallery(); break;
                case 10:
                    Cfg.shape = (Cfg.shape + 1) % 3;
                    Cfg.save();
                    toast("Форма миникарты: " + Cfg.SHAPES[Cfg.shape]);
                    break;
                case 11:
                    cx = Minecraft.getInstance().player.getX();
                    cz = Minecraft.getInstance().player.getZ();
                    break;
                case 12:
                    Data.path = null;
                    mState = 0;
                    toast("Путь и линейка убраны");
                    break;
                default: break;
            }
        }

        void openGallery() {
            gnames = Data.listShots();
            gpage = 0;
            panel = Panel.GALLERY;
        }

        // ---------- метки ----------
        int surfaceY(double bx, double bz) {
            int h = new Data.Sampler().h((int) Math.floor(bx), (int) Math.floor(bz));
            return h == Fx.MIN ? (int) Minecraft.getInstance().player.getY() : h + 1;
        }

        void newMarker(double bx, double bz, int y) {
            Data.Marker m = new Data.Marker();
            m.x = (int) Math.floor(bx);
            m.z = (int) Math.floor(bz);
            m.y = y;
            m.dim = Data.dim;
            m.color = PRESET[Data.markers.size() % PRESET.length];
            openEditor(m, true);
        }

        void openEditor(Data.Marker m, boolean isNew) {
            em = m;
            emNew = isNew;
            bkIcon = m.icon;
            bkColor = m.color;
            fName.setLength(0);
            fName.append(m.name);
            fDesc.setLength(0);
            fDesc.append(m.desc);
            fX.setLength(0);
            fX.append(m.x);
            fY.setLength(0);
            fY.append(m.y);
            fZ.setLength(0);
            fZ.append(m.z);
            attached.clear();
            for (String s : m.shot.split(";")) if (!s.isEmpty()) attached.add(s);
            edShots = Data.listShots();
            Data.galleryDirty = false;
            edScroll = 0;
            fld = 0;
            panel = Panel.MARKER;
        }

        void saveEditor() {
            em.name = fName.toString();
            em.desc = fDesc.toString();
            try {
                em.x = Integer.parseInt(fX.toString().trim());
            } catch (Exception ex) {
                // оставляем прежнее
            }
            try {
                em.y = Integer.parseInt(fY.toString().trim());
            } catch (Exception ex) {
                // оставляем прежнее
            }
            try {
                em.z = Integer.parseInt(fZ.toString().trim());
            } catch (Exception ex) {
                // оставляем прежнее
            }
            em.shot = String.join(";", attached);
            if (emNew) Data.markers.add(em);
            Data.saveMeta();
            panel = Panel.NONE;
            if (fromGhost) exit();
        }

        void cancelEditor() {
            if (!emNew) {
                em.icon = bkIcon;
                em.color = bkColor;
            }
            panel = Panel.NONE;
            if (fromGhost) exit();
        }

        // =================================================================
        //                            ОТРИСОВКА
        // =================================================================
        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float dt) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;
            frame++;
            curMx = mx;
            curMy = my;
            layout();
            g.fill(0, 0, width, height, 0xD0000000);
            int sig = Objects.hash((int) Math.floor(cx), (int) Math.floor(cz), zi, Cfg.type, Math.round(tilt * 50), Math.round(yaw * 50), gw, gh, cp, Cfg.quality, Data.curKey);
            long nowMs = System.currentTimeMillis();
            Fx.flushTrash();
            if (d3() && ((sig != lastSig && nowMs - lastBuildMs > 50) || (Data.scanVer != lastScan && nowMs - lastBuildMs > 1000))) {
                rebuild();
                lastSig = sig;
                lastScan = Data.scanVer;
            }
            g.fill(mapX, mapY, mapX + mapW, mapY + mapH, Fx.BG[Cfg.type]);
            g.enableScissor(mapX, mapY, mapX + mapW, mapY + mapH);
            if (d3()) rects.draw(g, 0, 0);
            else MapGfx.draw(g, cx, cz, ppb, mapX, mapY, mapW, mapH, 0, Fx.BG[Cfg.type]);
            drawOverlays(g, mx, my, mc);
            g.disableScissor();
            Fx.frame(g, mapX - 1, mapY - 1, mapW + 2, mapH + 2, 0xFF000000);
            Fx.frame(g, mapX - 2, mapY - 2, mapW + 4, mapH + 4, 0xFF666666);

            drawSidebar(g, mx, my);
            if (tool == Tool.PEN) drawPenPanel(g, mx, my);
            drawStatus(g, mx, my, mc);
            if (panel == Panel.SETTINGS) drawSettings(g, mx, my);
            else if (panel == Panel.MARKER) drawEditor(g, mx, my);
            else if (panel == Panel.GALLERY) drawGallery(g, mx, my);
            else if (panel == Panel.VIEWER) drawViewer(g);
            if (panel == Panel.NONE && hoverM != null) drawMarkerTip(g, mx, my, hoverM);
            if (System.currentTimeMillis() < toastUntil) {
                int w = Fx.w(toast) + 10;
                int x = (width - w) / 2, y = height - 34;
                g.fill(x, y, x + w, y + 14, 0xE0000000);
                Fx.t(g, toast, x + 5, y + 3, 0xFFFFFFFF);
            }
        }

        void drawOverlays(GuiGraphicsExtractor g, int mx, int my, Minecraft mc) {
            hoverM = null;
            String dim = Data.dim;
            if (!d3()) {
                for (Data.Stroke s : Data.strokes) {
                    if (!s.dim.equals(dim)) continue;
                    int px0 = 0, py0 = 0;
                    for (int i = 0; i + 1 < s.n; i += 2) {
                        int[] qq = P(s.p[i], 0, s.p[i + 1]);
                        int px = qq[0], py = qq[1];
                        if (i > 0) {
                            boolean vis = (px >= mapX - 20 && px < mapX + mapW + 20 && py >= mapY - 20 && py < mapY + mapH + 20)
                                    || (px0 >= mapX - 20 && px0 < mapX + mapW + 20 && py0 >= mapY - 20 && py0 < mapY + mapH + 20);
                            if (vis) Fx.line(g, px0, py0, px, py, s.color, s.size);
                        }
                        px0 = px;
                        py0 = py;
                    }
                }
            }
            Data.Path3 p = Data.path;
            if (p != null && p.dim.equals(dim) && p.x.length > 1) {
                int stp = Math.max(1, p.x.length / 150);
                for (int i = 0; i < p.x.length; i += stp) {
                    int[] q = P(p.x[i] + 0.5, p.y[i], p.z[i] + 0.5);
                    g.fill(q[0] - 1, q[1] - 1, q[0] + 2, q[1] + 2, 0xFFFFD040);
                }
                int[] e = P(p.tx + 0.5, surfaceY(p.tx, p.tz), p.tz + 0.5);
                Fx.ICONS[10].draw(g, e[0] - 1, e[1] - 14, 2, 0xFFFFD040);
                if (p.failed) Fx.ts(g, "путь неполный (нет данных карты)", mapX + 6, mapY + mapH - 14, 0xFFFFA040);
            }
            if (Data.pathBusy) Fx.ts(g, "ищу путь...", mapX + 6, mapY + mapH - 14, 0xFFFFFFFF);
            if (Cfg.mobs) {
                for (Jm.MobPt o : Jm.mobs) {
                    int[] q = P(o.x, mc.player.getY(), o.z);
                    if (!inMap(q[0], q[1])) continue;
                    Fx.drawHead(g, o.type, q[0], q[1], o.hostile, 14);
                }
            }
            if (Cfg.markers) {
                for (Data.Marker m : Data.markers) {
                    if (!m.dim.equals(dim)) continue;
                    int[] q = P(m.x + 0.5, m.y, m.z + 0.5);
                    if (q[0] < mapX - 10 || q[0] > mapX + mapW + 10 || q[1] < mapY - 10 || q[1] > mapY + mapH + 10) continue;
                    Fx.ICONS[m.icon % Fx.ICONS.length].draw(g, q[0] - 8, q[1] - 8, 2, 0xFF000000 | m.color);
                    if (Cfg.labels && !m.name.isEmpty()) Fx.ts(g, m.name, q[0] - Fx.w(m.name) / 2, q[1] + 9, 0xFFFFFFFF);
                    if (inMap(mx, my) && Math.abs(mx - q[0]) <= 8 && Math.abs(my - q[1]) <= 8) hoverM = m;
                }
            }
            if (mState > 0 && !d3()) {
                double tx = mState == 1 ? toBX(mx) : bx, tz = mState == 1 ? toBZ(my) : bz;
                int[] a = P(ax, 0, az), b = P(tx, 0, tz);
                Fx.line(g, a[0], a[1], b[0], b[1], 0xFFFFFFFF, 1);
                g.fill(a[0] - 2, a[1] - 2, a[0] + 3, a[1] + 3, 0xFFFFFFFF);
                g.fill(b[0] - 2, b[1] - 2, b[0] + 3, b[1] + 3, 0xFFFFFFFF);
                String s = d1(Math.sqrt((tx - ax) * (tx - ax) + (tz - az) * (tz - az))) + " бл.";
                int lx = (a[0] + b[0]) / 2 - Fx.w(s) / 2, ly = (a[1] + b[1]) / 2 - 12;
                g.fill(lx - 2, ly - 1, lx + Fx.w(s) + 2, ly + 10, 0xB0000000);
                Fx.t(g, s, lx, ly, 0xFFFFFFFF);
            }
            int[] pp = P(mc.player.getX(), mc.player.getY(), mc.player.getZ());
            double yw = Math.toRadians(mc.player.getYRot());
            double ca = Math.cos(yaw), sa = Math.sin(yaw);
            double ddx = -Math.sin(yw), ddz = Math.cos(yw);
            double rdx = d3() ? ddx * ca - ddz * sa : ddx, rdz = d3() ? ddx * sa + ddz * ca * (1 - 0.5 * tilt) : ddz;
            Fx.line(g, pp[0], pp[1], pp[0] + (int) (rdx * 9), pp[1] + (int) (rdz * 9), 0xFFFFFFFF, 2);
            g.fill(pp[0] - 3, pp[1] - 3, pp[0] + 3, pp[1] + 3, 0xFF000000);
            g.fill(pp[0] - 2, pp[1] - 2, pp[0] + 2, pp[1] + 2, 0xFFFFFFFF);
            if (ghostOn) {
                int[] q = P(gX, gY, gZ);
                Fx.HUMAN.draw(g, q[0] - 8, q[1] - 24, 2, 0xAAFFFFFF);
            }
        }

        void drawSidebar(GuiGraphicsExtractor g, int mx, int my) {
            for (int i = 0; i < NBTN; i++) {
                int x = bxOf(i), y = byOf(i);
                boolean hov = mx >= x && mx < x + 26 && my >= y && my < y + 26;
                boolean act = btnActive(i);
                g.fill(x, y, x + 26, y + 26, act ? 0xE02F6FB5 : hov ? 0xE04A4A4A : 0xB0202020);
                Fx.frame(g, x, y, 26, 26, act ? 0xFFFFFFFF : 0xFF000000);
                Fx.BTN[i].draw(g, x + 3, y + 3, 2, i == 2 ? 0xFFFF5050 : (act ? 0xFFFFFFFF : 0xFFE0E0E0));
            }
            int bi = buttonAt(mx, my);
            if (bi >= 0 && panel == Panel.NONE) {
                String s = TIPS[bi];
                if (bi == 1) s = "Тип карты: " + Cfg.TYPES[Cfg.type];
                int w = Fx.w(s) + 8, x = bxOf(bi) + 30, y = byOf(bi) + 6;
                g.fill(x, y, x + w, y + 14, 0xF0100010);
                Fx.frame(g, x, y, w, 14, 0xFF5000A0);
                Fx.t(g, s, x + 4, y + 3, 0xFFFFFFFF);
            }
        }

        // ---------- палитра карандаша ----------
        int penX() {
            return 10 + cols * 28;
        }

        int penY() {
            return 6;
        }

        void drawPenPanel(GuiGraphicsExtractor g, int mx, int my) {
            int x = penX(), y = penY();
            g.fill(x, y, x + 146, y + 168, 0xF0202020);
            Fx.frame(g, x, y, 146, 168, 0xFF000000);
            for (int t = 0; t < 2; t++) {
                g.fill(x + 4 + t * 68, y + 4, x + 70 + t * 68, y + 17, penTab == t ? 0xFF3A6EA5 : 0xFF3A3A3A);
                Fx.t(g, t == 0 ? "Палитра" : "Кисть", x + 10 + t * 68, y + 7, 0xFFFFFFFF);
            }
            if (penTab == 0) {
                pen.draw(g, x + 6, y + 22, 100, 88, true);
                g.fill(x + 6, y + 116, x + 36, y + 130, 0xFF000000);
                g.fill(x + 7, y + 117, x + 35, y + 129, pen.argb() | 0xFF000000);
                Fx.t(g, String.format("#%06X", pen.rgb()), x + 42, y + 119, 0xFFFFFFFF);
                for (int i = 0; i < PRESET.length; i++) {
                    int sx = x + 6 + (i % 5) * 26, sy = y + 136 + (i / 5) * 14;
                    g.fill(sx, sy, sx + 24, sy + 12, PRESET[i]);
                    Fx.frame(g, sx, sy, 24, 12, 0xFF000000);
                }
            } else {
                int[] sizes = {1, 2, 3, 5, 8};
                Fx.t(g, "Толщина линии", x + 8, y + 24, 0xFFFFFFFF);
                for (int i = 0; i < sizes.length; i++) {
                    int sx = x + 8 + i * 26, sy = y + 40;
                    g.fill(sx, sy, sx + 24, sy + 24, penSize == sizes[i] ? 0xFF3A6EA5 : 0xFF3A3A3A);
                    g.fill(sx + 12 - sizes[i] / 2, sy + 12 - sizes[i] / 2, sx + 12 - sizes[i] / 2 + sizes[i], sy + 12 - sizes[i] / 2 + sizes[i], pen.argb() | 0xFF000000);
                }
                Fx.t(g, "Рисунки сохраняются", x + 8, y + 80, 0xFFAAAAAA);
                Fx.t(g, "в мире. Ластик — слева.", x + 8, y + 92, 0xFFAAAAAA);
            }
        }

        boolean penPanelClick(double mx, double my, int b) {
            int x = penX(), y = penY();
            if (mx < x || mx >= x + 146 || my < y || my >= y + 168) return false;
            for (int t = 0; t < 2; t++) {
                if (mx >= x + 4 + t * 68 && mx < x + 70 + t * 68 && my >= y + 4 && my < y + 17) penTab = t;
            }
            if (penTab == 0) {
                if (pen.press((int) mx, (int) my)) return true;
                for (int i = 0; i < PRESET.length; i++) {
                    int sx = x + 6 + (i % 5) * 26, sy = y + 136 + (i / 5) * 14;
                    if (mx >= sx && mx < sx + 24 && my >= sy && my < sy + 12) pen.set(PRESET[i]);
                }
            } else {
                int[] sizes = {1, 2, 3, 5, 8};
                for (int i = 0; i < sizes.length; i++) {
                    int sx = x + 8 + i * 26, sy = y + 40;
                    if (mx >= sx && mx < sx + 24 && my >= sy && my < sy + 24) penSize = sizes[i];
                }
            }
            return true;
        }

        void drawStatus(GuiGraphicsExtractor g, int mx, int my, Minecraft mc) {
            int y = height - 11;
            String s;
            if (inMap(mx, my) && !d3()) {
                int bxx = (int) Math.floor(toBX(mx)), bzz = (int) Math.floor(toBZ(my));
                int h = new Data.Sampler().h(bxx, bzz);
                s = "X " + bxx + "  Z " + bzz + (h == Fx.MIN ? "" : "  Y " + h);
            } else {
                s = "X " + (int) Math.floor(cx) + "  Z " + (int) Math.floor(cz);
            }
            s += "   масштаб " + (Math.round(ppb * 10) / 10.0) + " px/блок" + "   тайлов: " + Data.cur.size() + "   " + Cfg.TYPES[Cfg.type];
            g.fill(0, height - 13, width, height, 0x90000000);
            Fx.ts(g, s, 10 + cols * 28, y, 0xFFFFFFFF);
        }

        // ---------- настройки ----------
        static final String[] SET_NAMES = {
            "Тип карты", "Форма миникарты", "Положение миникарты", "Размер миникарты", "Масштаб миникарты", "Миникарта (K)",
            "Мобы на карте", "Метки на карте", "Маяки меток в мире", "Подписи меток на карте", "Авто-скан", "Радиус скана",
            "Качество большой карты", "Координаты под картой"
        };

        String setVal(int i) {
            switch (i) {
                case 0: return Cfg.TYPES[Cfg.type];
                case 1: return Cfg.SHAPES[Cfg.shape];
                case 2: return Cfg.CORNERS[Cfg.corner];
                case 3: return Cfg.SIZES[Cfg.size];
                case 4: return "1 клетка = " + Cfg.STEPS[Cfg.zoom] + " бл.";
                case 5: return yn(Cfg.mini);
                case 6: return yn(Cfg.mobs);
                case 7: return yn(Cfg.markers);
                case 8: return yn(Cfg.beacons);
                case 9: return yn(Cfg.labels);
                case 10: return yn(Cfg.scan);
                case 11: return Cfg.RADIUS[Cfg.radius];
                case 12: return Cfg.QUALITY[Cfg.quality];
                default: return yn(Cfg.coords);
            }
        }

        static String yn(boolean b) {
            return b ? "Да" : "Нет";
        }

        void cycle(int i, int d) {
            switch (i) {
                case 0: Cfg.type = (Cfg.type + d + 5) % 5; break;
                case 1: Cfg.shape = (Cfg.shape + d + 3) % 3; break;
                case 2: Cfg.corner = (Cfg.corner + d + 4) % 4; break;
                case 3: Cfg.size = (Cfg.size + d + 3) % 3; break;
                case 4: Cfg.zoom = (Cfg.zoom + d + 4) % 4; break;
                case 5: Cfg.mini = !Cfg.mini; break;
                case 6: Cfg.mobs = !Cfg.mobs; break;
                case 7: Cfg.markers = !Cfg.markers; break;
                case 8: Cfg.beacons = !Cfg.beacons; break;
                case 9: Cfg.labels = !Cfg.labels; break;
                case 10: Cfg.scan = !Cfg.scan; break;
                case 11: Cfg.radius = (Cfg.radius + d + 3) % 3; break;
                case 12: Cfg.quality = (Cfg.quality + d + 3) % 3; break;
                default: Cfg.coords = !Cfg.coords; break;
            }
            Cfg.save();
        }

        int sx0() {
            return (width - 250) / 2;
        }

        int sy0() {
            return Math.max(2, (height - (SET_NAMES.length * 15 + 30)) / 2);
        }

        void drawSettings(GuiGraphicsExtractor g, int mx, int my) {
            int x = sx0(), y = sy0(), h = SET_NAMES.length * 15 + 30;
            g.fill(x, y, x + 250, y + h, 0xF0181818);
            Fx.frame(g, x, y, 250, h, 0xFF000000);
            Fx.t(g, "Настройки Atlas Nova  (ЛКМ вперёд, ПКМ назад)", x + 8, y + 6, 0xFFFFFFFF);
            for (int i = 0; i < SET_NAMES.length; i++) {
                int ry = y + 22 + i * 15;
                boolean hov = mx >= x + 4 && mx < x + 246 && my >= ry && my < ry + 14;
                g.fill(x + 4, ry, x + 246, ry + 14, hov ? 0xFF404040 : 0xFF2A2A2A);
                Fx.t(g, SET_NAMES[i], x + 8, ry + 3, 0xFFDDDDDD);
                String v = setVal(i);
                Fx.t(g, v, x + 242 - Fx.w(v), ry + 3, 0xFF7FD0FF);
            }
        }

        boolean clickSettings(double mx, double my, int b) {
            int x = sx0(), y = sy0(), h = SET_NAMES.length * 15 + 30;
            if (mx < x || mx >= x + 250 || my < y || my >= y + h) {
                panel = Panel.NONE;
                return true;
            }
            for (int i = 0; i < SET_NAMES.length; i++) {
                int ry = y + 22 + i * 15;
                if (my >= ry && my < ry + 14) cycle(i, b == 1 ? -1 : 1);
            }
            return true;
        }

        // ---------- боковая панель метки: координаты, название, описание, значок, цвет, скриншоты ----------
        static final int EW = 240, ETOP = 218;

        int edX() {
            return width - EW - 4;
        }

        int edRows() {
            return Math.max(1, (mapH - ETOP - 26) / 68);
        }

        StringBuilder curField() {
            switch (fld) {
                case 0: return fName;
                case 1: return fDesc;
                case 2: return fX;
                case 3: return fY;
                default: return fZ;
            }
        }

        void label(GuiGraphicsExtractor g, String s, int x, int y) {
            Fx.t(g, s, x, y, 0xFFB0B0B0);
        }

        void drawEditor(GuiGraphicsExtractor g, int mx, int my) {
            int x = edX(), y = mapY, h = mapH;
            g.fill(x, y, x + EW, y + h, 0xF0181818);
            Fx.frame(g, x, y, EW, h, 0xFF000000);
            Fx.t(g, emNew ? "Новая метка" : "Редактирование метки", x + 6, y + 5, 0xFFFFFFFF);
            Fx.ICONS[em.icon % Fx.ICONS.length].draw(g, x + EW - 26, y + 4, 2, 0xFF000000 | em.color);
            label(g, "Координаты X  Y  Z (можно изменить)", x + 6, y + 18);
            field(g, x + 6, y + 30, 72, fX.toString(), "X", fld == 2);
            field(g, x + 84, y + 30, 72, fY.toString(), "Y", fld == 3);
            field(g, x + 162, y + 30, 72, fZ.toString(), "Z", fld == 4);
            label(g, "Название", x + 6, y + 54);
            field(g, x + 6, y + 64, EW - 12, fName.toString(), "Введи название", fld == 0);
            label(g, "Описание", x + 6, y + 86);
            field(g, x + 6, y + 96, EW - 12, fDesc.toString(), "Введи описание", fld == 1);
            label(g, "Значок метки (клик) и цвет луча", x + 6, y + 120);
            for (int i = 0; i < Fx.ICONS.length; i++) {
                int ix = x + 6 + (i % 8) * 28, iy = y + 132 + (i / 8) * 26;
                boolean sel = em.icon == i;
                g.fill(ix, iy, ix + 26, iy + 24, sel ? 0xFF3A6EA5 : 0xFF2E2E2E);
                if (sel) Fx.frame(g, ix, iy, 26, 24, 0xFFFFFFFF);
                Fx.ICONS[i].draw(g, ix + 5, iy + 4, 2, 0xFF000000 | em.color);
            }
            for (int i = 0; i < PRESET.length; i++) {
                int sx = x + 6 + i * 23, sy = y + 186;
                g.fill(sx, sy, sx + 21, sy + 12, PRESET[i]);
                Fx.frame(g, sx, sy, 21, 12, (em.color & 0xFFFFFF) == (PRESET[i] & 0xFFFFFF) ? 0xFFFFFFFF : 0xFF000000);
            }
            label(g, "Скриншоты F2 — клик: прикрепить (" + attached.size() + "/6)", x + 6, y + 202);
            if (Data.galleryDirty) {
                edShots = Data.listShots();
                Data.galleryDirty = false;
            }
            int rows = edRows();
            int total = (edShots.size() + 1) / 2;
            edScroll = Math.max(0, Math.min(Math.max(0, total - rows), edScroll));
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < 2; c++) {
                    int idx = (edScroll + r) * 2 + c;
                    if (idx >= edShots.size()) break;
                    String name = edShots.get(idx);
                    int tx = x + 6 + c * 117, ty = y + ETOP + r * 68;
                    Fx.drawShot(g, Data.shot(name), tx, ty, 112, 63);
                    boolean on = attached.contains(name);
                    Fx.frame(g, tx - 1, ty - 1, 114, 65, on ? 0xFF40E040 : 0xFF000000);
                    if (on) {
                        g.fill(tx, ty, tx + 62, ty + 11, 0xFF40E040);
                        Fx.t(g, "прикреплён", tx + 3, ty + 2, 0xFF000000);
                    }
                }
            }
            if (edShots.isEmpty()) Fx.t(g, "Нажми F2 в игре — скрины появятся тут.", x + 6, y + ETOP + 4, 0xFF888888);
            btn(g, x + 6, y + h - 20, 110, 14, "Сохранить", mx, my);
            btn(g, x + 124, y + h - 20, 110, 14, emNew ? "Отмена" : "Удалить метку", mx, my);
        }

        void field(GuiGraphicsExtractor g, int x, int y, int w, String s, String hint, boolean focus) {
            g.fill(x, y, x + w, y + 18, 0xFF000000);
            Fx.frame(g, x, y, w, 18, focus ? 0xFFFFFFFF : 0xFF666666);
            if (s.isEmpty() && !focus) {
                Fx.t(g, hint, x + 4, y + 5, 0xFF666666);
                return;
            }
            String show = s;
            while (show.length() > 1 && Fx.w(show) > w - 14) show = show.substring(1);
            Fx.t(g, show + (focus && (System.currentTimeMillis() / 400) % 2 == 0 ? "_" : ""), x + 4, y + 5, 0xFFFFFFFF);
        }

        void btn(GuiGraphicsExtractor g, int x, int y, int w, int h, String s, int mx, int my) {
            boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
            g.fill(x, y, x + w, y + h, hov ? 0xFF505050 : 0xFF3A3A3A);
            Fx.frame(g, x, y, w, h, 0xFF000000);
            Fx.t(g, s, x + (w - Fx.w(s)) / 2, y + (h - 8) / 2, 0xFFFFFFFF);
        }

        boolean hit(double mx, double my, int x, int y, int w, int h) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }

        boolean clickMarker(double mx, double my, int b) {
            int x = edX(), y = mapY, h = mapH;
            if (hit(mx, my, x + 6, y + 30, 72, 18)) fld = 2;
            else if (hit(mx, my, x + 84, y + 30, 72, 18)) fld = 3;
            else if (hit(mx, my, x + 162, y + 30, 72, 18)) fld = 4;
            else if (hit(mx, my, x + 6, y + 64, EW - 12, 18)) fld = 0;
            else if (hit(mx, my, x + 6, y + 96, EW - 12, 18)) fld = 1;
            for (int i = 0; i < Fx.ICONS.length; i++) {
                if (hit(mx, my, x + 6 + (i % 8) * 28, y + 132 + (i / 8) * 26, 26, 24)) em.icon = i;
            }
            for (int i = 0; i < PRESET.length; i++) {
                if (hit(mx, my, x + 6 + i * 23, y + 186, 21, 12)) em.color = PRESET[i];
            }
            int rows = edRows();
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < 2; c++) {
                    int idx = (edScroll + r) * 2 + c;
                    if (idx >= edShots.size()) break;
                    if (hit(mx, my, x + 6 + c * 117, y + ETOP + r * 68, 112, 63)) {
                        String n = edShots.get(idx);
                        if (!attached.remove(n) && attached.size() < 6) attached.add(n);
                    }
                }
            }
            if (hit(mx, my, x + 6, y + h - 20, 110, 14)) saveEditor();
            if (hit(mx, my, x + 124, y + h - 20, 110, 14)) {
                if (!emNew) {
                    Data.markers.remove(em);
                    Data.saveMeta();
                }
                panel = Panel.NONE;
                if (fromGhost) exit();
            }
            return true;
        }

        void drawMarkerTip(GuiGraphicsExtractor g, int mx, int my, Data.Marker m) {
            String first = "";
            for (String s : m.shot.split(";")) if (!s.isEmpty()) { first = s; break; }
            boolean hasShot = !first.isEmpty();
            int w = Math.max(70, Math.max(Fx.w(m.name), Fx.w(m.desc)) + 10);
            if (hasShot) w = Math.max(w, 150);
            int h = 14 + (m.desc.isEmpty() ? 0 : 11) + 11 + (hasShot ? 88 : 0);
            int x = Math.min(mx + 12, width - w - 2), y = Math.min(my + 8, height - h - 2);
            g.fill(x, y, x + w, y + h, 0xE0100010);
            Fx.frame(g, x, y, w, h, 0xFF5000A0);
            int ty = y + 4;
            Fx.t(g, m.name.isEmpty() ? "(без названия)" : m.name, x + 5, ty, 0xFFFFFFFF);
            ty += 11;
            if (!m.desc.isEmpty()) {
                Fx.t(g, m.desc, x + 5, ty, 0x80C8C8C8);
                ty += 11;
            }
            Fx.t(g, m.x + " " + m.y + " " + m.z, x + 5, ty, 0x90A0A0A0);
            ty += 11;
            if (hasShot) Fx.drawShot(g, Data.shot(first), x + 5, ty + 2, w - 10, 80);
        }

        // ---------- галерея (реальные скриншоты) ----------
        int gcols() {
            return Math.max(1, Math.min(4, (mapW - 8) / 168));
        }

        int grows() {
            return Math.max(1, Math.min(3, (mapH - 44) / 100));
        }

        int perPage() {
            return gcols() * grows();
        }

        void drawGallery(GuiGraphicsExtractor g, int mx, int my) {
            g.fill(mapX, mapY, mapX + mapW, mapY + mapH, 0xF0101010);
            Fx.t(g, "Скриншоты (F2 в игре сохраняет сюда).  Клик — открыть", mapX + 8, mapY + 6, 0xFFFFFFFF);
            if (Data.galleryDirty) {
                gnames = Data.listShots();
                Data.galleryDirty = false;
            }
            int pp = perPage(), cc = gcols();
            for (int i = 0; i < pp; i++) {
                int idx = gpage * pp + i;
                if (idx >= gnames.size()) break;
                int x = mapX + 8 + (i % cc) * 168, y = mapY + 22 + (i / cc) * 100;
                g.fill(x - 1, y - 1, x + 161, y + 91, hit(mx, my, x, y, 160, 90) ? 0xFFFFFFFF : 0xFF000000);
                Fx.drawShot(g, Data.shot(gnames.get(idx)), x, y, 160, 90);
            }
            if (gnames.isEmpty()) Fx.t(g, "Пока нет скриншотов. Нажми F2 в игре — они появятся здесь.", mapX + 8, mapY + 30, 0xFFAAAAAA);
            int pages = Math.max(1, (gnames.size() + pp - 1) / pp);
            btn(g, mapX + 8, mapY + mapH - 18, 20, 14, "<", mx, my);
            btn(g, mapX + 32, mapY + mapH - 18, 20, 14, ">", mx, my);
            Fx.t(g, (gpage + 1) + " / " + pages, mapX + 60, mapY + mapH - 15, 0xFFFFFFFF);
            btn(g, mapX + mapW - 64, mapY + mapH - 18, 56, 14, "Закрыть", mx, my);
        }

        boolean clickGallery(double mx, double my, int b) {
            int pp = perPage(), cc = gcols();
            int pages = Math.max(1, (gnames.size() + pp - 1) / pp);
            if (hit(mx, my, mapX + 8, mapY + mapH - 18, 20, 14)) gpage = Math.max(0, gpage - 1);
            else if (hit(mx, my, mapX + 32, mapY + mapH - 18, 20, 14)) gpage = Math.min(pages - 1, gpage + 1);
            else if (hit(mx, my, mapX + mapW - 64, mapY + mapH - 18, 56, 14)) panel = Panel.NONE;
            for (int i = 0; i < pp; i++) {
                int idx = gpage * pp + i;
                if (idx >= gnames.size()) break;
                int x = mapX + 8 + (i % cc) * 168, y = mapY + 22 + (i / cc) * 100;
                if (hit(mx, my, x, y, 160, 90)) {
                    viewer = gnames.get(idx);
                    panel = Panel.VIEWER;
                }
            }
            return true;
        }

        void drawViewer(GuiGraphicsExtractor g) {
            g.fill(mapX, mapY, mapX + mapW, mapY + mapH, 0xF0000000);
            Fx.drawShot(g, Data.shot(viewer), mapX + 6, mapY + 18, mapW - 12, mapH - 24);
            Fx.t(g, viewer + "   (клик — назад)", mapX + 8, mapY + 6, 0xFFAAAAAA);
        }

        // =================================================================
        //                              ВВОД
        // =================================================================
        @Override
        public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
            double mx = e.x(), my = e.y();
            int b = e.button();
            if (b == 0) {
                lmb = true;
                rmbPending = false;
            }
            if (b == 1) rmb = true;
            if (panel == Panel.VIEWER) {
                panel = Panel.GALLERY;
                return true;
            }
            if (panel == Panel.GALLERY) return clickGallery(mx, my, b);
            if (panel == Panel.MARKER) return clickMarker(mx, my, b);
            if (panel == Panel.SETTINGS) return clickSettings(mx, my, b);
            int bi = buttonAt(mx, my);
            if (bi >= 0) {
                if (b == 0) doButton(bi);
                return true;
            }
            if (tool == Tool.PEN && b == 0 && penPanelClick(mx, my, b)) return true;
            if (!inMap(mx, my)) return true;
            if (lmb && rmb) {
                curStroke = null;
                return true;
            }
            double bxx = toBX(mx), bzz = toBZ(my);
            if (b == 1 && hoverM != null && tool != Tool.PEN) {
                openEditor(hoverM, false);
                return true;
            }
            if (b != 0) {
                panning = true;
                if (b == 1 && !lmb && !d3()) {
                    rmbPending = true;
                    rmbX = mx;
                    rmbY = my;
                }
                return true;
            }
            if (d3() && tool != Tool.NONE) {
                toast("Выйди из 3D (кнопка с кубом), чтобы использовать инструмент");
                return true;
            }
            switch (tool) {
                case PIN:
                    newMarker(bxx, bzz, surfaceY(bxx, bzz));
                    break;
                case PEN:
                    curStroke = new Data.Stroke();
                    curStroke.dim = Data.dim;
                    curStroke.color = pen.argb();
                    curStroke.size = penSize;
                    curStroke.add((int) Math.floor(bxx), (int) Math.floor(bzz));
                    curStroke.add((int) Math.floor(bxx), (int) Math.floor(bzz));
                    Data.strokes.add(curStroke);
                    break;
                case ERASE:
                    erase(mx, my);
                    break;
                case MEASURE:
                    if (mState != 1) {
                        ax = bxx;
                        az = bzz;
                        mState = 1;
                    } else {
                        bx = bxx;
                        bz = bzz;
                        mState = 2;
                    }
                    break;
                case PATH: {
                    int tx = (int) Math.floor(bxx), tz = (int) Math.floor(bzz);
                    if (hoverM != null) {
                        tx = hoverM.x;
                        tz = hoverM.z;
                    }
                    Minecraft mc = Minecraft.getInstance();
                    Data.findPath((int) Math.floor(mc.player.getX()), (int) Math.floor(mc.player.getZ()), tx, tz);
                    toast("Строю путь... стрелки появятся в мире");
                    tool = Tool.NONE;
                    break;
                }
                default:
                    panning = true;
                    break;
            }
            return true;
        }

        void erase(double mx, double my) {
            for (int s = Data.strokes.size() - 1; s >= 0; s--) {
                Data.Stroke st = Data.strokes.get(s);
                if (!st.dim.equals(Data.dim)) continue;
                for (int i = 0; i + 1 < st.n; i += 2) {
                    int[] qq = P(st.p[i], 0, st.p[i + 1]);
                    double px = qq[0], py = qq[1];
                    if (Math.abs(px - mx) < 7 && Math.abs(py - my) < 7) {
                        Data.strokes.remove(s);
                        break;
                    }
                }
            }
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent e) {
            int b = e.button();
            if (b == 0) lmb = false;
            if (b == 1) {
                rmb = false;
                if (rmbPending && panel == Panel.NONE) {
                    rmbPending = false;
                    double rbx = toBX(rmbX), rbz = toBZ(rmbY);
                    newMarker(rbx, rbz, surfaceY(rbx, rbz));
                }
            }
            if (b == 0) {
                curStroke = null;
                pen.release();
            }
            if (!lmb && !rmb) panning = false;
            return true;
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
            double mx = e.x(), my = e.y();
            if (rmbPending && (Math.abs(mx - rmbX) > 3 || Math.abs(my - rmbY) > 3)) rmbPending = false;
            if (panel != Panel.NONE) return true;
            if (pen.active()) {
                pen.move((int) mx, (int) my);
                return true;
            }
            if (lmb && rmb) {
                tilt = Math.max(0f, Math.min(0.85f, tilt + (float) dy * 0.006f));
                yaw += (float) dx * 0.01f;
                return true;
            }
            if (curStroke != null && e.button() == 0) {
                int bxx = (int) Math.floor(toBX(mx)), bzz = (int) Math.floor(toBZ(my));
                int n = curStroke.n;
                if (n < 2 || curStroke.p[n - 2] != bxx || curStroke.p[n - 1] != bzz) curStroke.add(bxx, bzz);
                return true;
            }
            if (tool == Tool.ERASE && e.button() == 0) {
                erase(mx, my);
                return true;
            }
            if (panning) {
                if (!d3()) {
                    cx -= dx * gs() / ppb;
                    cz -= dy * gs() / ppb;
                } else {
                    double k = 1.0 - 0.5 * tilt, rx = -dx / CP3, rz = -dy / (CP3 * k);
                    double cs = Math.cos(yaw), sn = Math.sin(yaw);
                    cx += (rx * cs + rz * sn) * step();
                    cz += (-rx * sn + rz * cs) * step();
                }
                return true;
            }
            return true;
        }

        @Override
        public boolean mouseScrolled(double x, double y, double sx, double sy) {
            if (panel == Panel.GALLERY) {
                int pp = perPage();
                int pages = Math.max(1, (gnames.size() + pp - 1) / pp);
                gpage = Math.max(0, Math.min(pages - 1, gpage + (sy < 0 ? 1 : -1)));
                return true;
            }
            if (panel == Panel.MARKER) {
                edScroll = Math.max(0, edScroll + (sy < 0 ? 1 : -1));
                return true;
            }
            if (panel != Panel.NONE) return true;
            if (sy > 0) ppb = Math.min(24, ppb * 1.2);
            else if (sy < 0) ppb = Math.max(1, ppb / 1.2);
            return true;
        }

        @Override
        public boolean keyPressed(KeyEvent e) {
            int k = e.key();
            if (k == 256) {
                if (panel == Panel.VIEWER) panel = Panel.GALLERY;
                else if (panel == Panel.MARKER) cancelEditor();
                else if (panel != Panel.NONE) panel = Panel.NONE;
                else if (tool != Tool.NONE) setTool(Tool.NONE);
                else onClose();
                return true;
            }
            if (panel == Panel.MARKER) {
                StringBuilder sb = curField();
                if (k == 259 && sb.length() > 0) sb.setLength(sb.length() - 1);
                else if (k == 258) fld = (fld + 1) % 5;
                else if (k == 257 || k == 335) {
                    if (fld < 4) fld++;
                    else saveEditor();
                }
                return true;
            }
            if (panel != Panel.NONE) return true;
            if (k == 74) {
                onClose();
                return true;
            }
            if ((k == 257 || k == 335) && inMap(curMx, curMy) && !d3()) {
                double bxx = toBX(curMx), bzz = toBZ(curMy);
                newMarker(bxx, bzz, surfaceY(bxx, bzz));
            }
            return true;
        }

        @Override
        public boolean keyReleased(KeyEvent e) {
            return true;
        }

        @Override
        public boolean charTyped(CharacterEvent e) {
            if (panel == Panel.MARKER) {
                int c = e.codepoint();
                StringBuilder sb = curField();
                if (fld >= 2) {
                    if (((c >= '0' && c <= '9') || (c == '-' && sb.length() == 0)) && sb.length() < 8) sb.appendCodePoint(c);
                } else if (c >= 32 && c != 127 && sb.length() < (fld == 0 ? 32 : 120)) sb.appendCodePoint(c);
            }
            return true;
        }

        @Override
        public void onClose() {
            exit();
        }
    }
}
