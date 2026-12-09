package org.schabi.newpipe.player.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.preference.PreferenceManager;

import org.schabi.newpipe.R;
import org.schabi.newpipe.util.ThemeHelper;

import java.util.function.Supplier;

/**
 * Samples frames from the active video {@link SurfaceView} in real time (API 26+) and renders
 * a smooth YouTube-style ambient glow gradient behind the video detail header in dark themes.
 */
public final class AmbientModeHelper {

    private static final int SAMPLE_WIDTH = 16;
    private static final int SAMPLE_HEIGHT = 9;
    private static final long SAMPLE_INTERVAL_MS = 900L;
    private static final long COLOR_TRANSITION_MS = 800L;

    private static final int ALPHA_TOP = 0xB8;
    private static final int ALPHA_MID = 0x5C;
    private static final int ALPHA_LOW = 0x1E;
    private static final float FULLSCREEN_BAR_INTENSITY = 0.65f;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final int[] gradientColors = new int[4];
    private final int[] fullscreenGradientColors = new int[3];
    private final float[] hsvScratch = new float[3];

    @Nullable
    private View targetView;
    @Nullable
    private Supplier<View> fullscreenBackdropSupplier;
    @Nullable
    private Supplier<View> surfaceSupplier;
    @Nullable
    private Supplier<Boolean> canSampleSupplier;
    @Nullable
    private Supplier<Boolean> isFullscreenSupplier;
    @Nullable
    private Bitmap sampleBitmap;
    @Nullable
    private ValueAnimator colorAnimator;
    @Nullable
    private GradientDrawable gradientDrawable;
    @Nullable
    private GradientDrawable fullscreenGradientDrawable;

    @ColorInt
    private int currentBaseColor = Color.TRANSPARENT;
    @ColorInt
    private int currentFsTopColor = Color.BLACK;
    @ColorInt
    private int currentFsMidColor = Color.BLACK;
    @ColorInt
    private int currentFsBotColor = Color.BLACK;
    @ColorInt
    private int targetFsTopColor = Color.BLACK;
    @ColorInt
    private int targetFsMidColor = Color.BLACK;
    @ColorInt
    private int targetFsBotColor = Color.BLACK;
    private boolean isRunning = false;
    private boolean isCopyPending = false;

    private final Runnable sampleRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isRunning) {
                return;
            }
            captureNextFrame();
            mainHandler.postDelayed(this, SAMPLE_INTERVAL_MS);
        }
    };

    /**
     * Attaches the helper to the ambient backdrop view, optional fullscreen backdrop, and
     * surface/state suppliers.
     *
     * @param ambientView          the portrait detail backdrop view receiving the gradient
     * @param fullscreenBackdrop   supplies the player root view for fullscreen letterbox glow
     * @param surfaceProvider      supplies the active {@link SurfaceView} when available
     * @param samplingAllowed      returns {@code true} when playback is active
     * @param fullscreenProvider   returns {@code true} when player is in fullscreen mode
     */
    public void attach(@NonNull final View ambientView,
                       @NonNull final Supplier<View> fullscreenBackdrop,
                       @NonNull final Supplier<View> surfaceProvider,
                       @NonNull final Supplier<Boolean> samplingAllowed,
                       @NonNull final Supplier<Boolean> fullscreenProvider) {
        this.targetView = ambientView;
        this.fullscreenBackdropSupplier = fullscreenBackdrop;
        this.surfaceSupplier = surfaceProvider;
        this.canSampleSupplier = samplingAllowed;
        this.isFullscreenSupplier = fullscreenProvider;
        this.gradientDrawable = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, gradientColors);
        this.gradientDrawable.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        this.fullscreenGradientDrawable = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, fullscreenGradientColors);
        this.fullscreenGradientDrawable.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        ambientView.setBackground(gradientDrawable);
        applyGradientColor(currentBaseColor, 1f);
    }

    /**
     * Evaluates whether ambient mode should run and starts or pauses sampling accordingly.
     */
    public void updateState() {
        final View view = targetView;
        if (view == null) {
            stopSampling();
            return;
        }
        final Context context = view.getContext();
        if (!isEnabled(context)) {
            stopSampling();
            fadeOut();
            return;
        }
        if (currentBaseColor != Color.TRANSPARENT) {
            applyGradientColor(currentBaseColor, 1f);
        }
        if (canSampleSupplier != null && Boolean.TRUE.equals(canSampleSupplier.get())) {
            startSampling();
        } else {
            stopSampling();
        }
    }

    /**
     * Stops sampling and fades out the glow (e.g., when switching videos or stopping playback).
     */
    public void resetGlow() {
        stopSampling();
        fadeOut();
    }

    /**
     * Releases bitmaps, animators, and callbacks when the fragment view is destroyed.
     */
    public void release() {
        stopSampling();
        if (colorAnimator != null) {
            colorAnimator.cancel();
            colorAnimator = null;
        }
        if (sampleBitmap != null) {
            sampleBitmap.recycle();
            sampleBitmap = null;
        }
        targetView = null;
        fullscreenBackdropSupplier = null;
        surfaceSupplier = null;
        canSampleSupplier = null;
        isFullscreenSupplier = null;
        gradientDrawable = null;
        fullscreenGradientDrawable = null;
        currentBaseColor = Color.TRANSPARENT;
        currentFsTopColor = Color.BLACK;
        currentFsMidColor = Color.BLACK;
        currentFsBotColor = Color.BLACK;
    }

    /**
     * Returns {@code true} if API level, dark theme, and user preference allow ambient mode.
     *
     * @param context the context
     * @return whether ambient mode is enabled
     */
    public static boolean isEnabled(@NonNull final Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        if (ThemeHelper.isLightThemeSelected(context)) {
            return false;
        }
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(context.getString(R.string.ambient_mode_key), true);
    }

    private void startSampling() {
        if (isRunning || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        isRunning = true;
        mainHandler.removeCallbacks(sampleRunnable);
        mainHandler.post(sampleRunnable);
    }

    private void stopSampling() {
        isRunning = false;
        isCopyPending = false;
        mainHandler.removeCallbacks(sampleRunnable);
    }

    private void fadeOut() {
        if (currentBaseColor == Color.TRANSPARENT) {
            return;
        }
        final int transparentSameHue = Color.argb(
                0,
                Color.red(currentBaseColor),
                Color.green(currentBaseColor),
                Color.blue(currentBaseColor));
        transitionToColor(transparentSameHue);
    }

    private void captureNextFrame() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || isCopyPending) {
            return;
        }
        if (canSampleSupplier == null || !Boolean.TRUE.equals(canSampleSupplier.get())) {
            stopSampling();
            return;
        }
        final View videoView = surfaceSupplier != null ? surfaceSupplier.get() : null;
        if (videoView == null
                || videoView.getVisibility() != View.VISIBLE
                || videoView.getWidth() <= 0
                || videoView.getHeight() <= 0) {
            return;
        }
        if (sampleBitmap == null || sampleBitmap.isRecycled()) {
            sampleBitmap = Bitmap.createBitmap(
                    SAMPLE_WIDTH, SAMPLE_HEIGHT, Bitmap.Config.ARGB_8888);
        }
        if (videoView instanceof TextureView) {
            final TextureView textureView = (TextureView) videoView;
            if (!textureView.isAvailable()) {
                return;
            }
            textureView.getBitmap(sampleBitmap);
            final int[] zoneColors = extractZoneColors(sampleBitmap);
            targetFsTopColor = zoneColors[1];
            targetFsMidColor = zoneColors[2];
            targetFsBotColor = zoneColors[3];
            transitionToColor(zoneColors[0]);
        } else if (videoView instanceof SurfaceView) {
            final SurfaceView surfaceView = (SurfaceView) videoView;
            if (!surfaceView.getHolder().getSurface().isValid()) {
                return;
            }
            isCopyPending = true;
            requestPixelCopy(surfaceView, sampleBitmap);
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    private void requestPixelCopy(@NonNull final SurfaceView surfaceView,
                                  @NonNull final Bitmap bitmap) {
        try {
            PixelCopy.request(surfaceView, bitmap, copyResult -> {
                isCopyPending = false;
                if (!isRunning || targetView == null) {
                    return;
                }
                if (copyResult == PixelCopy.SUCCESS) {
                    final int[] zoneColors = extractZoneColors(bitmap);
                    targetFsTopColor = zoneColors[1];
                    targetFsMidColor = zoneColors[2];
                    targetFsBotColor = zoneColors[3];
                    transitionToColor(zoneColors[0]);
                }
            }, mainHandler);
        } catch (final IllegalArgumentException ignored) {
            // Surface may have been destroyed between the validity check and request
            isCopyPending = false;
        }
    }

    private int[] extractZoneColors(@NonNull final Bitmap bitmap) {
        final int width = bitmap.getWidth();
        final int height = bitmap.getHeight();
        final int band = Math.max(1, height / 3);

        final int topColor = sampleBandColor(bitmap, 0, band, width, true);
        final int midColor = sampleBandColor(bitmap, band, band * 2, width, true);
        final int botColor = sampleBandColor(bitmap, band * 2, height, width, true);
        final int detailColor = sampleBandColor(bitmap, 0, height, width, false);
        return new int[] {detailColor, topColor, midColor, botColor};
    }

    @ColorInt
    private int sampleBandColor(@NonNull final Bitmap bitmap,
                                final int startY,
                                final int endY,
                                final int width,
                                final boolean forFullscreen) {
        long redSum = 0;
        long greenSum = 0;
        long blueSum = 0;
        long totalWeight = 0;

        for (int y = startY; y < endY; y++) {
            final int weight = !forFullscreen && y >= bitmap.getHeight() / 2 ? 2 : 1;
            for (int x = 0; x < width; x++) {
                final int pixel = bitmap.getPixel(x, y);
                redSum += (long) Color.red(pixel) * weight;
                greenSum += (long) Color.green(pixel) * weight;
                blueSum += (long) Color.blue(pixel) * weight;
                totalWeight += weight;
            }
        }

        if (totalWeight == 0) {
            return Color.DKGRAY;
        }

        final int avgR = (int) (redSum / totalWeight);
        final int avgG = (int) (greenSum / totalWeight);
        final int avgB = (int) (blueSum / totalWeight);
        Color.RGBToHSV(avgR, avgG, avgB, hsvScratch);

        if (hsvScratch[1] > 0.06f) {
            hsvScratch[1] = Math.min(1.0f, hsvScratch[1] * (forFullscreen ? 1.55f : 1.45f));
        }
        final float minV = forFullscreen ? 0.08f : 0.25f;
        final float maxV = forFullscreen ? 0.92f : 0.85f;
        hsvScratch[2] = Math.max(minV, Math.min(maxV, hsvScratch[2]));
        return Color.HSVToColor(hsvScratch);
    }

    private void transitionToColor(@ColorInt final int targetColor) {
        if (targetView == null) {
            return;
        }
        final int startColor = currentBaseColor == Color.TRANSPARENT
                ? Color.argb(0, Color.red(targetColor),
                        Color.green(targetColor), Color.blue(targetColor))
                : currentBaseColor;
        final int startTop = currentFsTopColor;
        final int startMid = currentFsMidColor;
        final int startBot = currentFsBotColor;
        if (colorAnimator != null) {
            colorAnimator.cancel();
        }
        colorAnimator = ValueAnimator.ofFloat(0f, 1f);
        colorAnimator.setDuration(COLOR_TRANSITION_MS);
        colorAnimator.setInterpolator(new DecelerateInterpolator());
        colorAnimator.addUpdateListener(anim -> {
            final float f = (float) anim.getAnimatedValue();
            currentFsTopColor = lerpColor(startTop, targetFsTopColor, f);
            currentFsMidColor = lerpColor(startMid, targetFsMidColor, f);
            currentFsBotColor = lerpColor(startBot, targetFsBotColor, f);
            applyGradientColor(lerpColor(startColor, targetColor, f), 1f);
        });
        colorAnimator.start();
    }

    @ColorInt
    private static int lerpColor(@ColorInt final int start,
                                 @ColorInt final int end,
                                 final float fraction) {
        final int a = Math.round(Color.alpha(start)
                + (Color.alpha(end) - Color.alpha(start)) * fraction);
        final int r = Math.round(Color.red(start)
                + (Color.red(end) - Color.red(start)) * fraction);
        final int g = Math.round(Color.green(start)
                + (Color.green(end) - Color.green(start)) * fraction);
        final int b = Math.round(Color.blue(start)
                + (Color.blue(end) - Color.blue(start)) * fraction);
        return Color.argb(a, r, g, b);
    }

    private void applyGradientColor(@ColorInt final int baseColor, final float unused) {
        currentBaseColor = Color.alpha(baseColor) == 0 ? Color.TRANSPARENT : baseColor;
        final GradientDrawable drawable = gradientDrawable;
        final float intensity = Color.alpha(baseColor) / 255f;
        final int r = Color.red(baseColor);
        final int g = Color.green(baseColor);
        final int b = Color.blue(baseColor);
        if (drawable != null) {
            gradientColors[0] = Color.argb(Math.round(ALPHA_TOP * intensity), r, g, b);
            gradientColors[1] = Color.argb(Math.round(ALPHA_MID * intensity), r, g, b);
            gradientColors[2] = Color.argb(Math.round(ALPHA_LOW * intensity), r, g, b);
            gradientColors[3] = Color.TRANSPARENT;
            drawable.setColors(gradientColors);
        }

        final View fsBackdrop = fullscreenBackdropSupplier != null
                ? fullscreenBackdropSupplier.get()
                : null;
        if (fsBackdrop != null) {
            final boolean isFs = isFullscreenSupplier != null
                    && Boolean.TRUE.equals(isFullscreenSupplier.get());
            if (isFs && intensity > 0f && fullscreenGradientDrawable != null) {
                final float scale = FULLSCREEN_BAR_INTENSITY * intensity;
                fullscreenGradientColors[0] = scaleOverBlack(currentFsTopColor, scale);
                fullscreenGradientColors[1] = scaleOverBlack(currentFsMidColor, scale);
                fullscreenGradientColors[2] = scaleOverBlack(currentFsBotColor, scale);
                fullscreenGradientDrawable.setColors(fullscreenGradientColors);
                fsBackdrop.setBackground(fullscreenGradientDrawable);
            } else {
                fsBackdrop.setBackgroundColor(Color.BLACK);
            }
        }
    }

    @ColorInt
    private static int scaleOverBlack(@ColorInt final int color, final float scale) {
        return Color.rgb(
                Math.round(Color.red(color) * scale),
                Math.round(Color.green(color) * scale),
                Math.round(Color.blue(color) * scale));
    }
}
