package org.schabi.newpipe.local.recommendations

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.View
import android.view.ViewGroup
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.Disposable
import java.util.function.Supplier
import org.schabi.newpipe.R
import org.schabi.newpipe.error.ErrorInfo
import org.schabi.newpipe.error.UserAction
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.fragments.list.BaseListFragment

/**
 * Displays locally generated video recommendations derived from watch history.
 * Supports pull-to-refresh for manual updates and automatic refresh when cache is stale
 * or new watch history is recorded.
 */
class RecommendedFragment : BaseListFragment<List<StreamInfoItem>, Void>() {

    private var swipeRefreshLayout: SwipeRefreshLayout? = null
    private var currentWorker: Disposable? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = inflater.inflate(R.layout.fragment_recommended, container, false)

    override fun initViews(rootView: View, savedInstanceState: Bundle?) {
        super.initViews(rootView, savedInstanceState)
        swipeRefreshLayout = rootView.findViewById(R.id.swipe_refresh_layout)
        swipeRefreshLayout?.setOnRefreshListener {
            reloadContent()
        }
    }

    override fun onResume() {
        super.onResume()
        if (useAsFrontPage && activity != null) {
            setTitle(getString(R.string.tab_recommended))
        }
        if (!isLoading.get() && infoListAdapter != null) {
            startLoading(false)
        }
    }

    override fun onDestroyView() {
        swipeRefreshLayout?.setOnRefreshListener(null)
        swipeRefreshLayout = null
        super.onDestroyView()
    }

    override fun onDestroy() {
        currentWorker?.dispose()
        currentWorker = null
        super.onDestroy()
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)
        val actionBar = activity?.supportActionBar
        if (actionBar != null && useAsFrontPage) {
            actionBar.setDisplayHomeAsUpEnabled(false)
        }
    }

    override fun doInitialLoadLogic() {
        startLoading(false)
    }

    override fun startLoading(forceLoad: Boolean) {
        super.startLoading(forceLoad)
        currentWorker?.dispose()
        val ctx = context ?: return
        currentWorker = LocalRecommendationsEngine.getRecommendations(ctx, forceLoad)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe(
                { items ->
                    swipeRefreshLayout?.isRefreshing = false
                    handleResult(items)
                },
                { throwable ->
                    swipeRefreshLayout?.isRefreshing = false
                    showError(
                        ErrorInfo(
                            throwable,
                            UserAction.REQUESTED_KIOSK,
                            "Local recommendations"
                        )
                    )
                }
            )
    }

    override fun handleResult(result: List<StreamInfoItem>) {
        super.handleResult(result)
        infoListAdapter.clearStreamItemList()
        if (result.isEmpty()) {
            showEmptyState()
        } else {
            infoListAdapter.addInfoItemList(result)
            showListFooter(false)
        }
        if (useAsFrontPage && activity != null) {
            setTitle(getString(R.string.tab_recommended))
        }
    }

    override fun loadMoreItems() {
        // All recommendations are loaded in a single ranked batch.
    }

    override fun hasMoreItems(): Boolean = false

    override fun getListHeaderSupplier(): Supplier<View>? = null
}
