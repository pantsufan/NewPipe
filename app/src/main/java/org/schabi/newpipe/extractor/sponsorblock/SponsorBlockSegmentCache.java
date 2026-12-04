package org.schabi.newpipe.extractor.sponsorblock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.extractor.stream.StreamInfo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory cache for SponsorBlock segments keyed by (serviceId, videoId) so NewPipe's
 * immutable NewPipeExtractor {@link StreamInfo} does not need to be modified.
 */
public final class SponsorBlockSegmentCache {

    private static final Map<String, SponsorBlockSegment[]> CACHE = new ConcurrentHashMap<>();

    private SponsorBlockSegmentCache() {
    }

    private static String key(@NonNull final StreamInfo info) {
        return info.getServiceId() + ":" + info.getId().split("\\?")[0];
    }

    @Nullable
    public static SponsorBlockSegment[] getSegments(@Nullable final StreamInfo info) {
        if (info == null) {
            return null;
        }
        return CACHE.get(key(info));
    }

    public static void setSegments(
            @NonNull final StreamInfo info,
            @NonNull final SponsorBlockSegment[] segments) {
        CACHE.put(key(info), segments);
    }

    public static void addSegment(
            @NonNull final StreamInfo info,
            @NonNull final SponsorBlockSegment segment) {
        final String k = key(info);
        final SponsorBlockSegment[] existing = CACHE.get(k);
        final List<SponsorBlockSegment> list = existing == null
                ? new ArrayList<>()
                : new ArrayList<>(Arrays.asList(existing));
        list.add(segment);
        CACHE.put(k, list.toArray(new SponsorBlockSegment[0]));
    }

    public static void removeSegment(
            @NonNull final StreamInfo info,
            @NonNull final String uuid) {
        final String k = key(info);
        final SponsorBlockSegment[] existing = CACHE.get(k);
        if (existing == null) {
            return;
        }
        final List<SponsorBlockSegment> list = new ArrayList<>(existing.length);
        for (final SponsorBlockSegment seg : existing) {
            if (!uuid.equals(seg.uuid)) {
                list.add(seg);
            }
        }
        CACHE.put(k, list.toArray(new SponsorBlockSegment[0]));
    }
}
