package io.github.markjoker.timelineplus.coord;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * GCJ-02 排除区域（港澳台）：这些地区的谷歌地图用 WGS-84 底图，不能套用大陆偏移。
 *
 * 边界来自资源文件 {@value #RESOURCE}（OpenStreetMap 数据，由 scripts/fetch_region_boundaries.py 生成），
 * 第一次用到时解析一次。资源缺失或损坏时视为没有排除区域。纯 Java，可单元测试。
 */
final class ExcludedRegions {
    static final String RESOURCE = "/region_boundaries.txt";

    /** 一个多边形：外边界加若干空洞，带外框用于快速排除。 */
    static final class Polygon {
        final String region;
        final List<double[]> rings = new ArrayList<>(); // 每个 ring 是 [lat0, lng0, lat1, lng1, ...]
        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;
        double minLng = Double.POSITIVE_INFINITY;
        double maxLng = Double.NEGATIVE_INFINITY;

        Polygon(String region) {
            this.region = region;
        }

        boolean contains(double lat, double lng) {
            if (lat < minLat || lat > maxLat || lng < minLng || lng > maxLng) return false;
            if (winding(rings.get(0), lat, lng) == 0) return false;
            for (int i = 1; i < rings.size(); i++) {
                if (winding(rings.get(i), lat, lng) != 0) return false; // 落在空洞里
            }
            return true;
        }
    }

    private ExcludedRegions() {
    }

    /** 延迟加载：第一次访问 POLYGONS 时才解析资源。 */
    private static final class Holder {
        static final List<Polygon> POLYGONS = load();
    }

    static boolean contains(double lat, double lng) {
        for (Polygon p : Holder.POLYGONS) {
            if (p.contains(lat, lng)) return true;
        }
        return false;
    }

    static List<Polygon> polygons() {
        return Holder.POLYGONS;
    }

    private static List<Polygon> load() {
        try (InputStream in = ExcludedRegions.class.getResourceAsStream(RESOURCE)) {
            if (in == null) return new ArrayList<>();
            return parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (IOException | RuntimeException e) {
            return new ArrayList<>();
        }
    }

    /** 解析资源文件格式；格式错误抛 IllegalArgumentException。 */
    static List<Polygon> parse(BufferedReader reader) throws IOException {
        List<Polygon> out = new ArrayList<>();
        String region = null;
        Polygon current = null;
        String line;
        while ((line = reader.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("region ")) {
                region = line.split("\\s+")[1];
                current = null;
            } else if (line.equals("polygon")) {
                if (region == null) throw new IllegalArgumentException("polygon before region");
                current = new Polygon(region);
                out.add(current);
            } else if (line.startsWith("ring ")) {
                if (current == null) throw new IllegalArgumentException("ring before polygon");
                current.rings.add(parseRing(line.substring(5), current));
            } else {
                throw new IllegalArgumentException("unknown line: " + line);
            }
        }
        for (Polygon p : out) {
            if (p.rings.isEmpty()) throw new IllegalArgumentException("polygon without rings");
        }
        return out;
    }

    private static double[] parseRing(String text, Polygon polygon) {
        String[] points = text.trim().split("\\s+");
        if (points.length < 3) throw new IllegalArgumentException("ring needs at least 3 points");
        double[] ring = new double[points.length * 2];
        boolean outer = polygon.rings.isEmpty();
        for (int i = 0; i < points.length; i++) {
            int comma = points[i].indexOf(',');
            if (comma < 0) throw new IllegalArgumentException("bad point: " + points[i]);
            double lat = Double.parseDouble(points[i].substring(0, comma));
            double lng = Double.parseDouble(points[i].substring(comma + 1));
            ring[2 * i] = lat;
            ring[2 * i + 1] = lng;
            if (outer) {
                polygon.minLat = Math.min(polygon.minLat, lat);
                polygon.maxLat = Math.max(polygon.maxLat, lat);
                polygon.minLng = Math.min(polygon.minLng, lng);
                polygon.maxLng = Math.max(polygon.maxLng, lng);
            }
        }
        return ring;
    }

    /**
     * 环绕数（winding number）：点在环内时非 0。逐条边看它向上或向下穿过点所在的纬线，
     * 并判断点在边的哪一侧。经度当 x、纬度当 y，环首尾是否重复都可以。
     */
    static int winding(double[] ring, double lat, double lng) {
        int wn = 0;
        int n = ring.length / 2;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double y0 = ring[2 * i], x0 = ring[2 * i + 1];
            double y1 = ring[2 * j], x1 = ring[2 * j + 1];
            if (y0 <= lat) {
                if (y1 > lat && side(x0, y0, x1, y1, lng, lat) > 0) wn++;
            } else if (y1 <= lat && side(x0, y0, x1, y1, lng, lat) < 0) {
                wn--;
            }
        }
        return wn;
    }

    /** 点 (x, y) 在有向边 (x0, y0)→(x1, y1) 左侧为正、右侧为负、共线为 0。 */
    private static double side(double x0, double y0, double x1, double y1, double x, double y) {
        return (x1 - x0) * (y - y0) - (x - x0) * (y1 - y0);
    }
}
