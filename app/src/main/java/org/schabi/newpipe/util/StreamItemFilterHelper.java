package org.schabi.newpipe.util;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import org.schabi.newpipe.R;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.stream.ContentAvailability;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Filters {@link InfoItem} lists according to user preferences for short videos,
 * paid/members-only content, and upcoming/future items.
 */
public final class StreamItemFilterHelper {

    private StreamItemFilterHelper() {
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

        if (prefs.getBoolean(context.getString(R.string.filter_shorts_key), false)
                && streamItem.isShortFormContent()) {
            return false;
        }

        if (prefs.getBoolean(context.getString(R.string.filter_paid_contents_key), false)) {
            final ContentAvailability availability = streamItem.getContentAvailability();
            if (availability == ContentAvailability.PAID
                    || availability == ContentAvailability.MEMBERSHIP) {
                return false;
            }
        }

        if (prefs.getBoolean(context.getString(R.string.filter_future_items_key), true)) {
            if (streamItem.getContentAvailability() == ContentAvailability.UPCOMING) {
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
