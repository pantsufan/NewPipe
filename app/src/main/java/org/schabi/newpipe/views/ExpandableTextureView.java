package org.schabi.newpipe.views;

import static com.google.android.exoplayer2.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT;
import static com.google.android.exoplayer2.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM;

import android.content.Context;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.TextureView;
import android.view.View;

import com.google.android.exoplayer2.ui.AspectRatioFrameLayout;

/**
 * {@link TextureView} counterpart of {@link ExpandableSurfaceView} supporting
 * aspect-ratio resize modes and a hardware {@link ColorMatrix} warm/blue-light filter.
 */
public class ExpandableTextureView extends TextureView {
    private static final float WARM_RED_SCALE = 1.0f;
    private static final float WARM_GREEN_SCALE = 0.90f;
    private static final float WARM_BLUE_SCALE = 0.68f;

    private int resizeMode = RESIZE_MODE_FIT;
    private int baseHeight = 0;
    private int maxHeight = 0;
    private float videoAspectRatio = 0.0f;
    private float scaleX = 1.0f;
    private float scaleY = 1.0f;

    public ExpandableTextureView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    /**
     * Enables or clears the warm (reduced blue light) color matrix on the hardware layer.
     *
     * @param enabled {@code true} to apply the warm filter
     */
    public void setWarmColorsEnabled(final boolean enabled) {
        if (!enabled) {
            setLayerType(View.LAYER_TYPE_NONE, null);
            return;
        }
        final ColorMatrix matrix = new ColorMatrix(new float[] {
                WARM_RED_SCALE, 0f, 0f, 0f, 0f,
                0f, WARM_GREEN_SCALE, 0f, 0f, 0f,
                0f, 0f, WARM_BLUE_SCALE, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
        });
        final Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(matrix));
        setLayerType(View.LAYER_TYPE_HARDWARE, paint);
    }

    @Override
    protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (videoAspectRatio == 0.0f) {
            return;
        }

        int width = MeasureSpec.getSize(widthMeasureSpec);
        final boolean verticalVideo = videoAspectRatio < 1;
        int height = maxHeight != 0
                && resizeMode != RESIZE_MODE_FIT
                && verticalVideo ? maxHeight : baseHeight;

        if (width == 0 || height == 0) {
            return;
        }

        final float viewAspectRatio = width / ((float) height);
        final float aspectDeformation = (videoAspectRatio / viewAspectRatio) - 1;
        scaleX = 1.0f;
        scaleY = 1.0f;

        if (resizeMode == RESIZE_MODE_FIT) {
            if (aspectDeformation > 0) {
                height = (int) (width / videoAspectRatio);
            } else {
                width = (int) (height * videoAspectRatio);
            }
        } else if (resizeMode == RESIZE_MODE_ZOOM) {
            if (aspectDeformation < 0) {
                scaleY = viewAspectRatio / videoAspectRatio;
            } else {
                scaleX = videoAspectRatio / viewAspectRatio;
            }
        }

        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(final boolean changed,
                            final int left, final int top, final int right, final int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        setScaleX(scaleX);
        setScaleY(scaleY);
    }

    /**
     * Sets the base and maximum heights used during resize calculations.
     *
     * @param base base height
     * @param max  max height for vertical videos
     */
    public void setHeights(final int base, final int max) {
        if (baseHeight == base && maxHeight == max) {
            return;
        }
        baseHeight = base;
        maxHeight = max;
        requestLayout();
    }

    /**
     * Updates the video resize mode.
     *
     * @param newResizeMode one of {@link AspectRatioFrameLayout.ResizeMode}
     */
    public void setResizeMode(@AspectRatioFrameLayout.ResizeMode final int newResizeMode) {
        if (resizeMode == newResizeMode) {
            return;
        }
        resizeMode = newResizeMode;
        requestLayout();
    }

    @AspectRatioFrameLayout.ResizeMode
    public int getResizeMode() {
        return resizeMode;
    }

    /**
     * Sets the aspect ratio of the rendered video.
     *
     * @param aspectRatio width / height ratio
     */
    public void setAspectRatio(final float aspectRatio) {
        if (videoAspectRatio == aspectRatio) {
            return;
        }
        videoAspectRatio = aspectRatio;
        requestLayout();
    }
}
