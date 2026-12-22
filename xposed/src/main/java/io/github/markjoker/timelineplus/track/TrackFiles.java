package io.github.markjoker.timelineplus.track;

import java.io.BufferedInputStream;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** 导入导出的文件层：GPX 本身或装着 GPX 的 zip。纯 Java，可单元测试。 */
public final class TrackFiles {
    /** 按时间顺序提供要导出的点。 */
    public interface PointSource {
        void forEach(GpxReader.Sink sink) throws IOException;
    }

    private TrackFiles() {
    }

    /**
     * 导出为 GPX；zip 为 true 时压缩成只有一个条目（entryName）的 zip。
     * 返回写出的点数。不关闭 out。
     */
    public static int export(OutputStream out, boolean zip, String entryName, ZoneId zone,
                             long gapMillis, long nowMillis, PointSource source) throws IOException {
        ZipOutputStream zos = null;
        OutputStream target = out;
        if (zip) {
            zos = new ZipOutputStream(out);
            zos.putNextEntry(new ZipEntry(entryName));
            target = zos;
        }
        Writer w = new BufferedWriter(new OutputStreamWriter(target, StandardCharsets.UTF_8), 64 * 1024);
        GpxWriter gpx = new GpxWriter(w, zone, gapMillis);
        gpx.begin(nowMillis);
        source.forEach(gpx::add);
        gpx.finish();
        if (zos != null) {
            zos.closeEntry();
            zos.finish();
        }
        return gpx.count();
    }

    /**
     * 导入 GPX，或 zip 里所有 .gpx 条目（按文件头判断，不看扩展名：
     * 不少文件管理器把 .gpx 报成 application/octet-stream）。不关闭 in。
     */
    public static GpxReader.Result importAny(InputStream in, GpxReader.Sink sink) throws IOException {
        BufferedInputStream b = new BufferedInputStream(in);
        b.mark(4);
        byte[] head = new byte[4];
        int n = b.read(head);
        b.reset();
        boolean isZip = n == 4 && head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4;
        if (!isZip) return GpxReader.read(b, sink);
        GpxReader.Result total = new GpxReader.Result();
        int files = 0;
        ZipInputStream zis = new ZipInputStream(b);
        ZipEntry e;
        while ((e = zis.getNextEntry()) != null) {
            if (e.isDirectory() || !e.getName().toLowerCase(Locale.ROOT).endsWith(".gpx")) continue;
            total.add(GpxReader.read(zis, sink));
            files++;
        }
        if (files == 0) throw new GpxReader.FormatException("no .gpx file in the zip", null);
        return total;
    }
}
