package io.github.markjoker.timelineplus.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class GpxTest {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final long GAP = TrackSegments.MIN_GAP_MILLIS;
    /** 2026-12-20 08:00:00.123 北京时间。 */
    private static final long T0 = 1_797_724_800_123L;

    private static List<TrackPoint> sample() {
        return Arrays.asList(
                new TrackPoint(T0, 31.2304161, 121.4737012, 4.8f, 12.5, 1.25f, 87f, 14, TrackPoint.SOURCE_LOCAL),
                new TrackPoint(T0 + 30_000, 31.2305, 121.4738, 6f, Double.NaN, Float.NaN, Float.NaN, -1,
                        TrackPoint.SOURCE_LOCAL),
                // 断开 10 分钟：新的一段
                new TrackPoint(T0 + 630_000, 31.24, 121.48, Float.NaN, Double.NaN, Float.NaN, Float.NaN, -1,
                        TrackPoint.SOURCE_LOCAL),
                // 第二天 00:00:05 北京时间：新的一条轨迹
                new TrackPoint(T0 - 8 * 3600_000L - 123 + 86_405_000L, -33.86, 151.2, 3f, -5, 0f, 360f, 0,
                        TrackPoint.SOURCE_LOCAL));
    }

    private static String write(List<TrackPoint> points, boolean zip) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int n = TrackFiles.export(out, zip, "tracks.gpx", SHANGHAI, GAP, T0, sink -> {
            for (TrackPoint p : points) sink.point(p);
        });
        assertEquals(points.size(), n);
        return zip ? null : out.toString("UTF-8");
    }

    private static List<TrackPoint> read(InputStream in, GpxReader.Result[] result) throws IOException {
        List<TrackPoint> out = new ArrayList<>();
        GpxReader.Result r = TrackFiles.importAny(in, out::add);
        if (result != null) result[0] = r;
        return out;
    }

    private static List<TrackPoint> read(String xml) throws IOException {
        return read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), null);
    }

    @Test
    public void writesTracksPerDayAndSegmentsAtGaps() throws IOException {
        String xml = write(sample(), false);
        assertEquals(2, count(xml, "<trk>"));
        assertEquals(3, count(xml, "<trkseg>"));
        assertTrue(xml.contains("<name>2026-12-20</name>"));
        assertTrue(xml.contains("<name>2026-12-21</name>"));
        assertTrue(xml.contains("<trkpt lat=\"31.230416\" lon=\"121.473701\"><ele>12.5</ele>"
                + "<time>2026-12-20T00:00:00.123Z</time><sat>14</sat><extensions><tp:accuracy>4.8</tp:accuracy>"
                + "<tp:speed>1.25</tp:speed><tp:bearing>87.0</tp:bearing></extensions></trkpt>"));
        // 没有可选项时不写空的 extensions
        assertTrue(xml.contains("<trkpt lat=\"31.240000\" lon=\"121.480000\"><time>"));
        assertTrue(xml.contains("<trkpt lat=\"-33.860000\" lon=\"151.200000\"><ele>-5.0</ele>"));
    }

    @Test
    public void roundTripKeepsEveryField() throws IOException {
        List<TrackPoint> in = sample();
        List<TrackPoint> out = read(write(in, false));
        assertEquals(in.size(), out.size());
        for (int i = 0; i < in.size(); i++) {
            TrackPoint a = in.get(i);
            TrackPoint b = out.get(i);
            assertEquals(a.timeMillis, b.timeMillis);
            assertEquals(a.lat, b.lat, 1e-6);
            assertEquals(a.lng, b.lng, 1e-6);
            assertEquals(a.accuracy, b.accuracy, 0.05);
            assertEquals(a.altitude, b.altitude, 0.05);
            assertEquals(a.speed, b.speed, 0.005);
            assertEquals(a.bearing, b.bearing, 0.05);
            assertEquals(a.satellites, b.satellites);
            assertEquals(TrackPoint.SOURCE_GPX, b.source);
        }
    }

    @Test
    public void zipRoundTrip() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        TrackFiles.export(out, true, "tracks.gpx", SHANGHAI, GAP, T0, sink -> {
            for (TrackPoint p : sample()) sink.point(p);
        });
        byte[] bytes = out.toByteArray();
        assertEquals('P', bytes[0]);
        assertEquals(4, read(new ByteArrayInputStream(bytes), null).size());
    }

    @Test
    public void readsEveryGpxEntryInAZip() throws IOException {
        String gpx = write(sample().subList(0, 2), false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("a.gpx"));
            z.write(gpx.getBytes(StandardCharsets.UTF_8));
            z.putNextEntry(new ZipEntry("readme.txt"));
            z.write("not gpx".getBytes(StandardCharsets.UTF_8));
            z.putNextEntry(new ZipEntry("dir/B.GPX"));
            z.write(gpx.getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(4, read(new ByteArrayInputStream(out.toByteArray()), null).size());
    }

    @Test
    public void readsGpx10WithSpeedCourseAndOtherNamespaces() throws IOException {
        String xml = "<?xml version=\"1.0\"?>\n"
                + "<gpx version=\"1.0\" xmlns=\"http://www.topografix.com/GPX/1/0\" "
                + "xmlns:gpxtpx=\"http://www.garmin.com/xmlschemas/TrackPointExtension/v2\">"
                + "<trk><trkseg>"
                + "<trkpt lat=\"31.1\" lon=\"121.1\"><ele>3</ele><time>2026-12-20T08:00:00+08:00</time>"
                + "<course>90.5</course><speed>2.5</speed><sat>7</sat><hdop>0.9</hdop></trkpt>"
                + "<trkpt lat=\"31.2\" lon=\"121.2\"><time>2026-12-20T00:01:00Z</time>"
                + "<extensions><gpxtpx:TrackPointExtension><gpxtpx:speed>3.5</gpxtpx:speed>"
                + "</gpxtpx:TrackPointExtension></extensions></trkpt>"
                + "</trkseg></trk></gpx>";
        List<TrackPoint> p = read(xml);
        assertEquals(2, p.size());
        assertEquals(1_797_724_800_000L, p.get(0).timeMillis);
        assertEquals(3, p.get(0).altitude, 0);
        assertEquals(90.5, p.get(0).bearing, 0.01);
        assertEquals(2.5, p.get(0).speed, 0.01);
        assertEquals(7, p.get(0).satellites);
        // hdop 不是米，不当作精度
        assertTrue(Float.isNaN(p.get(0).accuracy));
        assertEquals(3.5, p.get(1).speed, 0.01);
    }

    @Test
    public void skipsPointsWithoutTimeOrWithBadCoordinates() throws IOException {
        String xml = "<gpx><trk><trkseg>"
                + "<trkpt lat=\"31.1\" lon=\"121.1\"></trkpt>"                                     // 没有时间
                + "<trkpt lat=\"91\" lon=\"121.1\"><time>2026-12-20T00:00:00Z</time></trkpt>"     // 纬度越界
                + "<trkpt lat=\"x\" lon=\"121.1\"><time>2026-12-20T00:00:00Z</time></trkpt>"      // 不是数字
                + "<trkpt lat=\"0\" lon=\"0\"><time>2026-12-20T00:00:00Z</time></trkpt>"          // 0,0
                + "<trkpt lat=\"31.1\" lon=\"121.1\"><time>yesterday</time></trkpt>"              // 时间坏了
                + "<trkpt lat=\"31.1\" lon=\"121.1\"><time>2026-12-20T00:00:00</time></trkpt>"    // 无时区按 UTC
                + "</trkseg></trk>"
                + "<wpt lat=\"31\" lon=\"121\"><time>2026-12-20T00:00:00Z</time></wpt>"           // 航点不导入
                + "</gpx>";
        GpxReader.Result[] r = new GpxReader.Result[1];
        List<TrackPoint> p = read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), r);
        assertEquals(1, p.size());
        assertEquals(1_797_724_800_000L, p.get(0).timeMillis);
        assertEquals(1, r[0].points);
        assertEquals(5, r[0].skipped);
    }

    @Test
    public void rejectsFilesThatAreNotGpx() throws IOException {
        expectFormatError("<kml><Placemark/></kml>");
        expectFormatError("not xml at all");
        expectFormatError("");
        // DOCTYPE 一律拒绝（防实体膨胀和外部实体）
        expectFormatError("<?xml version=\"1.0\"?><!DOCTYPE gpx [<!ENTITY a \"aaaa\">]>"
                + "<gpx><trk><trkseg><trkpt lat=\"31\" lon=\"121\"><time>2026-12-20T00:00:00Z</time>"
                + "<name>&a;</name></trkpt></trkseg></trk></gpx>");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("readme.txt"));
            z.write("x".getBytes(StandardCharsets.UTF_8));
        }
        try {
            read(new ByteArrayInputStream(out.toByteArray()), null);
            fail("zip without gpx accepted");
        } catch (GpxReader.FormatException expected) {
            // ok
        }
    }

    @Test
    public void fixedFormatting() {
        assertEquals("0.000000", fixed(0, 6));
        assertEquals("-0.000001", fixed(-0.0000009, 6));
        assertEquals("0.000000", fixed(-0.0000001, 6));
        assertEquals("121.473701", fixed(121.4737012, 6));
        assertEquals("-5.5", fixed(-5.45, 1));
        assertEquals("10.05", fixed(10.049999, 2));
        assertEquals("360.0", fixed(360, 1));
    }

    private static String fixed(double v, int d) {
        StringBuilder sb = new StringBuilder();
        GpxWriter.fixed(sb, v, d);
        return sb.toString();
    }

    private static void expectFormatError(String xml) throws IOException {
        try {
            read(xml);
            fail("accepted: " + xml);
        } catch (GpxReader.FormatException expected) {
            // ok
        }
    }

    private static int count(String s, String sub) {
        int n = 0;
        for (int i = s.indexOf(sub); i >= 0; i = s.indexOf(sub, i + 1)) n++;
        return n;
    }
}
