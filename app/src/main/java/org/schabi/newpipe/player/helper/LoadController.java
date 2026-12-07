package org.schabi.newpipe.player.helper;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.upstream.DefaultAllocator;

/**
 * Custom {@link DefaultLoadControl} tuned for smoother high-resolution (2K/4K) playback
 * on slow or variable connections, with a larger forward buffer and a 30s back buffer.
 */
public class LoadController extends DefaultLoadControl {

    public static final String TAG = "LoadController";
    private static final int MIN_BUFFER_MS = 90_000;
    private static final int MAX_BUFFER_MS = 180_000;
    private static final int BUFFER_FOR_PLAYBACK_MS = 3_500;
    private static final int BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 8_000;
    private static final int BACK_BUFFER_DURATION_MS = 30_000;

    private boolean preloadingEnabled = true;

    public LoadController() {
        super(
                new DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
                MIN_BUFFER_MS,
                MAX_BUFFER_MS,
                BUFFER_FOR_PLAYBACK_MS,
                BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                C.LENGTH_UNSET,
                true,
                BACK_BUFFER_DURATION_MS,
                true
        );
    }

    @Override
    public void onPrepared() {
        preloadingEnabled = true;
        super.onPrepared();
    }

    @Override
    public void onStopped() {
        preloadingEnabled = true;
        super.onStopped();
    }

    @Override
    public void onReleased() {
        preloadingEnabled = true;
        super.onReleased();
    }

    @Override
    public boolean shouldContinueLoading(final long playbackPositionUs,
                                         final long bufferedDurationUs,
                                         final float playbackSpeed) {
        if (!preloadingEnabled) {
            return false;
        }
        return super.shouldContinueLoading(
                playbackPositionUs, bufferedDurationUs, playbackSpeed);
    }

    public void disablePreloadingOfCurrentTrack() {
        preloadingEnabled = false;
    }
}
