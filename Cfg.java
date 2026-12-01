package jm;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/** Все настройки мода (сохраняются в config/atlasnova/settings.properties). */
public final class Cfg {
    private Cfg() {}

    public static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("atlasnova");
    public static final String[] TYPES = {"Обычная", "Древняя", "Тёмная", "Чертёж", "Ретро"};
    public static final String[] SHAPES = {"Квадрат", "Круг", "Прямоугольник"};
    public static final String[] CORNERS = {"Слева сверху", "Справа сверху", "Слева снизу", "Справа снизу"};
    public static final String[] SIZES = {"Маленькая", "Средняя", "Большая"};
    public static final String[] QUALITY = {"Низкое", "Среднее", "Высокое"};
    public static final String[] RADIUS = {"Малый (3)", "Средний (5)", "Большой (8)"};
    public static final int[] STEPS = {1, 2, 4, 8, 16, 32};
    public static final int[] RADII = {3, 5, 8};
    public static final int[] CELL = {8, 6, 5};

    public static int type = 0, shape = 0, corner = 1, size = 1, zoom = 0, quality = 1, radius = 1;
    public static boolean mini = true, mobs = true, markers = true, beacons = true, scan = true, coords = true, labels = true;

    public static void load() {
        try {
            Path f = DIR.resolve("settings.properties");
            if (!Files.exists(f)) return;
            Properties p = new Properties();
            try (InputStream in = Files.newInputStream(f)) {
                p.load(in);
            }
            type = gi(p, "type", type, 4);
            shape = gi(p, "shape", shape, 2);
            corner = gi(p, "corner", corner, 3);
            size = gi(p, "size", size, 2);
            zoom = gi(p, "zoom2", zoom, 3);
            quality = gi(p, "quality", quality, 2);
            radius = gi(p, "radius", radius, 2);
            mini = gb(p, "mini", mini);
            mobs = gb(p, "mobs", mobs);
            markers = gb(p, "markers", markers);
            beacons = gb(p, "beacons", beacons);
            scan = gb(p, "scan", scan);
            coords = gb(p, "coords", coords);
            labels = gb(p, "labels", labels);
        } catch (Throwable t) {
            // игнорируем повреждённый файл
        }
    }

    public static void save() {
        try {
            Files.createDirectories(DIR);
            Properties p = new Properties();
            p.setProperty("type", "" + type);
            p.setProperty("shape", "" + shape);
            p.setProperty("corner", "" + corner);
            p.setProperty("size", "" + size);
            p.setProperty("zoom2", "" + zoom);
            p.setProperty("quality", "" + quality);
            p.setProperty("radius", "" + radius);
            p.setProperty("mini", "" + mini);
            p.setProperty("mobs", "" + mobs);
            p.setProperty("markers", "" + markers);
            p.setProperty("beacons", "" + beacons);
            p.setProperty("scan", "" + scan);
            p.setProperty("coords", "" + coords);
            p.setProperty("labels", "" + labels);
            try (OutputStream out = Files.newOutputStream(DIR.resolve("settings.properties"))) {
                p.store(out, "Atlas Nova");
            }
        } catch (Throwable t) {
            // не критично
        }
    }

    private static int gi(Properties p, String k, int def, int max) {
        try {
            int v = Integer.parseInt(p.getProperty(k, "" + def));
            return Math.max(0, Math.min(max, v));
        } catch (Exception e) {
            return def;
        }
    }

    private static boolean gb(Properties p, String k, boolean def) {
        String s = p.getProperty(k);
        return s == null ? def : Boolean.parseBoolean(s);
    }
}
