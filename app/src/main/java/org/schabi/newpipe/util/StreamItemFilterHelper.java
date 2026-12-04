package org.schabi.newpipe.util;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import org.schabi.newpipe.R;
import org.schabi.newpipe.database.stream.model.StreamEntity;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.stream.ContentAvailability;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Filters {@link InfoItem} and {@link StreamEntity} lists according to user preferences for
 * short videos, paid/members-only content, and upcoming/future items.
 */
public final class StreamItemFilterHelper {

    private static final String PREF_KNOWN_SHORTS = "known_short_stream_keys";
    private static final String PREF_KNOWN_PAID = "known_paid_stream_keys";

    private StreamItemFilterHelper() {
    }

    private static String streamKey(final int serviceId, @NonNull final String url) {
        return serviceId + ":" + url;
    }

    private static void rememberStreamKey(
            @NonNull final SharedPreferences prefs,
            @NonNull final String prefKey,
            @NonNull final String streamKey) {
        final Set<String> existing = prefs.getStringSet(prefKey, null);
        if (existing != null && existing.contains(streamKey)) {
            return;
        }
        final Set<String> updated = existing == null
                ? new HashSet<>()
                : new HashSet<>(existing);
        updated.add(streamKey);
        prefs.edit().putStringSet(prefKey, updated).apply();
    }

    /**
     * Checks whether the given {@link InfoItem} should be kept based on filter preferences.
     *
     * @param context the application or activity context
     * @param item    the item to evaluate
     * @return {@code true} if the item should be displayed, {@code false} if filtered out
     */
    public static boolean shouldKeepItem(@NonNull final Context context,
                                         @NonNull final InfoItem item) {
        if (!(item instanceof StreamInfoItem)) {
            return true;
        }

        final StreamInfoItem streamItem = (StreamInfoItem) item;
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        final String key = streamKey(streamItem.getServiceId(), streamItem.getUrl());

        if (streamItem.isShortFormContent()) {
            rememberStreamKey(prefs, PREF_KNOWN_SHORTS, key);
            if (prefs.getBoolean(context.getString(R.string.filter_shorts_key), false)) {
                return false;
            }
        }

        final ContentAvailability availability = streamItem.getContentAvailability();
        if (availability == ContentAvailability.PAID
                || availability == ContentAvailability.MEMBERSHIP) {
            rememberStreamKey(prefs, PREF_KNOWN_PAID, key);
            if (prefs.getBoolean(context.getString(R.string.filter_paid_contents_key), false)) {
                return false;
            }
        }

        if (prefs.getBoolean(context.getString(R.string.filter_future_items_key), true)) {
            if (availability == ContentAvailability.UPCOMING) {
                return false;
            }
            if (streamItem.getUploadDate() != null
                    && streamItem.getUploadDate().offsetDateTime().isAfter(OffsetDateTime.now())) {
                return false;
            }
        }

        return true;
    }

    /**
     * Checks whether a cached feed {@link StreamEntity} should be kept in What's New.
     *
     * @param context the application or activity context
     * @param entity  the stored stream entity
     * @return {@code true} if the entity should be displayed, {@code false} if filtered out
     */
    public static boolean shouldKeepStreamEntity(@NonNull final Context context,
                                                 @NonNull final StreamEntity entity) {
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        final String key = streamKey(entity.getServiceId(), entity.getUrl());

        if (prefs.getBoolean(context.getString(R.string.filter_shorts_key), false)) {
            final Set<String> knownShorts = prefs.getStringSet(PREF_KNOWN_SHORTS, null);
            if (knownShorts != null && knownShorts.contains(key)) {
                return false;
            }
        }

        if (prefs.getBoolean(context.getString(R.string.filter_paid_contents_key), false)) {
            final Set<String> knownPaid = prefs.getStringSet(PREF_KNOWN_PAID, null);
            if (knownPaid != null && knownPaid.contains(key)) {
                return false;
            }
        }

        if (prefs.getBoolean(context.getString(R.string.filter_future_items_key), true)) {
            if (entity.getUploadDate() != null
                    && entity.getUploadDate().isAfter(OffsetDateTime.now())) {
                return false;
            }
        }

        return true;
    }

    /**
     * Returns a new list containing only items that pass
     * {@link #shouldKeepItem(Context, InfoItem)}.
     *
     * @param context the application or activity context
     * @param items   the source list of items
     * @param <I>     the {@link InfoItem} subtype
     * @return filtered list of items
     */
    @NonNull
    public static <I extends InfoItem> List<I> filterItems(@NonNull final Context context,
                                                           @NonNull final List<I> items) {
        return items.stream()
                .filter(item -> shouldKeepItem(context, item))
                .collect(Collectors.toList());
    }
}
