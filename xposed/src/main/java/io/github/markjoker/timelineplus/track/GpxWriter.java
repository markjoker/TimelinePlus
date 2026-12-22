package io.github.markjoker.timelineplus.track;

import java.io.IOException;
import java.io.Writer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 边读边写 GPX 1.1，几百 MB 的数据也不用全部放进内存。纯 Java，可单元测试。
 *
 * 结构：本地日期每天一个 {@code <trk>}（名字是日期），两点间隔超过断开阈值时另起一个
 * {@code <trkseg>}（见 {@link TrackSegments}）。每个点写标准的 ele、time、sat，
 * 精度、速度、方向这些 GPX 1.1 没有的字段放在 {@code <extensions>} 里，用本模块的命名空间；
 * 其他软件会忽略它们，本模块导入时能完整读回。
 *
 * 时间写到毫秒：本模块用时间做主键，原样导回时才能识别出重复的点。
 */
public final class GpxWriter {
    public static final String NS_GPX = "http://www.topografix.com/GPX/1/1";
    public static final String NS_EXT = "https://github.com/markjoker/TimelinePlus/gpx/1";
    private static final String CREATOR = "Timeline Plus";

    private final Writer out;
    private final ZoneId zone;
    private final long gapMillis;
    private final StringBuilder sb = new StringBuilder(256);

    private TrackPoint prev;
    private LocalDate day;
    private int count;
    private boolean finished;

    public GpxWriter(Writer out, ZoneId zone, long gapMillis) {
        this.out = out;
        this.zone = zone;
        this.gapMillis = gapMillis;
    }

    /** 写文件头。exportTimeMillis 写进 metadata。 */
    public void begin(long exportTimeMillis) throws IOException {
        out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        out.write("<gpx version=\"1.1\" creator=\"" + CREATOR + "\"\n"
                + "  xmlns=\"" + NS_GPX + "\"\n"
                + "  xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n"
                + "  xmlns:tp=\"" + NS_EXT + "\"\n"
                + "  xsi:schemaLocation=\"" + NS_GPX + " http://www.topografix.com/GPX/1/1/gpx.xsd\">\n");
        out.write("  <metadata><time>" + time(exportTimeMillis) + "</time></metadata>\n");
    }

    /** 按时间顺序逐个加入。 */
    public void add(TrackPoint p) throws IOException {
        LocalDate d = Instant.ofEpochMilli(p.timeMillis).atZone(zone).toLocalDate();
        if (day == null || !d.equals(day)) {
            closeTrack();
            day = d;
            out.write("  <trk>\n    <name>" + DateTimeFormatter.ISO_LOCAL_DATE.format(d) + "</name>\n");
            out.write("    <trkseg>\n");
        } else if (!TrackSegments.sameSegment(prev, p, gapMillis)) {
            out.write("    </trkseg>\n    <trkseg>\n");
        }
        writePoint(p);
        prev = p;
        count++;
    }

    /** 写文件尾，不关闭 Writer。 */
    public void finish() throws IOException {
        if (finished) return;
        finished = true;
        closeTrack();
        out.write("</gpx>\n");
        out.flush();
    }

    public int count() {
        return count;
    }

    private void closeTrack() throws IOException {
        if (day != null) out.write("    </trkseg>\n  </trk>\n");
    }

    private void writePoint(TrackPoint p) throws IOException {
        sb.setLength(0);
        sb.append("      <trkpt lat=\"");
        fixed(sb, p.lat, 6);
        sb.append("\" lon=\"");
        fixed(sb, p.lng, 6);
        sb.append("\">");
        if (!Double.isNaN(p.altitude)) {
            sb.append("<ele>");
            fixed(sb, p.altitude, 1);
            sb.append("</ele>");
        }
        sb.append("<time>").append(time(p.timeMillis)).append("</time>");
        if (p.satellites >= 0) sb.append("<sat>").append(p.satellites).append("</sat>");
        boolean acc = p.hasAccuracy();
        boolean speed = !Float.isNaN(p.speed);
        boolean bearing = !Float.isNaN(p.bearing);
        if (acc || speed || bearing) {
            sb.append("<extensions>");
            if (acc) {
                sb.append("<tp:accuracy>");
                fixed(sb, p.accuracy, 1);
                sb.append("</tp:accuracy>");
            }
            if (speed) {
                sb.append("<tp:speed>");
                fixed(sb, p.speed, 2);
                sb.append("</tp:speed>");
            }
            if (bearing) {
                sb.append("<tp:bearing>");
                fixed(sb, p.bearing, 1);
                sb.append("</tp:bearing>");
            }
            sb.append("</extensions>");
        }
        sb.append("</trkpt>\n");
        out.append(sb);
    }

    static String time(long millis) {
        return DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(millis));
    }

    /** 固定小数位、不受系统语言影响的数字（String.format 在几十万个点时太慢）。 */
    static void fixed(StringBuilder sb, double v, int decimals) {
        long scale = 1;
        for (int i = 0; i < decimals; i++) scale *= 10;
        long n = Math.round(Math.abs(v) * scale);
        if (v < 0 && n != 0) sb.append('-');
        sb.append(n / scale);
        if (decimals == 0) return;
        sb.append('.');
        String frac = Long.toString(n % scale);
        for (int i = frac.length(); i < decimals; i++) sb.append('0');
        sb.append(frac);
    }
}
