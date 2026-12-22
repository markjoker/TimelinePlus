package io.github.markjoker.timelineplus.track;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.DefaultHandler2;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;

/**
 * 边读边解析 GPX 1.0 / 1.1 的轨迹点（{@code <trkpt>}），不把整个文件读进内存。
 * 用 SAX：Android 和单元测试的 JVM 上都有。纯 Java，可单元测试。
 *
 * 能读本模块、GPSLogger、OsmAnd、Garmin 等导出的文件：元素只按本地名匹配，不看命名空间。
 * 速度认 GPX 1.0 的 {@code <speed>} 和各家扩展里的 speed；方向认 {@code <course>}、bearing；
 * 精度只认本模块扩展里的 accuracy（hdop 是没有单位的精度因子，不能当成米）。
 * 没有时间或坐标不合法的点跳过并计数。文件里有 DOCTYPE 时拒绝解析，防止实体膨胀攻击。
 */
public final class GpxReader {
    /** 收到一个有效的点。 */
    public interface Sink {
        void point(TrackPoint p) throws IOException;
    }

    /** 文件不是 GPX，或者 XML 格式坏了。 */
    public static final class FormatException extends IOException {
        FormatException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** 一次解析的计数。 */
    public static final class Result {
        public int points;
        public int skipped;

        void add(Result r) {
            points += r.points;
            skipped += r.skipped;
        }
    }

    private GpxReader() {
    }

    /** 解析一个 GPX 流，不关闭它。 */
    public static Result read(InputStream in, Sink sink) throws IOException {
        Handler h = new Handler(sink);
        try {
            SAXParserFactory f = SAXParserFactory.newInstance();
            f.setNamespaceAware(true);
            XMLReader reader = f.newSAXParser().getXMLReader();
            reader.setContentHandler(h);
            reader.setErrorHandler(h);
            // 不解析任何外部实体
            reader.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
            try {
                reader.setProperty("http://xml.org/sax/properties/lexical-handler", h);
            } catch (SAXException ignored) {
                // 不支持时只靠上面的 EntityResolver
            }
            reader.parse(new InputSource(new NonClosing(in)));
        } catch (SinkException e) {
            throw e.io;
        } catch (SAXException e) {
            throw new FormatException(e.getMessage(), e);
        } catch (ParserConfigurationException e) {
            throw new IOException(e);
        }
        if (!h.sawGpx) throw new FormatException("not a GPX file", null);
        return h.result;
    }

    /** ISO 8601 时间转 UTC 毫秒；没有时区时按 GPX 规定当作 UTC。解析不了返回 Long.MIN_VALUE。 */
    static long parseTime(String s) {
        if (s == null) return Long.MIN_VALUE;
        String t = s.trim();
        try {
            return OffsetDateTime.parse(t).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // 试试没有时区的写法
        }
        try {
            return LocalDateTime.parse(t).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (DateTimeParseException ignored) {
            return Long.MIN_VALUE;
        }
    }

    private static double number(String s) {
        if (s == null) return Double.NaN;
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** 把 Sink 抛的 IOException 带出 SAX 回调。 */
    private static final class SinkException extends SAXException {
        final IOException io;

        SinkException(IOException io) {
            super(io);
            this.io = io;
        }
    }

    private static final class Handler extends DefaultHandler2 {
        private final Sink sink;
        final Result result = new Result();
        boolean sawGpx;
        private boolean root = true;

        private boolean inPoint;
        private double lat;
        private double lng;
        private String time;
        private double ele;
        private double speed;
        private double bearing;
        private double accuracy;
        private int sat;
        private final StringBuilder text = new StringBuilder();

        Handler(Sink sink) {
            this.sink = sink;
        }

        @Override
        public void startDTD(String name, String publicId, String systemId) throws SAXException {
            throw new SAXException("DOCTYPE is not allowed in GPX");
        }

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attrs)
                throws SAXException {
            String name = local(localName, qName);
            if (root) {
                root = false;
                if (!"gpx".equals(name)) throw new SAXException("root element is <" + name + ">, not <gpx>");
                sawGpx = true;
            }
            text.setLength(0);
            if ("trkpt".equals(name)) {
                inPoint = true;
                lat = number(attrs.getValue("lat"));
                lng = number(attrs.getValue("lon"));
                time = null;
                ele = speed = bearing = accuracy = Double.NaN;
                sat = -1;
            }
        }

        @Override
        public void characters(char[] ch, int start, int length) {
            if (inPoint) text.append(ch, start, length);
        }

        @Override
        public void endElement(String uri, String localName, String qName) throws SAXException {
            if (!inPoint) return;
            String name = local(localName, qName);
            String value = text.toString();
            text.setLength(0);
            switch (name) {
                case "time": time = value; break;
                case "ele": ele = number(value); break;
                case "speed": speed = number(value); break;
                case "course":
                case "bearing": bearing = number(value); break;
                case "accuracy": accuracy = number(value); break;
                case "sat": {
                    double n = number(value);
                    sat = n >= 0 ? (int) n : -1;
                    break;
                }
                case "trkpt":
                    inPoint = false;
                    emit();
                    break;
                default:
                    break;
            }
        }

        private void emit() throws SAXException {
            long t = parseTime(time);
            if (t == Long.MIN_VALUE || !TrackPoint.validCoordinate(lat, lng)) {
                result.skipped++;
                return;
            }
            TrackPoint p = new TrackPoint(t, lat, lng,
                    accuracy >= 0 ? (float) accuracy : Float.NaN,
                    ele,
                    speed >= 0 ? (float) speed : Float.NaN,
                    bearing >= 0 && bearing <= 360 ? (float) bearing : Float.NaN,
                    sat, TrackPoint.SOURCE_GPX);
            try {
                sink.point(p);
            } catch (IOException e) {
                throw new SinkException(e);
            }
            result.points++;
        }

        private static String local(String localName, String qName) {
            if (localName != null && !localName.isEmpty()) return localName;
            int i = qName.indexOf(':');
            return i < 0 ? qName : qName.substring(i + 1);
        }
    }

    /** SAX 解析完会关闭输入流；zip 里的条目不能被关，否则读不了下一个。 */
    private static final class NonClosing extends FilterInputStream {
        NonClosing(InputStream in) {
            super(in);
        }

        @Override
        public void close() {
            // 由调用方关闭
        }
    }
}
