package org.schabi.newpipe.util;

import android.content.Context;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SearchView;

import org.schabi.newpipe.R;
import org.schabi.newpipe.database.LocalItem;
import org.schabi.newpipe.database.playlist.PlaylistMetadataEntry;
import org.schabi.newpipe.database.playlist.PlaylistStreamEntry;
import org.schabi.newpipe.database.playlist.model.PlaylistRemoteEntity;
import org.schabi.newpipe.database.stream.StreamStatisticsEntry;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.comments.CommentsInfoItem;
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/**
 * Provides PipePipe-style "Search in page" toolbar filtering for list fragments.
 *
 * @param <T> item type held by the list adapter ({@link InfoItem} or {@link LocalItem})
 */
public final class InPageSearchHelper<T> {

    private static final int MENU_ORDER = 900;

    private final BiPredicate<T, String> matcher;
    private final List<T> originalItems = new ArrayList<>();
    private String activeQuery = "";

    public InPageSearchHelper(@NonNull final BiPredicate<T, String> matcher) {
        this.matcher = matcher;
    }

    /**
     * Adds the "Search in page" menu item with an expandable {@link SearchView}.
     *
     * @param context         the context
     * @param menu            the options menu
     * @param itemsSupplier   supplies the mutable list backed by the adapter
     * @param notifyCallback  notifies the adapter after filtering
     */
    public void onCreateOptionsMenu(@NonNull final Context context,
                                    @NonNull final Menu menu,
                                    @NonNull final Supplier<List<T>> itemsSupplier,
                                    @NonNull final Runnable notifyCallback) {
        if (menu.findItem(R.string.search_in_page) != null) {
            return;
        }
        final MenuItem searchItem = menu.add(
                Menu.NONE,
                R.string.search_in_page,
                MENU_ORDER,
                R.string.search_in_page);
        searchItem.setIcon(R.drawable.ic_search);
        searchItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW);

        final SearchView searchView = new SearchView(context);
        searchView.setQueryHint(context.getString(R.string.search_in_page_hint));
        searchView.setMaxWidth(Integer.MAX_VALUE);
        searchItem.setActionView(searchView);

        searchItem.setOnActionExpandListener(new MenuItem.OnActionExpandListener() {
            @Override
            public boolean onMenuItemActionExpand(@NonNull final MenuItem item) {
                searchView.post(() -> {
                    searchView.setIconified(false);
                    searchView.requestFocus();
                    final View focus = searchView.findFocus();
                    final InputMethodManager imm = (InputMethodManager) context
                            .getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null && focus != null) {
                        imm.showSoftInput(focus, InputMethodManager.SHOW_IMPLICIT);
                    }
                });
                return true;
            }

            @Override
            public boolean onMenuItemActionCollapse(@NonNull final MenuItem item) {
                restoreOriginalItems(itemsSupplier.get(), notifyCallback);
                return true;
            }
        });

        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(final String query) {
                applyFilter(query, itemsSupplier.get(), notifyCallback);
                searchView.clearFocus();
                return true;
            }

            @Override
            public boolean onQueryTextChange(final String newText) {
                applyFilter(newText, itemsSupplier.get(), notifyCallback);
                return true;
            }
        });
    }

    /**
     * Clears any cached backup and active query (call on reload or view destruction).
     */
    public void reset() {
        originalItems.clear();
        activeQuery = "";
    }

    /**
     * Returns {@code true} when a non-empty in-page filter is currently active.
     *
     * @return whether filtering is active
     */
    public boolean isFiltering() {
        return !activeQuery.isEmpty();
    }

    private void applyFilter(@Nullable final String rawQuery,
                             @Nullable final List<T> adapterItems,
                             @NonNull final Runnable notifyCallback) {
        if (adapterItems == null) {
            return;
        }
        final String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            restoreOriginalItems(adapterItems, notifyCallback);
            return;
        }
        if (originalItems.isEmpty() && activeQuery.isEmpty()) {
            originalItems.addAll(adapterItems);
        }
        activeQuery = query;
        adapterItems.clear();
        for (final T item : originalItems) {
            if (matcher.test(item, query)) {
                adapterItems.add(item);
            }
        }
        notifyCallback.run();
    }

    private void restoreOriginalItems(@Nullable final List<T> adapterItems,
                                      @NonNull final Runnable notifyCallback) {
        if (activeQuery.isEmpty() && originalItems.isEmpty()) {
            return;
        }
        activeQuery = "";
        if (adapterItems != null && !originalItems.isEmpty()) {
            adapterItems.clear();
            adapterItems.addAll(originalItems);
            notifyCallback.run();
        }
        originalItems.clear();
    }

    /**
     * Matches an {@link InfoItem} against a lowercase query string.
     *
     * @param item       the info item
     * @param queryLower lowercase query
     * @return {@code true} if the item matches
     */
    public static boolean matchesInfoItem(@NonNull final InfoItem item,
                                          @NonNull final String queryLower) {
        if (containsIgnoreCase(item.getName(), queryLower)) {
            return true;
        }
        if (item instanceof StreamInfoItem) {
            final StreamInfoItem stream = (StreamInfoItem) item;
            return containsIgnoreCase(stream.getUploaderName(), queryLower)
                    || containsIgnoreCase(stream.getShortDescription(), queryLower);
        }
        if (item instanceof PlaylistInfoItem) {
            return containsIgnoreCase(((PlaylistInfoItem) item).getUploaderName(), queryLower);
        }
        if (item instanceof CommentsInfoItem) {
            final CommentsInfoItem comment = (CommentsInfoItem) item;
            return containsIgnoreCase(comment.getUploaderName(), queryLower)
                    || (comment.getCommentText() != null
                    && containsIgnoreCase(comment.getCommentText().toString(), queryLower));
        }
        return false;
    }

    /**
     * Matches a {@link LocalItem} against a lowercase query string.
     *
     * @param item       the local item
     * @param queryLower lowercase query
     * @return {@code true} if the item matches
     */
    public static boolean matchesLocalItem(@NonNull final LocalItem item,
                                           @NonNull final String queryLower) {
        if (item instanceof StreamStatisticsEntry) {
            final StreamStatisticsEntry entry = (StreamStatisticsEntry) item;
            return containsIgnoreCase(entry.getStreamEntity().getTitle(), queryLower)
                    || containsIgnoreCase(entry.getStreamEntity().getUploader(), queryLower);
        }
        if (item instanceof PlaylistStreamEntry) {
            final PlaylistStreamEntry entry = (PlaylistStreamEntry) item;
            return containsIgnoreCase(entry.getStreamEntity().getTitle(), queryLower)
                    || containsIgnoreCase(entry.getStreamEntity().getUploader(), queryLower);
        }
        if (item instanceof PlaylistMetadataEntry) {
            return containsIgnoreCase(
                    ((PlaylistMetadataEntry) item).getOrderingName(), queryLower);
        }
        if (item instanceof PlaylistRemoteEntity) {
            final PlaylistRemoteEntity remote = (PlaylistRemoteEntity) item;
            return containsIgnoreCase(remote.getOrderingName(), queryLower)
                    || containsIgnoreCase(remote.getUploader(), queryLower);
        }
        return false;
    }

    private static boolean containsIgnoreCase(@Nullable final String text,
                                              @NonNull final String queryLower) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(queryLower);
    }
}
