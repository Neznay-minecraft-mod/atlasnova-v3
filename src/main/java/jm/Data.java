package jm;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Данные: тайлы карты (скан), метки, рисунки, путь, скриншоты. */
public final class Data {
    private Data() {}

    // ---------- типы ----------
    public static final class Tile {
        public final int[] c = new int[256];      // ARGB, alpha 0xFE = вода, 0 = нет данных
        public final short[] h = new short[256];  // высота поверхности
    }

    public static final class Marker {
        public int x, y, z, icon;
        public int color = 0xFFFF5050;
        public String dim = "", name = "", desc = "", shot = "";
        public int[] pic; // 16x16 ARGB или null
    }

    public static final class Stroke {
        public String dim = "";
        public int color = 0xFFFF3030, size = 2;
        public int[] p = new int[32];
        public int n;

        public void add(int x, int z) {
            if (n + 2 > p.length) p = Arrays.copyOf(p, p.length * 2);
            p[n++] = x;
            p[n++] = z;
        }
    }

    public static final class Path3 {
        public int[] x, y, z;
        public int tx, tz;
        public String dim = "";
        public boolean failed;
    }

    public static final class Shot {
        public final String name;
        public volatile byte[] png;
        public volatile int tw, th;
        public volatile boolean loading, failed;
        public Identifier id;
        public long last;

        Shot(String n) {
            name = n;
        }
    }

    // ---------- состояние ----------
    public static final ExecutorService EX = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "atlasnova-io");
        t.setDaemon(true);
        return t;
    });
    static final Map<String, Map<Long, Tile>> tiles = new ConcurrentHashMap<>();
    public static volatile Map<Long, Tile> cur = new ConcurrentHashMap<>();
    public static String world = "", dim = "";
    public static final List<Marker> markers = new ArrayList<>();
    public static final List<Stroke> strokes = new ArrayList<>();
    public static volatile Path3 path;
    public static volatile int pathBest;
    public static volatile boolean pathBusy;
    public static volatile int scanVer;
    public static volatile boolean galleryDirty = true;

    public static final Path SHOTS = Cfg.DIR.resolve("shots");
    static final long START = System.currentTimeMillis();
    static final Set<String> seen = new HashSet<>();
    static final Map<String, Shot> shots = new ConcurrentHashMap<>();

    public static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    static String safe(String s) {
        return s.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    // ---------- вход в мир / измерение ----------
    public static String curKey = "";

    /** layer: "" для поверхности или "#cN" для пещерного слоя (шахтёрская карта). */
    public static void enter(String w, String d, String layer) {
        if (!w.equals(world)) {
            if (!world.isEmpty()) saveAll(true);
            tiles.clear();
            MapGfx.reset();
            markers.clear();
            strokes.clear();
            path = null;
            world = w;
            dim = "";
            curKey = "";
            loadMeta();
        }
        if (!d.equals(dim)) {
            dim = d;
            path = null;
        }
        String lk = d + layer;
        if (!lk.equals(curKey)) {
            curKey = lk;
            cur = tiles.computeIfAbsent(lk, k -> loadDim(k));
        }
    }

    public static void leave() {
        tiles.clear();
        MapGfx.reset();
        markers.clear();
        strokes.clear();
        world = "";
        dim = "";
        curKey = "";
        path = null;
        cur = new ConcurrentHashMap<>();
    }

    // ---------- чтение карты ----------
    public static final class Sampler {
        final Map<Long, Tile> m;
        long lk = Long.MIN_VALUE;
        Tile lt;

        public Sampler() {
            this(cur);
        }

        public Sampler(Map<Long, Tile> m) {
            this.m = m;
        }

        Tile t(int x, int z) {
            long k = key(x >> 4, z >> 4);
            if (k != lk || lt == null) {
                lt = m.get(k);
                lk = lt == null ? Long.MIN_VALUE : k;
            }
            return lt;
        }

        public int col(int x, int z) {
            Tile t = t(x, z);
            return t == null ? 0 : t.c[((z & 15) << 4) | (x & 15)];
        }

        public int h(int x, int z) {
            Tile t = t(x, z);
            if (t == null) return Fx.MIN;
            int i = ((z & 15) << 4) | (x & 15);
            return t.c[i] == 0 ? Fx.MIN : t.h[i];
        }
    }

    // ---------- цвета блоков из настоящих текстур ----------
    static final Map<Block, Integer> BCOL = new ConcurrentHashMap<>();

    /** 0 нет, 1 трава (биом), 2 листва (биом), 3 берёза, 4 ель. */
    static int tintKind(String p) {
        if (p.equals("grass_block") || p.equals("short_grass") || p.equals("tall_grass") || p.equals("fern") || p.equals("large_fern") || p.equals("sugar_cane")) return 1;
        if (p.equals("birch_leaves")) return 3;
        if (p.equals("spruce_leaves")) return 4;
        if (p.endsWith("oak_leaves") || p.equals("jungle_leaves") || p.equals("acacia_leaves") || p.equals("mangrove_leaves") || p.equals("vine") || p.equals("lily_pad")) return 2;
        return 0;
    }

    static BufferedImage readTex(String dir, String n) {
        try {
            java.util.Optional<net.minecraft.server.packs.resources.Resource> r = Minecraft.getInstance().getResourceManager()
                    .getResource(Identifier.fromNamespaceAndPath("minecraft", "textures/" + dir + "/" + n + ".png"));
            if (r.isEmpty()) return null;
            try (java.io.InputStream in = r.get().open()) {
                return ImageIO.read(in);
            }
        } catch (Throwable e) {
            return null;
        }
    }

    /** Средний цвет текстуры блока (без оттенка биома). */
    static int texColor(String p, BlockState st, ClientLevel lv, BlockPos pos) {
        String[] cand = {p + "_top", p, p + "_side", p + "_front"};
        for (String n : cand) {
            BufferedImage im = readTex("block", n);
            if (im == null) continue;
            int w = im.getWidth(), h = Math.min(im.getHeight(), w);
            long sr = 0, sg = 0, sb = 0, cnt = 0;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int v = im.getRGB(x, y);
                    if ((v >>> 24) < 40) continue;
                    sr += (v >> 16) & 255;
                    sg += (v >> 8) & 255;
                    sb += v & 255;
                    cnt++;
                }
            }
            if (cnt == 0) continue;
            return (((int) (sr / cnt)) << 16) | (((int) (sg / cnt)) << 8) | (int) (sb / cnt);
        }
        int rgb = st.getMapColor(lv, pos).col;
        return rgb == 0 ? 0x707070 : (rgb & 0xFFFFFF);
    }

    /** Цвет блока: текстура * оттенок биома. Руды скрыты (камень / глубинный сланец / незерак). */
    static int blockColor(BlockState st, ClientLevel lv, BlockPos pos, int y, boolean nether) {
        Block b = st.getBlock();
        String p = BuiltInRegistries.BLOCK.getKey(b).getPath();
        if (p.endsWith("_ore") || p.equals("ancient_debris")) {
            if (nether) return 0x6F3633;
            return y < 0 ? 0x4D4D4F : 0x7D7D7D;
        }
        Integer c = BCOL.get(b);
        if (c == null) {
            c = texColor(p, st, lv, pos);
            BCOL.put(b, c);
        }
        int kind = tintKind(p);
        if (kind == 0) return c;
        int t;
        if (kind == 1) t = BiomeColors.getAverageGrassColor(lv, pos);
        else if (kind == 2) t = BiomeColors.getAverageFoliageColor(lv, pos);
        else t = kind == 3 ? 0x80A755 : 0x619961;
        float gain = kind == 1 ? 1.2f : 1.05f;
        int rr = Math.min(255, (int) (((c >> 16) & 255) * ((t >> 16) & 255) / 255f * gain));
        int gg = Math.min(255, (int) (((c >> 8) & 255) * ((t >> 8) & 255) / 255f * gain));
        int bb = Math.min(255, (int) ((c & 255) * (t & 255) / 255f * gain));
        return (rr << 16) | (gg << 8) | bb;
    }

    // ---------- головы мобов: из текстур игры ----------
    static final Map<String, int[]> HEADS = new ConcurrentHashMap<>();
    static final int[] NOHEAD = new int[0];

    public static int[] headOf(String type) {
        int[] h = HEADS.get(type);
        if (h == null) {
            h = makeHead(type);
            HEADS.put(type, h);
        }
        return h == NOHEAD ? null : h;
    }

    static BufferedImage findEntityTex(String t) {
        String[] tries = {t + "/" + t, t + "/temperate_" + t, t + "/" + t + "_temperate", t, "zombie/" + t, "skeleton/" + t, t + "/" + t + "_default"};
        for (String n : tries) {
            BufferedImage im = readTex("entity", n);
            if (im != null) return im;
        }
        try {
            Map<Identifier, net.minecraft.server.packs.resources.Resource> m = Minecraft.getInstance().getResourceManager()
                    .listResources("textures/entity/" + t, id -> id.getPath().endsWith(".png"));
            String best = null;
            for (Identifier id : m.keySet()) {
                String p = id.getPath();
                if (p.contains("baby") || p.contains("overlay") || p.contains("saddle") || p.contains("armor") || p.contains("eyes") || p.contains("collar") || p.contains("bridle")) continue;
                if (best == null || p.compareTo(best) < 0) best = p;
            }
            if (best != null) {
                try (java.io.InputStream in = m.get(Identifier.fromNamespaceAndPath("minecraft", best)).open()) {
                    return ImageIO.read(in);
                }
            }
        } catch (Throwable e) {
            // нет текстуры
        }
        return null;
    }

    static int[] crop(BufferedImage im, int[] uv, float sc) {
        int[] px = new int[64];
        for (int j = 0; j < 8; j++) {
            for (int i = 0; i < 8; i++) {
                int sx = Math.min(im.getWidth() - 1, (int) ((uv[0] + (i + 0.5f) * uv[2] / 8f) * sc));
                int sy = Math.min(im.getHeight() - 1, (int) ((uv[1] + (j + 0.5f) * uv[3] / 8f) * sc));
                int v = im.getRGB(sx, sy);
                px[j * 8 + i] = (v >>> 24) < 40 ? 0 : (0xFF000000 | (v & 0xFFFFFF));
            }
        }
        return px;
    }

    static boolean good(int[] px) {
        int n = 0;
        long lum = 0;
        for (int p : px) {
            if ((p >>> 24) == 0) continue;
            n++;
            lum += (((p >> 16) & 255) * 3 + ((p >> 8) & 255) * 6 + (p & 255)) / 10;
        }
        return n >= 40 && lum / n >= 22;
    }

    static int[] makeHead(String t) {
        BufferedImage im = findEntityTex(t);
        if (im == null) return NOHEAD;
        float sc = im.getWidth() / 64f;
        int[] pref = null;
        switch (t) {
            case "cow": case "mooshroom": pref = new int[] {6, 6, 8, 8}; break;
            case "sheep": pref = new int[] {8, 8, 6, 6}; break;
            case "chicken": pref = new int[] {3, 3, 4, 6}; break;
            case "spider": case "cave_spider": pref = new int[] {40, 12, 8, 8}; break;
            case "villager": case "zombie_villager": case "witch": case "pillager": case "vindicator": case "evoker": case "illusioner": pref = new int[] {8, 10, 8, 10}; break;
            case "wolf": pref = new int[] {4, 4, 6, 6}; break;
            default: break;
        }
        int[][] cands = {pref, {8, 8, 8, 8}, {6, 6, 8, 8}, {4, 4, 6, 6}, {8, 10, 8, 10}, {3, 3, 4, 6}, {10, 10, 10, 10}, {5, 5, 6, 6}};
        for (int[] c : cands) {
            if (c == null) continue;
            int[] px = crop(im, c, sc);
            if (good(px)) return px;
        }
        long sr = 0, sg = 0, sb = 0, cnt = 0;
        for (int y = 0; y < im.getHeight(); y++) {
            for (int x = 0; x < im.getWidth(); x++) {
                int v = im.getRGB(x, y);
                if ((v >>> 24) < 40) continue;
                sr += (v >> 16) & 255;
                sg += (v >> 8) & 255;
                sb += v & 255;
                cnt++;
            }
        }
        if (cnt == 0) return NOHEAD;
        int[] px = new int[64];
        java.util.Arrays.fill(px, 0xFF000000 | (((int) (sr / cnt)) << 16) | (((int) (sg / cnt)) << 8) | (int) (sb / cnt));
        px[2 * 8 + 2] = 0xFF101010;
        px[2 * 8 + 5] = 0xFF101010;
        return px;
    }

    // ---------- скан мира ----------
    /** cave=true — слой пещер/шахт (срез 16 блоков вокруг игрока), иначе поверхность. */
    public static void scanChunk(ClientLevel lv, int cx, int cz, int py, boolean cave, boolean nether) {
        long k = key(cx, cz);
        Tile t = cur.get(k);
        if (t == null) {
            t = new Tile();
            cur.put(k, t);
        }
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int layerTop = py + 8, layerBot = py - 40;
        for (int z0 = 0; z0 < 16; z0++) {
            for (int x0 = 0; x0 < 16; x0++) {
                int x = cx * 16 + x0, z = cz * 16 + z0;
                int idx = (z0 << 4) | x0;
                int y;
                boolean rock = false;
                if (cave) {
                    y = Integer.MIN_VALUE;
                    for (int yy = layerTop; yy >= layerBot; yy--) {
                        BlockState a = lv.getBlockState(mp.set(x, yy, z));
                        if (a.isAir()) continue;
                        if (yy == layerTop) {
                            y = yy;
                            rock = true;
                            break;
                        }
                        BlockState up = lv.getBlockState(mp.set(x, yy + 1, z));
                        if (up.isAir() || !up.getFluidState().isEmpty()) {
                            y = yy;
                            break;
                        }
                    }
                    if (y == Integer.MIN_VALUE) continue;
                } else {
                    y = lv.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
                }
                if (y < -64) continue;
                BlockState st = lv.getBlockState(mp.set(x, y, z));
                if (st.isAir()) continue;
                int col;
                if (!st.getFluidState().isEmpty()) {
                    int dd = 0;
                    while (dd < 20 && !lv.getBlockState(mp.set(x, y - dd - 1, z)).getFluidState().isEmpty()) dd++;
                    if (st.getFluidState().is(FluidTags.WATER)) {
                        col = 0xFE000000 | Fx.mul(BiomeColors.getAverageWaterColor(lv, mp.set(x, y, z)) & 0xFFFFFF, 1f - Math.min(dd, 20) * 0.036f);
                    } else {
                        col = 0xFE000000 | 0xD8561B;
                    }
                } else {
                    int rgb = blockColor(st, lv, mp.set(x, y, z), y, nether);
                    col = (rock ? 0xFD000000 : 0xFF000000) | (rgb & 0xFFFFFF);
                }
                t.c[idx] = col;
                t.h[idx] = (short) y;
            }
        }
        MapGfx.markDirty(cx, cz);
        scanVer++;
    }

    // ---------- сохранение / загрузка ----------
    static Path fileMap(String d) {
        return Cfg.DIR.resolve("map_" + safe(world) + "_" + safe(d) + ".bin");
    }

    static Path fileMeta() {
        return Cfg.DIR.resolve("meta_" + safe(world) + ".txt");
    }

    static Map<Long, Tile> loadDim(String d) {
        Map<Long, Tile> m = new ConcurrentHashMap<>();
        try {
            Path f = fileMap(d);
            if (!Files.exists(f)) return m;
            try (DataInputStream in = new DataInputStream(new GZIPInputStream(Files.newInputStream(f), 65536))) {
                int n = in.readInt();
                for (int i = 0; i < n; i++) {
                    long k = in.readLong();
                    Tile t = new Tile();
                    for (int j = 0; j < 256; j++) t.c[j] = in.readInt();
                    for (int j = 0; j < 256; j++) t.h[j] = in.readShort();
                    m.put(k, t);
                }
            }
        } catch (Throwable e) {
            // частично загруженная карта — не страшно
        }
        return m;
    }

    static void writeDim(String w, String d, Map<Long, Tile> m) {
        try {
            Files.createDirectories(Cfg.DIR);
            Path f = Cfg.DIR.resolve("map_" + safe(w) + "_" + safe(d) + ".bin");
            Path tmp = Cfg.DIR.resolve("map_" + safe(w) + "_" + safe(d) + ".tmp");
            try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp), 65536))) {
                out.writeInt(m.size());
                for (Map.Entry<Long, Tile> e : m.entrySet()) {
                    out.writeLong(e.getKey());
                    Tile t = e.getValue();
                    for (int j = 0; j < 256; j++) out.writeInt(t.c[j]);
                    for (int j = 0; j < 256; j++) out.writeShort(t.h[j]);
                }
            }
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable e) {
            // не критично
        }
    }

    public static void saveAll(boolean async) {
        if (world.isEmpty()) return;
        final String w = world;
        final Map<String, Map<Long, Tile>> snap = new HashMap<>(tiles);
        saveMeta();
        Runnable r = () -> {
            for (Map.Entry<String, Map<Long, Tile>> e : snap.entrySet()) writeDim(w, e.getKey(), e.getValue());
        };
        if (async) EX.execute(r);
        else r.run();
    }

    static String esc(String s) {
        return s.replace("\\", "\\\\").replace("|", "\\p").replace("\n", "\\n").replace("\r", "");
    }

    static String unesc(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                b.append(n == 'p' ? '|' : n == 'n' ? '\n' : n);
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    public static void saveMeta() {
        if (world.isEmpty()) return;
        try {
            Files.createDirectories(Cfg.DIR);
            StringBuilder sb = new StringBuilder();
            for (Marker m : markers) {
                sb.append("M|").append(m.x).append('|').append(m.y).append('|').append(m.z).append('|')
                        .append(m.icon).append('|').append(m.color).append('|').append(esc(m.dim)).append('|')
                        .append(esc(m.name)).append('|').append(esc(m.desc)).append('|').append(esc(m.shot)).append('|');
                if (m.pic != null) {
                    for (int v : m.pic) sb.append(String.format("%08x", v));
                }
                sb.append('\n');
            }
            for (Stroke s : strokes) {
                sb.append("S|").append(esc(s.dim)).append('|').append(s.color).append('|').append(s.size).append('|');
                for (int i = 0; i < s.n; i++) {
                    if (i > 0) sb.append(',');
                    sb.append(s.p[i]);
                }
                sb.append('\n');
            }
            Files.writeString(fileMeta(), sb.toString(), StandardCharsets.UTF_8);
        } catch (Throwable e) {
            // не критично
        }
    }

    static void loadMeta() {
        try {
            Path f = fileMeta();
            if (!Files.exists(f)) return;
            try (BufferedReader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                String line;
                while ((line = r.readLine()) != null) {
                    String[] a = line.split("\\|", -1);
                    try {
                        if (a[0].equals("M") && a.length >= 10) {
                            Marker m = new Marker();
                            m.x = Integer.parseInt(a[1]);
                            m.y = Integer.parseInt(a[2]);
                            m.z = Integer.parseInt(a[3]);
                            m.icon = Integer.parseInt(a[4]);
                            m.color = Integer.parseInt(a[5]);
                            m.dim = unesc(a[6]);
                            m.name = unesc(a[7]);
                            m.desc = unesc(a[8]);
                            m.shot = unesc(a[9]);
                            if (a.length > 10 && a[10].length() == 2048) {
                                int[] p = new int[256];
                                for (int i = 0; i < 256; i++) p[i] = (int) Long.parseLong(a[10].substring(i * 8, i * 8 + 8), 16);
                                m.pic = p;
                            }
                            markers.add(m);
                        } else if (a[0].equals("S") && a.length >= 5) {
                            Stroke s = new Stroke();
                            s.dim = unesc(a[1]);
                            s.color = Integer.parseInt(a[2]);
                            s.size = Integer.parseInt(a[3]);
                            if (!a[4].isEmpty()) {
                                String[] v = a[4].split(",");
                                for (int i = 0; i + 1 < v.length; i += 2) s.add(Integer.parseInt(v[i]), Integer.parseInt(v[i + 1]));
                            }
                            strokes.add(s);
                        }
                    } catch (Exception ex) {
                        // пропускаем битую строку
                    }
                }
            }
        } catch (Throwable e) {
            // не критично
        }
    }

    // ---------- поиск пути (A*, по поверхности) ----------
    static boolean walk(Sampler s, int x, int z) {
        int c = s.col(x, z);
        return c != 0 && (c >>> 24) != 0xFE && (c >>> 24) != 0xFD;
    }

    static double octile(int x, int z, int tx, int tz) {
        int dx = Math.abs(x - tx), dz = Math.abs(z - tz);
        return Math.max(dx, dz) + 0.414 * Math.min(dx, dz);
    }

    public static void findPath(int sx, int sz, int tx, int tz) {
        pathBusy = true;
        final String d = dim;
        final Map<Long, Tile> m = cur;
        EX.execute(() -> {
            try {
                Path3 p = astar(m, sx, sz, tx, tz);
                p.dim = d;
                if (d.equals(dim)) path = p;
            } catch (Throwable e) {
                // нет пути
            }
            pathBusy = false;
        });
    }

    static Path3 astar(Map<Long, Tile> m, int sx, int sz, int tx, int tz) {
        Sampler s = new Sampler(m);
        HashMap<Long, Long> from = new HashMap<>();
        HashMap<Long, Float> g = new HashMap<>();
        PriorityQueue<long[]> pq = new PriorityQueue<>((a, b) -> Long.compare(a[0], b[0]));
        long sk = key(sx, sz), goal = key(tx, tz);
        g.put(sk, 0f);
        pq.add(new long[] {0, sk});
        long best = sk;
        double bestH = octile(sx, sz, tx, tz);
        boolean ok = false;
        int iter = 0;
        int[] dx = {1, -1, 0, 0, 1, 1, -1, -1};
        int[] dz = {0, 0, 1, -1, 1, -1, 1, -1};
        while (!pq.isEmpty() && iter++ < 60000) {
            long ck = pq.poll()[1];
            int cx = (int) (ck >> 32), cz = (int) ck;
            if (ck == goal) {
                ok = true;
                best = ck;
                break;
            }
            float cg = g.get(ck);
            int ch = s.h(cx, cz);
            if (ch == Fx.MIN) ch = 0;
            for (int d = 0; d < 8; d++) {
                int nx = cx + dx[d], nz = cz + dz[d];
                if (!walk(s, nx, nz)) continue;
                int nh = s.h(nx, nz);
                int dh = nh - ch;
                if (dh > 1 || dh < -3) continue;
                if (d >= 4 && (!walk(s, nx, cz) || !walk(s, cx, nz))) continue;
                float ng = cg + (d < 4 ? 1f : 1.414f) + Math.abs(dh) * 0.3f;
                long nk = key(nx, nz);
                Float og = g.get(nk);
                if (og == null || ng < og) {
                    g.put(nk, ng);
                    from.put(nk, ck);
                    double hh = octile(nx, nz, tx, tz);
                    pq.add(new long[] {(long) ((ng + 1.2 * hh) * 16), nk});
                    if (hh < bestH) {
                        bestH = hh;
                        best = nk;
                    }
                }
            }
        }
        ArrayList<Long> rev = new ArrayList<>();
        long k = best;
        int guard = 0;
        while (guard++ < 100000) {
            rev.add(k);
            if (k == sk) break;
            Long pr = from.get(k);
            if (pr == null) break;
            k = pr;
        }
        Collections.reverse(rev);
        Path3 p = new Path3();
        int n = rev.size();
        p.x = new int[n];
        p.y = new int[n];
        p.z = new int[n];
        for (int i = 0; i < n; i++) {
            long kk = rev.get(i);
            p.x[i] = (int) (kk >> 32);
            p.z[i] = (int) kk;
            int h = s.h(p.x[i], p.z[i]);
            p.y[i] = (h == Fx.MIN ? 64 : h) + 1;
        }
        p.tx = tx;
        p.tz = tz;
        p.failed = !ok;
        return p;
    }

    // ---------- скриншоты (F2) ----------
    public static void pollShots() {
        EX.execute(() -> {
            try {
                Path src = FabricLoader.getInstance().getGameDir().resolve("screenshots");
                if (!Files.isDirectory(src)) return;
                Files.createDirectories(SHOTS);
                try (java.util.stream.Stream<Path> st = Files.list(src)) {
                    for (Iterator<Path> it = st.iterator(); it.hasNext(); ) {
                        Path p = it.next();
                        String n = p.getFileName().toString();
                        if (!n.endsWith(".png") || seen.contains(n)) continue;
                        long lm = Files.getLastModifiedTime(p).toMillis();
                        long now = System.currentTimeMillis();
                        if (lm < START - 2000) {
                            seen.add(n);
                            continue;
                        }
                        if (now - lm < 1500) continue;
                        Files.copy(p, SHOTS.resolve(n), StandardCopyOption.REPLACE_EXISTING);
                        seen.add(n);
                        galleryDirty = true;
                    }
                }
            } catch (Throwable e) {
                // не критично
            }
        });
    }

    public static List<String> listShots() {
        List<String> r = new ArrayList<>();
        try {
            if (Files.isDirectory(SHOTS)) {
                try (java.util.stream.Stream<Path> st = Files.list(SHOTS)) {
                    for (Iterator<Path> it = st.iterator(); it.hasNext(); ) {
                        String n = it.next().getFileName().toString();
                        if (n.endsWith(".png")) r.add(n);
                    }
                }
            }
        } catch (Throwable e) {
            // пусто
        }
        Collections.sort(r, Collections.reverseOrder());
        return r;
    }

    /** Скриншот (реальная картинка, до 960 px по ширине). Текстура создаётся при первом рисовании. */
    public static Shot shot(String name) {
        Shot s = shots.computeIfAbsent(name, Shot::new);
        s.last = System.currentTimeMillis();
        if (s.id == null && s.png == null && !s.loading && !s.failed) {
            s.loading = true;
            EX.execute(() -> load(s));
        }
        return s;
    }

    static void load(Shot s) {
        try {
            BufferedImage im = ImageIO.read(SHOTS.resolve(s.name).toFile());
            if (im == null) throw new RuntimeException("no image");
            int iw = im.getWidth(), ih = im.getHeight();
            double sc = Math.min(1.0, 960.0 / iw);
            int w = Math.max(1, (int) (iw * sc)), h = Math.max(1, (int) (ih * sc));
            BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g2 = o.createGraphics();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(im, 0, 0, w, h, null);
            g2.dispose();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            ImageIO.write(o, "png", bo);
            s.tw = w;
            s.th = h;
            s.png = bo.toByteArray();
        } catch (Throwable e) {
            s.failed = true;
        }
        s.loading = false;
    }

    /** Только в основном потоке: создаёт GPU-текстуру из загруженных байтов. */
    public static Identifier texOf(Shot s) {
        s.last = System.currentTimeMillis();
        if (s.id != null) return s.id;
        byte[] b = s.png;
        if (b == null) return null;
        try {
            NativeImage img = NativeImage.read(new ByteArrayInputStream(b));
            DynamicTexture t = new DynamicTexture(() -> "atlasnova " + s.name, img);
            Identifier id = Identifier.fromNamespaceAndPath("jmlite", "shot/" + Integer.toHexString(s.name.hashCode()) + "_" + System.nanoTime());
            Minecraft.getInstance().getTextureManager().register(id, t);
            s.id = id;
            s.png = null;
            return id;
        } catch (Throwable e) {
            s.png = null;
            s.failed = true;
            return null;
        }
    }

    /** Освобождает текстуры, которые давно не рисовались. */
    public static void cleanupShots() {
        long now = System.currentTimeMillis();
        for (Shot s : shots.values()) {
            if (now - s.last < 20000) continue;
            if (s.id != null) {
                try {
                    Minecraft.getInstance().getTextureManager().release(s.id);
                } catch (Throwable e) {
                    // ignore
                }
                s.id = null;
            }
            s.png = null;
        }
    }
}
