package jm;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import javax.imageio.ImageIO;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Рисование: прямоугольники с объединением, иконки-пиксели, темы карты, 2D/3D сборка, палитра. */
public final class Fx {
    private Fx() {}

    public static final int MIN = Integer.MIN_VALUE;

    // ---------- текст ----------
    public static Font font() {
        return Minecraft.getInstance().font;
    }

    public static int w(String s) {
        return font().width(s);
    }

    public static void t(GuiGraphicsExtractor g, String s, int x, int y, int col) {
        g.text(font(), s, x, y, col, false);
    }

    public static void ts(GuiGraphicsExtractor g, String s, int x, int y, int col) {
        g.text(font(), s, x, y, col, true);
    }

    // ---------- кэш прямоугольников ----------
    public static final class Rects {
        public int n;
        int[] x = new int[512], y = new int[512], w = new int[512], h = new int[512], c = new int[512];

        public void clear() {
            n = 0;
        }

        public void add(int px, int py, int pw, int ph, int col) {
            if (n > 0) {
                int l = n - 1;
                if (y[l] == py && h[l] == ph && c[l] == col && x[l] + w[l] == px) {
                    w[l] += pw;
                    return;
                }
            }
            if (n == x.length) {
                int m = n * 2;
                x = Arrays.copyOf(x, m);
                y = Arrays.copyOf(y, m);
                w = Arrays.copyOf(w, m);
                h = Arrays.copyOf(h, m);
                c = Arrays.copyOf(c, m);
            }
            x[n] = px;
            y[n] = py;
            w[n] = pw;
            h[n] = ph;
            c[n] = col;
            n++;
        }

        public void draw(GuiGraphicsExtractor g, int ox, int oy) {
            for (int i = 0; i < n; i++) g.fill(ox + x[i], oy + y[i], ox + x[i] + w[i], oy + y[i] + h[i], c[i]);
        }
    }

    public static Rects pixRects(int[] px, int w, int h, int cell) {
        Rects r = new Rects();
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) r.add(i * cell, j * cell, cell, cell, px[j * w + i]);
        return r;
    }

    // ---------- цвета ----------
    public static int mul(int rgb, float f) {
        int r = Math.min(255, Math.max(0, (int) (((rgb >> 16) & 255) * f)));
        int g = Math.min(255, Math.max(0, (int) (((rgb >> 8) & 255) * f)));
        int b = Math.min(255, Math.max(0, (int) ((rgb & 255) * f)));
        return (r << 16) | (g << 8) | b;
    }

    public static int hsv(float h, float s, float v) {
        h = h - (float) Math.floor(h);
        float h6 = h * 6f;
        int i = (int) h6;
        float f = h6 - i;
        float p = v * (1 - s), q = v * (1 - s * f), t = v * (1 - s * (1 - f));
        float r, g, b;
        switch (i % 6) {
            case 0: r = v; g = t; b = p; break;
            case 1: r = q; g = v; b = p; break;
            case 2: r = p; g = v; b = t; break;
            case 3: r = p; g = q; b = v; break;
            case 4: r = t; g = p; b = v; break;
            default: r = v; g = p; b = q; break;
        }
        return ((int) (r * 255 + .5f) << 16) | ((int) (g * 255 + .5f) << 8) | (int) (b * 255 + .5f);
    }

    public static float[] toHsv(int c) {
        float r = ((c >> 16) & 255) / 255f, g = ((c >> 8) & 255) / 255f, b = (c & 255) / 255f;
        float mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b)), d = mx - mn, h = 0;
        if (d > 0) {
            if (mx == r) h = ((g - b) / d) % 6;
            else if (mx == g) h = (b - r) / d + 2;
            else h = (r - g) / d + 4;
            h /= 6;
            if (h < 0) h += 1;
        }
        return new float[] {h, mx == 0 ? 0 : d / mx, mx};
    }

    // ---------- темы карты ----------
    public static final int[] BG = {0xFF14181C, 0xFFD2BF90, 0xFF050505, 0xFF072A55, 0xFF020A02};

    public static int themed(int type, int col, float shade, boolean edge) {
        boolean wat = (col >>> 24) == 0xFE;
        int r = (col >> 16) & 255, g = (col >> 8) & 255, b = col & 255;
        float lum = (0.3f * r + 0.59f * g + 0.11f * b) / 255f;
        float sh = (1f + shade * 0.1f) * ((col >>> 24) == 0xFD ? 0.55f : 1f);
        switch (type) {
            case 1: {
                if (edge) return 0xFF111111;
                int base = wat ? 0xC9BE94 : 0xE6D3A3;
                float k = wat ? 0.95f : (0.78f + 0.3f * lum);
                return 0xFF000000 | mul(base, k * sh);
            }
            case 2: {
                if (edge) return 0xFF000000;
                if (wat) return 0xFF0A1830;
                int v = (int) (Math.min(1f, lum * 0.75f * sh + 0.05f) * 255);
                return 0xFF000000 | (v << 16) | (v << 8) | v;
            }
            case 3: {
                if (edge) return 0xFFFFFFFF;
                if (wat) return 0xFF08306B;
                return 0xFF000000 | mul(0x1E6BC0, 0.5f + 0.7f * lum * sh);
            }
            case 4: {
                if (edge) return 0xFF39FF14;
                int v = (int) (Math.min(1f, (wat ? 0.15f : lum) * sh) * 255);
                return 0xFF000000 | ((v / 6) << 16) | (Math.max(v, 25) << 8) | (v / 4);
            }
            default:
                return 0xFF000000 | mul(col & 0xFFFFFF, sh);
        }
    }

    /** Обычная 2D-карта: gw x gh клеток по cp пикселей, каждая клетка = step блоков. */
    public static void build2D(Rects out, int cx, int cz, int step, int gw, int gh, int cp, int type, int ox, int oy, int shape) {
        out.clear();
        Data.Sampler s = new Data.Sampler();
        int hx = gw / 2, hy = gh / 2;
        for (int j = 0; j < gh; j++) {
            for (int i = 0; i < gw; i++) {
                if (shape == 1) {
                    float dx = (i + 0.5f - gw / 2f) / (gw / 2f), dy = (j + 0.5f - gh / 2f) / (gh / 2f);
                    if (dx * dx + dy * dy > 1f) continue;
                }
                int x = cx + (i - hx) * step, z = cz + (j - hy) * step;
                int c = s.col(x, z);
                if (c == 0) continue;
                int h = s.h(x, z), hw = s.h(x - step, z), hn = s.h(x, z - step);
                int sd = 0;
                if (hw != MIN && hn != MIN) sd = Math.max(-3, Math.min(3, (h - hw) + (h - hn)));
                boolean edge = false;
                if (type != 0) {
                    boolean w0 = (c >>> 24) == 0xFE;
                    int cw = s.col(x - step, z), cn = s.col(x, z - step);
                    edge = (cw != 0 && ((cw >>> 24) == 0xFE) != w0) || (cn != 0 && ((cn >>> 24) == 0xFE) != w0)
                            || (hw != MIN && Math.abs(h - hw) >= 4) || (hn != MIN && Math.abs(h - hn) >= 4);
                }
                out.add(ox + i * cp, oy + j * cp, cp, cp, themed(type, c, sd, edge));
            }
        }
    }

    /** Псевдо-3D: столбцы с высотой, вид под наклоном tilt (0..1) и поворотом yaw. */
    public static void build3D(Rects out, int cx, int cz, int step, int gw, int gh, int cp, int type, float tilt, float yaw, int midX, int midY, int baseH) {
        out.clear();
        Data.Sampler s = new Data.Sampler();
        int n = gw * gh;
        long[] keys = new long[n];
        float cs = (float) Math.cos(yaw), sn = (float) Math.sin(yaw);
        int cnt = 0;
        for (int j = 0; j < gh; j++) {
            for (int i = 0; i < gw; i++) {
                float dx = i - gw / 2f + 0.5f, dz = j - gh / 2f + 0.5f;
                float rz = dx * sn + dz * cs;
                keys[cnt++] = ((long) ((rz + 4000f) * 1000f) << 24) | (long) (j * gw + i);
            }
        }
        Arrays.sort(keys, 0, cnt);
        float k = 1f - 0.5f * tilt;
        float vs = cp / (float) step * 0.8f * tilt;
        int sxw = Math.round(sn), szw = Math.round(cs);
        for (int q = 0; q < cnt; q++) {
            int idx = (int) (keys[q] & 0xFFFFFF);
            int i = idx % gw, j = idx / gw;
            float dx = i - gw / 2f + 0.5f, dz = j - gh / 2f + 0.5f;
            float rx = dx * cs - dz * sn, rz = dx * sn + dz * cs;
            int x = cx + (i - gw / 2) * step, z = cz + (j - gh / 2) * step;
            int c = s.col(x, z);
            if (c == 0) continue;
            int h = s.h(x, z);
            float sy = midY + rz * cp * k - (h - baseH) * vs;
            int px = Math.round(midX + rx * cp - cp / 2f), py = Math.round(sy - cp * k / 2f);
            int ph = Math.max(1, Math.round(cp * k)) + 1;
            int top = themed(type, c, 0, false);
            int hf = s.h(x + sxw * step, z + szw * step);
            if (hf == MIN) hf = h;
            int side = Math.min(60, Math.round((h - hf) * vs));
            if (side >= 1) out.add(px, py + ph, cp + 1, side, 0xFF000000 | mul(top & 0xFFFFFF, 0.6f));
            out.add(px, py, cp + 1, ph, top);
        }
    }

    /** Рисует реальный скриншот, вписывая в рамку w x h (без искажения пропорций). */
    public static boolean drawShot(GuiGraphicsExtractor g, Data.Shot s, int x, int y, int w, int h) {
        Identifier id = Data.texOf(s);
        if (id == null) {
            g.fill(x, y, x + w, y + h, 0xFF2A2A2A);
            t(g, s.failed ? "x" : "...", x + w / 2 - 4, y + h / 2 - 4, 0xFFAAAAAA);
            return false;
        }
        float sc = Math.min(w / (float) s.tw, h / (float) s.th);
        int dw = Math.max(1, (int) (s.tw * sc)), dh = Math.max(1, (int) (s.th * sc));
        g.blit(RenderPipelines.GUI_TEXTURED, id, x + (w - dw) / 2, y + (h - dh) / 2, 0f, 0f, dw, dh, s.tw, s.th, s.tw, s.th);
        return true;
    }

    // ---------- карта-картинка (одна текстура вместо тысяч квадратов) ----------
    static final ArrayList<Object[]> trash = new ArrayList<>();
    static int mapCounter;

    public static void flushTrash() {
        long now = System.currentTimeMillis();
        for (int i = trash.size() - 1; i >= 0; i--) {
            Object[] o = trash.get(i);
            if (now - (Long) o[1] > 600) {
                try {
                    Minecraft.getInstance().getTextureManager().release((Identifier) o[0]);
                } catch (Throwable e) {
                    // ignore
                }
                trash.remove(i);
            }
        }
    }

    public static final class MapTex {
        public Identifier id;
        public int w, h;

        public void set(int[] argb, int w, int h) {
            try {
                BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                im.setRGB(0, 0, w, h, argb, 0, w);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                ImageIO.write(im, "png", bo);
                NativeImage ni = NativeImage.read(new ByteArrayInputStream(bo.toByteArray()));
                DynamicTexture t = new DynamicTexture(() -> "atlasnova map", ni);
                Identifier nid = Identifier.fromNamespaceAndPath("jmlite", "map/" + (mapCounter++));
                Minecraft.getInstance().getTextureManager().register(nid, t);
                if (id != null) trash.add(new Object[] {id, System.currentTimeMillis()});
                id = nid;
                this.w = w;
                this.h = h;
            } catch (Throwable e) {
                // оставляем прошлую картинку
            }
        }

        public void draw(GuiGraphicsExtractor g, int x, int y, int dw, int dh) {
            if (id != null) g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, 0f, 0f, dw, dh, w, h, w, h);
        }

        public void free() {
            if (id != null) trash.add(new Object[] {id, System.currentTimeMillis()});
            id = null;
        }
    }

    /** Пиксельная карта: 1 пиксель = step блоков. Тени по рельефу, глубина воды, лёгкий шум как у текстур. */
    public static int[] img(int cx, int cz, int step, int w, int h, int type, int shape) {
        int[] o = new int[w * h];
        Data.Sampler s = new Data.Sampler();
        int hx = w / 2, hy = h / 2;
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                if (shape == 1) {
                    float dx = (i + 0.5f - w / 2f) / (w / 2f), dy = (j + 0.5f - h / 2f) / (h / 2f);
                    if (dx * dx + dy * dy > 1f) continue;
                }
                int x = cx + (i - hx) * step, z = cz + (j - hy) * step;
                int c = s.col(x, z);
                if (c == 0) continue;
                int hh = s.h(x, z), hw = s.h(x - step, z), hn = s.h(x, z - step);
                float sd = 0;
                if (hw != MIN && hn != MIN) sd = Math.max(-4f, Math.min(4f, ((hh - hw) + (hh - hn)) * 0.8f));
                float noise = (((x * 73856093) ^ (z * 19349663)) >>> 9 & 15) / 15f - 0.5f;
                if (step <= 2 && (((x & 15) == 0) || ((z & 15) == 0))) sd -= 0.6f;
                boolean edge = false;
                if (type != 0) {
                    boolean w0 = (c >>> 24) == 0xFE;
                    int cw = s.col(x - step, z), cn = s.col(x, z - step);
                    edge = (cw != 0 && ((cw >>> 24) == 0xFE) != w0) || (cn != 0 && ((cn >>> 24) == 0xFE) != w0)
                            || (hw != MIN && Math.abs(hh - hw) >= 4) || (hn != MIN && Math.abs(hh - hn) >= 4);
                }
                o[j * w + i] = themed(type, c, sd + noise * 0.7f, edge);
            }
        }
        return o;
    }

    static final java.util.Map<String, MapTex> HT = new java.util.HashMap<>();

    /** Голова моба из текстуры игры (чёткая, масштабируется). Враждебные в красной рамке, мирные в зелёной. */
    public static void drawHead(GuiGraphicsExtractor g, String type, int cx, int cy, boolean hostile, int size) {
        int oc = hostile ? 0xFFFF3030 : 0xFF40E040;
        int hs = size / 2;
        g.fill(cx - hs - 2, cy - hs - 2, cx + hs + 2, cy + hs + 2, 0xFF000000);
        g.fill(cx - hs - 1, cy - hs - 1, cx + hs + 1, cy + hs + 1, oc);
        int[] px = Data.headOf(type);
        if (px == null) {
            g.fill(cx - hs, cy - hs, cx + hs, cy + hs, 0xFF000000 | (type.hashCode() & 0x7F7F7F) | 0x303030);
            t(g, type.isEmpty() ? "?" : type.substring(0, 1).toUpperCase(), cx - 2, cy - 4, 0xFFFFFFFF);
            return;
        }
        MapTex tex = HT.get(type);
        if (tex == null) {
            tex = new MapTex();
            tex.set(px, 8, 8);
            HT.put(type, tex);
        }
        tex.draw(g, cx - hs, cy - hs, hs * 2, hs * 2);
    }

    /** Один пиксель карты = один блок: цвет по текстуре, рельеф со светом с северо-запада, лёгкий шум. */
    public static int texel(Data.Sampler s, int x, int z, int type) {
        int c = s.col(x, z);
        if (c == 0) return 0;
        int hh = s.h(x, z), hw = s.h(x - 1, z), he = s.h(x + 1, z), hn = s.h(x, z - 1), hs = s.h(x, z + 1);
        float sd = 0;
        if (hw != MIN && he != MIN && hn != MIN && hs != MIN) sd = Math.max(-4f, Math.min(4f, ((he - hw) + (hs - hn)) * 0.9f));
        float noise = (((x * 73856093) ^ (z * 19349663)) >>> 9 & 15) / 15f - 0.5f;
        if (((x & 15) == 0) || ((z & 15) == 0)) sd -= 0.8f;
        if ((c >>> 24) != 0xFE && hw != MIN && hn != MIN && ((hh >> 2) != (hw >> 2) || (hh >> 2) != (hn >> 2))) sd -= 0.9f;
        boolean edge = false;
        if (type != 0) {
            boolean w0 = (c >>> 24) == 0xFE;
            int cw = s.col(x - 1, z), cn = s.col(x, z - 1);
            edge = (cw != 0 && ((cw >>> 24) == 0xFE) != w0) || (cn != 0 && ((cn >>> 24) == 0xFE) != w0)
                    || (hw != MIN && Math.abs(hh - hw) >= 4) || (hn != MIN && Math.abs(hh - hn) >= 4);
        }
        return themed(type, c, sd + noise * 0.5f, edge);
    }

    // ---------- линия ----------
    public static void line(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int col, int th) {
        int dx = x1 - x0, dy = y1 - y0;
        int n = Math.max(Math.abs(dx), Math.abs(dy));
        if (n == 0) {
            g.fill(x0, y0, x0 + th, y0 + th, col);
            return;
        }
        int st = Math.max(1, th);
        for (int i = 0; i <= n; i += st) {
            int x = x0 + dx * i / n, y = y0 + dy * i / n;
            g.fill(x, y, x + th, y + th, col);
        }
    }

    public static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h, int col) {
        g.fill(x, y, x + w, y + 1, col);
        g.fill(x, y + h - 1, x + w, y + h, col);
        g.fill(x, y, x + 1, y + h, col);
        g.fill(x + w - 1, y, x + w, y + h, col);
    }

    // ---------- пиксельные картинки ----------
    public static final class Pat {
        final int[][] runs;
        public final int w, h;

        Pat(String... rows) {
            h = rows.length;
            w = rows[0].length();
            ArrayList<int[]> l = new ArrayList<>();
            for (int r = 0; r < rows.length; r++) {
                String s = rows[r];
                int i = 0;
                while (i < s.length()) {
                    char ch = s.charAt(i);
                    if (ch == '.') {
                        i++;
                        continue;
                    }
                    int j = i;
                    while (j < s.length() && s.charAt(j) == ch) j++;
                    l.add(new int[] {r, i, j - i, ch == '#' ? 0 : ch == 'o' ? 1 : 2});
                    i = j;
                }
            }
            runs = l.toArray(new int[0][]);
        }

        public void draw(GuiGraphicsExtractor g, int x, int y, int s, int main) {
            for (int[] r : runs) {
                int c = r[3] == 0 ? main : r[3] == 1 ? 0xFF101010 : 0xFFFFFFFF;
                g.fill(x + r[1] * s, y + r[0] * s, x + (r[1] + r[2]) * s, y + (r[0] + 1) * s, c);
            }
        }
    }

    /** 16 иконок для меток. */
    public static final Pat[] ICONS = {
        new Pat("..oooo..", ".o####o.", ".o#ww#o.", ".o####o.", "..o##o..", "..o##o..", "...oo...", "...o...."),
        new Pat("...oo...", "..o##o..", ".o####o.", "oo####oo", ".o#oo#o.", ".o#oo#o.", ".o#oo#o.", ".oooooo."),
        new Pat("...oo...", "...##...", "oo####oo", ".o####o.", "..o##o..", ".o#oo#o.", ".o#..#o.", "..o..o.."),
        new Pat(".oo..oo.", "o##oo##o", "o#w####o", "o######o", ".o####o.", "..o##o..", "...oo...", "........"),
        new Pat(".oooooo.", "o######o", "o#o##o#o", "o######o", ".o####o.", ".o#oo#o.", "..oooo..", "........"),
        new Pat("..oooo..", ".o#ww#o.", "o##w###o", "oooooooo", ".o####o.", "..o##o..", "...oo...", "........"),
        new Pat(".ooooo..", "o#####o.", "oo.o.##o", "...o..#o", "..o...o.", ".o......", "o.......", "........"),
        new Pat("......oo", ".....o#o", "....o#o.", "o..o#o..", ".oo#o...", "..oo....", ".o#o....", "o..o...."),
        new Pat("..oooo..", ".o####o.", "o######o", "o######o", ".o####o.", "..o##o..", "...oo...", "...oo..."),
        new Pat("...oo...", "..o##o..", "..o##o..", ".o#w##o.", "o#w####o", "o######o", ".o####o.", "..oooo.."),
        new Pat("oo......", "o#oooo..", "o#####o.", "o####o..", "o###o...", "o#oo....", "o.......", "o......."),
        new Pat("oo....oo", "o#o..o#o", ".o#oo#o.", "..o##o..", "..o##o..", ".o#oo#o.", "o#o..o#o", "oo....oo"),
        new Pat("oooooooo", "o######o", "o######o", "oooooooo", "o##ww##o", "o##ww##o", "o######o", "oooooooo"),
        new Pat(".oooooo.", "o######o", "o#oooo#o", "o#o..o#o", "o#o..o#o", "o#oooo#o", "o######o", ".oooooo."),
        new Pat("........", "oooooooo", "owww###o", "owww###o", "oooooooo", "o......o", "o......o", "........"),
        new Pat("...ooo..", "..o##o..", ".o##o...", "o###oo..", ".ooo##o.", "...o##o.", "..o##o..", "..oo...."),
    };

    public static final Pat HUMAN = new Pat("..oooo..", ".o####o.", ".o####o.", "..oooo..", ".oooooo.", "o######o", "o#oooo#o", "o######o", ".oo..oo.", ".o#..#o.", ".o#..#o.", ".oo..oo.");

    /** Значки кнопок слева: настройки, тип, метка(ICONS[0]), карандаш, ластик, линейка, путь, призрак, 3D, камера, форма, центр, корзина. */
    public static final Pat[] BTN = {
        // 0 настройки
        new Pat("...#..#...", ".#.####.#.", "..######..", "###....###", ".##....##.", ".##....##.", "###....###", "..######..", ".#.####.#.", "...#..#..."),
        // 1 тип карты (слои)
        new Pat("....##....", "..######..", ".########.", "..######..", "....##....", "..........", ".########.", "..######..", "....##....", ".........."),
        // 2 метка
        new Pat("...####...", "..######..", ".###..###.", ".###..###.", "..######..", "...####...", "....##....", "....##....", ".....#....", ".........."),
        // 3 карандаш
        new Pat("........##", ".......###", "......###.", ".....###..", "....###...", "...###....", "..###.....", ".###w.....", "#ww.......", "##........"),
        // 4 ластик
        new Pat("..........", "....####..", "...#####..", "..#####...", ".#####....", "#####www..", ".####www..", "..#.......", "##########", ".........."),
        // 5 линейка
        new Pat("..........", "..........", "##########", "#.#.#.#.##", "#.#.#.#.##", "#........#", "##########", "..........", "..........", ".........."),
        // 6 путь
        new Pat("......##..", ".....####.", "....######", "...#.##...", "..#..##...", ".#...##...", "#....##...", "#.........", "#.........", "#........."),
        // 7 призрак
        new Pat("...####...", "..######..", "..#w##w#..", "..######..", "..######..", ".########.", ".########.", ".########.", ".#.##.##.#", "..#..#..#."),
        // 8 3D куб
        new Pat("....##....", "..######..", ".###..###.", "##.####.##", "##.#..#.##", "##.#..#.##", ".###..###.", "..######..", "....##....", ".........."),
        // 9 скриншоты
        new Pat("..........", "...####...", "##########", "#........#", "#..####..#", "#.######.#", "#.######.#", "#..####..#", "#........#", "##########"),
        // 10 форма
        new Pat("#######...", "#.....#...", "#..####...", "#.##..##..", "#.#....#..", "#.##..##..", "#..####...", "#.....#...", "#######...", ".........."),
        // 11 к игроку
        new Pat("....##....", "....##....", "..######..", "..#....#..", "###....###", "###....###", "..#....#..", "..######..", "....##....", "....##...."),
        // 12 убрать
        new Pat("...####...", "##########", ".#......#.", ".#.#.#..#.", ".#.#.#..#.", ".#.#.#..#.", ".#.#.#..#.", ".#......#.", ".########.", ".........."),
    };

    public static void drawPic(GuiGraphicsExtractor g, int[] pic, int x, int y, int s) {
        for (int j = 0; j < 16; j++) {
            int i = 0;
            while (i < 16) {
                int c = pic[j * 16 + i];
                if ((c >>> 24) == 0) {
                    i++;
                    continue;
                }
                int k = i;
                while (k < 16 && pic[j * 16 + k] == c) k++;
                g.fill(x + i * s, y + j * s, x + k * s, y + (j + 1) * s, c);
                i = k;
            }
        }
    }

    // ---------- палитра (как на фото: квадрат цвета + полоса оттенка + полоса прозрачности) ----------
    public static final class Pick {
        public float h = 0f, s = 0.9f, v = 1f, a = 1f;
        int px, py, bw = 10, part, lgw, lgh;
        boolean al;
        float lastH = -1f;
        final Rects sv = new Rects();

        public int rgb() {
            return hsv(h, s, v) & 0xFFFFFF;
        }

        public int argb() {
            return ((int) (a * 255 + 0.5f) << 24) | rgb();
        }

        public void set(int c) {
            float[] f = toHsv(c);
            h = Math.min(0.999f, f[0]);
            s = f[1];
            v = f[2];
            a = ((c >>> 24) & 255) / 255f;
            lastH = -1f;
        }

        public int totalW() {
            return lgw * 4 + 4 + bw + (al ? 4 + bw : 0);
        }

        public void draw(GuiGraphicsExtractor g, int x, int y, int w, int hh, boolean alpha) {
            px = x;
            py = y;
            al = alpha;
            int cell = 4;
            int gw = Math.max(2, w / cell), gh = Math.max(2, hh / cell);
            if (lastH != h || lgw != gw || lgh != gh) {
                lastH = h;
                lgw = gw;
                lgh = gh;
                sv.clear();
                for (int j = 0; j < gh; j++)
                    for (int i = 0; i < gw; i++) sv.add(i * cell, j * cell, cell, cell, 0xFF000000 | hsv(h, i / (gw - 1f), 1f - j / (gh - 1f)));
            }
            sv.draw(g, x, y);
            int sw = gw * cell, sh = gh * cell;
            int mx = x + Math.round(s * (sw - 1)), my = y + Math.round((1 - v) * (sh - 1));
            frame(g, mx - 3, my - 3, 7, 7, 0xFFFFFFFF);
            frame(g, mx - 2, my - 2, 5, 5, 0xFF000000);
            int hx = x + sw + 4;
            for (int k = 0; k < 24; k++) g.fill(hx, y + k * sh / 24, hx + bw, y + (k + 1) * sh / 24, 0xFF000000 | hsv(k / 24f, 1f, 1f));
            int hy = y + Math.round(h * sh);
            g.fill(hx - 1, hy - 1, hx + bw + 1, hy + 1, 0xFFFFFFFF);
            if (alpha) {
                int ax = hx + bw + 4;
                for (int k = 0; k < 12; k++) {
                    int y0 = y + k * sh / 12, y1 = y + (k + 1) * sh / 12;
                    g.fill(ax, y0, ax + bw, y1, (k % 2 == 0) ? 0xFFCCCCCC : 0xFF888888);
                    int al8 = (int) ((1f - k / 11f) * 255);
                    g.fill(ax, y0, ax + bw, y1, (al8 << 24) | rgb());
                }
                int ay = y + Math.round((1 - a) * sh);
                g.fill(ax - 1, ay - 1, ax + bw + 1, ay + 1, 0xFFFFFFFF);
            }
        }

        public boolean press(int mx, int my) {
            int sw = lgw * 4, sh = lgh * 4;
            if (my >= py && my < py + sh) {
                if (mx >= px && mx < px + sw) {
                    part = 1;
                } else if (mx >= px + sw + 4 && mx < px + sw + 4 + bw) {
                    part = 2;
                } else if (al && mx >= px + sw + 8 + bw && mx < px + sw + 8 + 2 * bw) {
                    part = 3;
                }
            }
            if (part != 0) {
                move(mx, my);
                return true;
            }
            return false;
        }

        public void move(int mx, int my) {
            int sw = lgw * 4, sh = lgh * 4;
            if (part == 1) {
                s = cl((mx - px) / (sw - 1f));
                v = 1f - cl((my - py) / (sh - 1f));
            } else if (part == 2) {
                h = Math.min(0.999f, cl((my - py) / (float) sh));
            } else if (part == 3) {
                a = 1f - cl((my - py) / (float) sh);
            }
        }

        public boolean active() {
            return part != 0;
        }

        public void release() {
            part = 0;
        }

        static float cl(float v) {
            return Math.max(0f, Math.min(1f, v));
        }
    }
}
