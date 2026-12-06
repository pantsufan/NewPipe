package org.schabi.newpipe.util;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;
import com.grack.nanojson.JsonStringWriter;
import com.grack.nanojson.JsonWriter;

import org.schabi.newpipe.R;
import org.schabi.newpipe.database.stream.model.StreamEntity;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.channel.ChannelInfoItem;
import org.schabi.newpipe.extractor.stream.ContentAvailability;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Filters {@link InfoItem} and {@link StreamEntity} lists according to user preferences for
 * short videos, paid/members-only content, upcoming/future items, and blocked channels.
 */
public final class StreamItemFilterHelper {

    private static final String PREF_KNOWN_SHORTS = "known_short_stream_keys";
    private static final String PREF_KNOWN_PAID = "known_paid_stream_keys";
    private static final String PREF_BLOCKED_CHANNELS = "blocked_channels_json";

    private static Map<String, String> blockedChannelsCache;

    private StreamItemFilterHelper() {
    }

    /**
     * Builds the unique storage key for a channel.
     *
     * @param serviceId   the service ID
     * @param uploaderUrl the channel URL
     * @return key in the form {@code serviceId:url}
     */
    @NonNull
    public static String channelKey(final int serviceId, @NonNull final String uploaderUrl) {
        return serviceId + ":" + uploaderUrl.trim();
    }

    private static synchronized Map<String, String> getBlockedChannelsMap(
            @NonNull final Context context) {
        if (blockedChannelsCache != null) {
            return blockedChannelsCache;
        }
        final Map<String, String> loaded = new LinkedHashMap<>();
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        final String raw = prefs.getString(PREF_BLOCKED_CHANNELS, null);
        if (raw != null && !raw.isEmpty()) {
            try {
                final JsonObject obj = JsonParser.object().from(raw);
                for (final String key : obj.keySet()) {
                    final String name = obj.getString(key, key);
                    loaded.put(key, name);
                }
            } catch (final JsonParserException ignored) {
                // Ignore corrupted preference data and start clean
            }
        }
        blockedChannelsCache = loaded;
        return blockedChannelsCache;
    }

    private static synchronized void saveBlockedChannelsMap(
            @NonNull final Context context,
            @NonNull final Map<String, String> map) {
        blockedChannelsCache = new LinkedHashMap<>(map);
        final JsonStringWriter writer = JsonWriter.string().object();
        for (final Map.Entry<String, String> entry : map.entrySet()) {
            writer.value(entry.getKey(), entry.getValue());
        }
        final String json = writer.end().done();
        PreferenceManager.getDefaultSharedPreferences(context)
                .edit()
                .putString(PREF_BLOCKED_CHANNELS, json)
                .apply();
    }

    /**
     * Blocks a channel globally across filtered feeds and recommendations.
     *
     * @param context      the application or activity context
     * @param serviceId    the service ID
     * @param uploaderUrl  the channel URL
     * @param uploaderName the channel display name
     */
    public static synchronized void blockChannel(@NonNull final Context context,
                                                 final int serviceId,
                                                 @NonNull final String uploaderUrl,
                                                 @Nullable final String uploaderName) {
        final String trimmedUrl = uploaderUrl.trim();
        if (trimmedUrl.isEmpty()) {
            return;
        }
        final Map<String, String> map = new LinkedHashMap<>(getBlockedChannelsMap(context));
        final String displayName = uploaderName != null && !uploaderName.trim().isEmpty()
                ? uploaderName.trim()
                : trimmedUrl;
        map.put(channelKey(serviceId, trimmedUrl), displayName);
        saveBlockedChannelsMap(context, map);
    }

    /**
     * Unblocks a previously blocked channel by its storage key.
     *
     * @param context    the application or activity context
     * @param channelKey key returned by {@link #channelKey(int, String)}
     */
    public static synchronized void unblockChannel(@NonNull final Context context,
                                                   @NonNull final String channelKey) {
        final Map<String, String> map = new LinkedHashMap<>(getBlockedChannelsMap(context));
        if (map.remove(channelKey) != null) {
            saveBlockedChannelsMap(context, map);
        }
    }

    /**
     * Clears all blocked channels.
     *
     * @param context the application or activity context
     */
    public static synchronized void clearBlockedChannels(@NonNull final Context context) {
        saveBlockedChannelsMap(context, Collections.emptyMap());
    }

    /**
     * Returns an unmodifiable snapshot of blocked channels ({@code channelKey -> displayName}).
     *
     * @param context the application or activity context
     * @return map of blocked channels
     */
    @NonNull
    public static synchronized Map<String, String> getBlockedChannels(
            @NonNull final Context context) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(getBlockedChannelsMap(context)));
    }

    /**
     * Checks whether the given channel is blocked.
     *
     * @param context     the application or activity context
     * @param serviceId   the service ID
     * @param uploaderUrl the channel URL
     * @return {@code true} if blocked
     */
    public static synchronized boolean isChannelBlocked(@NonNull final Context context,
                                                        final int serviceId,
                                                        @Nullable final String uploaderUrl) {
        if (uploaderUrl == null || uploaderUrl.trim().isEmpty()) {
            return false;
        }
        return getBlockedChannelsMap(context).containsKey(channelKey(serviceId, uploaderUrl));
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

    private static void forgetStreamKey(
            @NonNull final SharedPreferences prefs,
            @NonNull final String prefKey,
            @NonNull final String streamKey) {
        final Set<String> existing = prefs.getStringSet(prefKey, null);
        if (existing == null || !existing.contains(streamKey)) {
            return;
        }
        final Set<String> updated = new HashSet<>(existing);
        updated.remove(streamKey);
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
        if (item instanceof ChannelInfoItem) {
            return !isChannelBlocked(context, item.getServiceId(), item.getUrl());
        }
        if (!(item instanceof StreamInfoItem)) {
            return true;
        }

        final StreamInfoItem streamItem = (StreamInfoItem) item;
        if (isChannelBlocked(context, streamItem.getServiceId(), streamItem.getUploaderUrl())) {
            return false;
        }
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        final String key = streamKey(streamItem.getServiceId(), streamItem.getUrl());

        if (streamItem.isShortFormContent()) {
            rememberStreamKey(prefs, PREF_KNOWN_SHORTS, key);
            if (prefs.getBoolean(context.getString(R.string.filter_shorts_key), false)) {
                return false;
            }
        } else {
            forgetStreamKey(prefs, PREF_KNOWN_SHORTS, key);
        }

        final ContentAvailability availability = streamItem.getContentAvailability();
        if (availability == ContentAvailability.PAID
                || availability == ContentAvailability.MEMBERSHIP) {
            rememberStreamKey(prefs, PREF_KNOWN_PAID, key);
            if (prefs.getBoolean(context.getString(R.string.filter_paid_contents_key), false)) {
                return false;
            }
        } else if (availability == ContentAvailability.AVAILABLE) {
            // Forget previously members-only/paid videos once they become free/public
            forgetStreamKey(prefs, PREF_KNOWN_PAID, key);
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
        if (isChannelBlocked(context, entity.getServiceId(), entity.getUploaderUrl())) {
            return false;
        }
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
