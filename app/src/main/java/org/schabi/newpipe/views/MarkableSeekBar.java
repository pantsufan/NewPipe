package org.schabi.newpipe.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatSeekBar;

import java.util.ArrayList;

public class MarkableSeekBar extends AppCompatSeekBar {
    private static final float MARKER_HALF_HEIGHT_DP = 1.5f;

    public ArrayList<SeekBarMarker> seekBarMarkers = new ArrayList<>();
    private final Paint markerPaint = new Paint();

    public MarkableSeekBar(final Context context) {
        super(context);
        initMarkerPaint();
    }

    public MarkableSeekBar(final Context context, final AttributeSet attrs) {
        super(context, attrs);
        initMarkerPaint();
    }

    public MarkableSeekBar(final Context context,
                           final AttributeSet attrs,
                           final int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        initMarkerPaint();
    }

    private void initMarkerPaint() {
        markerPaint.setStyle(Paint.Style.FILL);
    }

    public void drawMarkers() {
        invalidate();
    }

    public void clearMarkers() {
        seekBarMarkers.clear();
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull final Canvas canvas) {
        super.onDraw(canvas);
        if (seekBarMarkers.isEmpty()) {
            return;
        }

        final int paddingLeft = getPaddingLeft();
        final float trackWidth = getWidth() - paddingLeft - getPaddingRight();
        if (trackWidth <= 0) {
            return;
        }

        final float density = getResources().getDisplayMetrics().density;
        final float halfHeight = MARKER_HALF_HEIGHT_DP * density;
        final float centerY = getPaddingTop()
                + (getHeight() - getPaddingTop() - getPaddingBottom()) / 2f;
        final float top = centerY - halfHeight;
        final float bottom = centerY + halfHeight;

        for (final SeekBarMarker marker : seekBarMarkers) {
            markerPaint.setColor(marker.color);
            final float left = paddingLeft + (float) (trackWidth * marker.percentStart);
            final float right = paddingLeft + (float) (trackWidth * marker.percentEnd);
            canvas.drawRect(left, top, right, bottom, markerPaint);
        }

        final Drawable thumb = getThumb();
        if (thumb != null) {
            final int thumbSave = canvas.save();
            canvas.translate(paddingLeft - getThumbOffset(), getPaddingTop());
            thumb.draw(canvas);
            canvas.restoreToCount(thumbSave);
        }
    }
}
