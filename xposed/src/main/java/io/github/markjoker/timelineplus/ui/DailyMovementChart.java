package io.github.markjoker.timelineplus.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.core.graphics.ColorUtils;

import com.google.android.material.color.MaterialColors;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import io.github.markjoker.timelineplus.R;

/**
 * 每日移动图：每 15 分钟一根柱子表示移动距离，叠加一条当天累计距离的平滑曲线，
 * 下方一条色带表示每格 GPS 开了多久。按住或拖动显示这一格的数值，快速左右滑动切换日期。
 * 颜色全部取自 Material 3 主题，深浅色自动适配。
 */
public class DailyMovementChart extends View {

    /** 快速左右滑动时回调：direction 为 -1 前一天、+1 后一天。 */
    interface OnSwipeListener {
        void onSwipe(int direction);
    }

    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    private static final long SWIPE_MAX_MS = 300;

    private DayData data;
    private ZoneId zone = ZoneId.systemDefault();
    private OnSwipeListener swipeListener;
    private int selected = -1;

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint livePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stripTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stripPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint endLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path linePath = new Path();
    private final Path fillPath = new Path();
    private final RectF rect = new RectF();

    private final float dp;
    private final int colorStrip;

    // 触摸
    private float downX;
    private long downTime;
    private final int touchSlop;

    public DailyMovementChart(Context context) {
        this(context, null);
    }

    public DailyMovementChart(Context context, AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        int primary = color(androidx.appcompat.R.attr.colorPrimary);
        int tertiary = color(com.google.android.material.R.attr.colorTertiary);
        int onVariant = color(com.google.android.material.R.attr.colorOnSurfaceVariant);
        int outlineVariant = color(com.google.android.material.R.attr.colorOutlineVariant);
        colorStrip = color(com.google.android.material.R.attr.colorSecondary);

        barPaint.setColor(primary);
        livePaint.setColor(ColorUtils.setAlphaComponent(primary, 0x80));
        selectedPaint.setColor(tertiary);

        linePaint.setColor(ColorUtils.setAlphaComponent(tertiary, 0xD0));
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(2 * dp);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        fillPaint.setStyle(Paint.Style.FILL);
        stripTrackPaint.setColor(color(com.google.android.material.R.attr.colorSurfaceContainerHighest));

        gridPaint.setColor(outlineVariant);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(dp);
        gridPaint.setPathEffect(new DashPathEffect(new float[]{4 * dp, 4 * dp}, 0));

        labelPaint.setColor(onVariant);
        labelPaint.setTextSize(sp(11));
        endLabelPaint.setColor(tertiary);
        endLabelPaint.setTextSize(sp(11));
        endLabelPaint.setFakeBoldText(true);

        tipBgPaint.setColor(color(com.google.android.material.R.attr.colorSurfaceInverse));
        tipTextPaint.setColor(color(com.google.android.material.R.attr.colorOnSurfaceInverse));
        tipTextPaint.setTextSize(sp(12));
    }

    void setData(DayData data, ZoneId zone) {
        this.data = data;
        this.zone = zone;
        if (data == null || selected >= data.count) selected = -1;
        fillPaint.setShader(null); // 尺寸或数据变了，重新生成渐变
        setContentDescription(describe());
        invalidate();
    }

    void setOnSwipeListener(OnSwipeListener l) {
        swipeListener = l;
    }

    // ---- 布局 ----

    private float barsTop() {
        return 22 * dp;  // 留给最大刻度和提示框
    }

    private float stripHeight() {
        return 6 * dp;
    }

    private float axisLabelHeight() {
        return 16 * dp;
    }

    private float barsBottom() {
        return getHeight() - axisLabelHeight() - stripHeight() - 6 * dp;
    }

    private float slotWidth() {
        return data == null ? 0 : (getWidth() - getPaddingLeft() - getPaddingRight()) / (float) data.count;
    }

    private float slotLeft(int i) {
        return getPaddingLeft() + i * slotWidth();
    }

    // ---- 绘制 ----

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (data == null || getWidth() == 0) return;
        float top = barsTop();
        float bottom = barsBottom();
        float height = bottom - top;
        float slot = slotWidth();
        int ceiling = DayData.niceCeiling(data.maxDistance());

        // 最大刻度线和标签
        canvas.drawLine(getPaddingLeft(), top, getWidth() - getPaddingRight(), top, gridPaint);
        canvas.drawText(Formats.distance(getContext(), ceiling), getPaddingLeft(), top - 6 * dp, labelPaint);
        // 基线
        canvas.drawLine(getPaddingLeft(), bottom, getWidth() - getPaddingRight(), bottom, gridPaint);

        // 柱子：柱宽占每格的 70%，顶部圆角
        float barWidth = Math.max(1.5f * dp, slot * 0.7f);
        float radius = Math.min(barWidth / 2, 3 * dp);
        for (int i = 0; i < data.count && i < data.futureIndex; i++) {
            int m = data.distanceMeters[i];
            if (m <= 0) continue;
            float h = Math.max(2 * dp, height * Math.min(1f, m / (float) ceiling));
            float cx = slotLeft(i) + slot / 2;
            rect.set(cx - barWidth / 2, bottom - h, cx + barWidth / 2, bottom + radius);
            Paint p = i == selected ? selectedPaint : i == data.liveIndex ? livePaint : barPaint;
            canvas.save();
            canvas.clipRect(rect.left, rect.top, rect.right, bottom);
            canvas.drawRoundRect(rect, radius, radius, p);
            canvas.restore();
        }

        drawCumulative(canvas, top, bottom);
        drawGpsStrip(canvas, bottom + 6 * dp);
        drawAxisLabels(canvas);
        if (selected >= 0) drawTooltip(canvas, selected, top);
    }

    /** 累计距离：按各格末端的累计值连成平滑曲线，曲线下方是淡淡的渐变填充。 */
    private void drawCumulative(Canvas canvas, float top, float bottom) {
        int total = data.totalDistance();
        if (total <= 0) return;
        int last = Math.min(data.futureIndex, data.count) - 1;
        if (last < 0) return;
        float height = bottom - top;
        linePath.reset();
        fillPath.reset();
        float slot = slotWidth();
        float prevX = getPaddingLeft();
        float prevY = bottom;
        linePath.moveTo(prevX, prevY);
        fillPath.moveTo(prevX, bottom);
        fillPath.lineTo(prevX, prevY);
        int sum = 0;
        for (int i = 0; i <= last; i++) {
            sum += data.distanceMeters[i];
            float x = slotLeft(i) + slot;
            float y = bottom - height * sum / (float) total;
            // 用前后两点的中点做二次贝塞尔，曲线平滑且不会越过累计值（单调）
            float mx = (prevX + x) / 2;
            float my = (prevY + y) / 2;
            linePath.quadTo(prevX, prevY, mx, my);
            fillPath.quadTo(prevX, prevY, mx, my);
            prevX = x;
            prevY = y;
        }
        linePath.lineTo(prevX, prevY);
        fillPath.lineTo(prevX, prevY);
        fillPath.lineTo(prevX, bottom);
        fillPath.close();
        if (fillPaint.getShader() == null) {
            int c = linePaint.getColor();
            fillPaint.setShader(new LinearGradient(0, top, 0, bottom,
                    ColorUtils.setAlphaComponent(c, 0x38), ColorUtils.setAlphaComponent(c, 0x00),
                    Shader.TileMode.CLAMP));
        }
        canvas.drawPath(fillPath, fillPaint);
        canvas.drawPath(linePath, linePaint);
        // 末端圆点和总距离
        canvas.drawCircle(prevX, prevY, 3 * dp, endLabelPaint);
        String label = Formats.distance(getContext(), total);
        float w = endLabelPaint.measureText(label);
        float lx = Math.min(prevX + 6 * dp, getWidth() - getPaddingRight() - w);
        float ly = prevY - 6 * dp;
        if (lx < prevX && ly < top + sp(11)) ly = prevY + sp(11) + 4 * dp; // 贴近右上角时放到圆点下方
        canvas.drawText(label, Math.max(getPaddingLeft(), lx), Math.max(sp(11), ly), endLabelPaint);
    }

    /** GPS 开启条：每格颜色深浅表示 GPS 开了这一格的多少比例。 */
    private void drawGpsStrip(Canvas canvas, float y) {
        float h = stripHeight();
        float r = h / 2;
        rect.set(getPaddingLeft(), y, getWidth() - getPaddingRight(), y + h);
        canvas.drawRoundRect(rect, r, r, stripTrackPaint);
        canvas.save();
        canvas.clipRect(rect);
        float slot = slotWidth();
        for (int i = 0; i < data.count; i++) {
            int s = data.gpsOnSeconds[i];
            if (s <= 0) continue;
            float ratio = Math.min(1f, s / 900f);
            // 开过就至少能看见，开满一格最深
            int alpha = (int) (0x50 + (0xFF - 0x50) * ratio);
            stripPaint.setColor(ColorUtils.setAlphaComponent(colorStrip, alpha));
            canvas.drawRect(slotLeft(i), y, slotLeft(i) + slot + 0.5f, y + h, stripPaint);
        }
        canvas.restore();
    }

    private void drawAxisLabels(Canvas canvas) {
        float y = getHeight() - 3 * dp;
        float width = getWidth() - getPaddingLeft() - getPaddingRight();
        for (int hour = 0; hour <= 24; hour += 6) {
            String text = String.valueOf(hour);
            float x = getPaddingLeft() + width * hour / 24f;
            float w = labelPaint.measureText(text);
            float tx = hour == 0 ? x : hour == 24 ? x - w : x - w / 2;
            canvas.drawText(text, tx, y, labelPaint);
        }
    }

    private void drawTooltip(Canvas canvas, int i, float top) {
        String text = tooltipText(i);
        float padH = 8 * dp;
        float padV = 5 * dp;
        float w = tipTextPaint.measureText(text) + 2 * padH;
        float h = tipTextPaint.getTextSize() + 2 * padV;
        float cx = slotLeft(i) + slotWidth() / 2;
        float left = Math.max(getPaddingLeft(), Math.min(cx - w / 2, getWidth() - getPaddingRight() - w));
        float t = Math.max(0, top - h - 2 * dp);
        rect.set(left, t, left + w, t + h);
        canvas.drawRoundRect(rect, h / 2, h / 2, tipBgPaint);
        canvas.drawText(text, left + padH, t + padV + tipTextPaint.getTextSize() * 0.85f, tipTextPaint);
    }

    String tooltipText(int i) {
        Context c = getContext();
        long start = data.bucketStart(i);
        String from = HM.format(Instant.ofEpochSecond(start).atZone(zone));
        String to = HM.format(Instant.ofEpochSecond(start + 15 * 60).atZone(zone));
        int s = data.gpsOnSeconds[i];
        return c.getString(R.string.chart_tooltip, from, to,
                Formats.distance(c, data.distanceMeters[i]),
                s > 0 ? Formats.duration(c, s * 1000L) : c.getString(R.string.chart_gps_off));
    }

    private String describe() {
        if (data == null) return null;
        Context c = getContext();
        return c.getString(R.string.chart_description, Formats.distance(c, data.totalDistance()),
                Formats.duration(c, data.totalGpsOnSeconds() * 1000L));
    }

    // ---- 触摸 ----

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (data == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downTime = e.getEventTime();
                getParent().requestDisallowInterceptTouchEvent(true);
                select(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                select(e.getX());
                return true;
            case MotionEvent.ACTION_UP: {
                float dx = e.getX() - downX;
                boolean quickSwipe = e.getEventTime() - downTime < SWIPE_MAX_MS
                        && Math.abs(dx) > Math.max(touchSlop * 3, 48 * dp);
                if (quickSwipe && swipeListener != null) {
                    selected = -1;
                    invalidate();
                    // 手指向左划看后一天，向右划看前一天
                    swipeListener.onSwipe(dx < 0 ? 1 : -1);
                } else if (Math.abs(dx) < touchSlop) {
                    performClick();
                }
                getParent().requestDisallowInterceptTouchEvent(false);
                // 松手后提示再停留一会儿
                removeCallbacks(clearSelection);
                postDelayed(clearSelection, 2500);
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                selected = -1;
                invalidate();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private final Runnable clearSelection = () -> {
        selected = -1;
        invalidate();
    };

    private void select(float x) {
        removeCallbacks(clearSelection);
        int i = (int) ((x - getPaddingLeft()) / Math.max(1f, slotWidth()));
        i = Math.max(0, Math.min(Math.min(data.count, data.futureIndex) - 1, i));
        if (i != selected) {
            selected = i;
            invalidate();
        }
    }

    // ---- 工具 ----

    private int color(int attr) {
        return MaterialColors.getColor(this, attr);
    }

    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fillPaint.setShader(null);
    }
}
