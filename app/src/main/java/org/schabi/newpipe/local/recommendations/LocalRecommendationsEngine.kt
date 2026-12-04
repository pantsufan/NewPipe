package org.schabi.newpipe.local.recommendations

import android.content.Context
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.schedulers.Schedulers
import org.schabi.newpipe.database.stream.StreamStatisticsEntry
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.local.history.HistoryRecordManager
import org.schabi.newpipe.util.ExtractorHelper
import org.schabi.newpipe.util.StreamItemFilterHelper

/**
 * Generates personalized video recommendations locally from watch history without sending
 * any data to external servers. Fetches related streams for recent watched videos, filters
 * out already-watched and user-filtered items, and ranks by co-occurrence, recency, and
 * channel diversity.
 */
object LocalRecommendationsEngine {

    private const val MAX_SEEDS = 8
    private const val MAX_SEEDS_PER_CHANNEL = 2
    private const val MAX_CONCURRENCY = 3
    private const val MAX_PER_CHANNEL = 2
    private const val MAX_RESULTS = 60
    private const val CACHE_TTL_MS = 2 * 60 * 60 * 1000L // 2 hours

    @Volatile
    private var cachedItems: List<StreamInfoItem> = emptyList()

    @Volatile
    private var lastUpdatedMillis: Long = 0L

    @Volatile
    private var lastTopSeedUrl: String? = null

    private data class ScoredCandidate(
        val item: StreamInfoItem,
        var score: Double = 0.0,
        var coOccurrence: Int = 0
    )

    fun clearCache() {
        cachedItems = emptyList()
        lastUpdatedMillis = 0L
        lastTopSeedUrl = null
    }

    fun getRecommendations(
        context: Context,
        forceRefresh: Boolean
    ): Single<List<StreamInfoItem>> {
        val appContext = context.applicationContext
        val historyManager = HistoryRecordManager(appContext)

        return historyManager.getStreamStatistics()
            .firstOrError()
            .flatMap { stats ->
                val sortedStats = stats.sortedByDescending { it.latestAccessDate }
                if (sortedStats.isEmpty()) {
                    clearCache()
                    return@flatMap Single.just(emptyList())
                }

                val latestUrl = sortedStats.first().streamEntity.url
                val now = System.currentTimeMillis()
                val cacheValid = !forceRefresh &&
                    cachedItems.isNotEmpty() &&
                    (now - lastUpdatedMillis) < CACHE_TTL_MS &&
                    latestUrl == lastTopSeedUrl

                if (cacheValid) {
                    val filteredCached = StreamItemFilterHelper.filterItems(appContext, cachedItems)
                    return@flatMap Single.just(filteredCached)
                }

                buildFromHistory(appContext, sortedStats, latestUrl)
            }
            .subscribeOn(Schedulers.io())
    }

    private fun buildFromHistory(
        context: Context,
        sortedStats: List<StreamStatisticsEntry>,
        latestUrl: String
    ): Single<List<StreamInfoItem>> {
        val watchedUrls = sortedStats.mapTo(HashSet()) { it.streamEntity.url }
        val seeds = selectDiverseSeeds(sortedStats)

        return Observable.fromIterable(seeds.withIndex().toList())
            .flatMap(
                { (index, entry) ->
                    ExtractorHelper.getStreamInfo(
                        entry.streamEntity.serviceId,
                        entry.streamEntity.url,
                        false
                    )
                        .toObservable()
                        .map { info -> index to info }
                        .onErrorComplete()
                },
                MAX_CONCURRENCY
            )
            .toList()
            .map { seedResults ->
                val candidates = LinkedHashMap<String, ScoredCandidate>()

                for ((seedIndex, streamInfo) in seedResults) {
                    val recencyWeight = 1.0 / (1.0 + seedIndex * 0.35)
                    for (related in streamInfo.relatedItems) {
                        if (related !is StreamInfoItem) continue
                        if (watchedUrls.contains(related.url)) continue
                        if (!StreamItemFilterHelper.shouldKeepItem(context, related)) continue

                        val entry = candidates.getOrPut(related.url) {
                            ScoredCandidate(related)
                        }
                        entry.score += recencyWeight
                        entry.coOccurrence += 1
                    }
                }

                val ranked = candidates.values
                    .sortedByDescending { it.score + (it.coOccurrence - 1) * 1.2 }

                val channelCounts = HashMap<String, Int>()
                val diversified = ArrayList<StreamInfoItem>(MAX_RESULTS)
                for (candidate in ranked) {
                    val channelKey = candidate.item.uploaderUrl
                        ?: candidate.item.uploaderName
                        ?: ""
                    val count = channelCounts[channelKey] ?: 0
                    if (channelKey.isNotEmpty() && count >= MAX_PER_CHANNEL) {
                        continue
                    }
                    channelCounts[channelKey] = count + 1
                    diversified.add(candidate.item)
                    if (diversified.size >= MAX_RESULTS) {
                        break
                    }
                }

                cachedItems = diversified
                lastUpdatedMillis = System.currentTimeMillis()
                lastTopSeedUrl = latestUrl
                diversified
            }
    }

    private fun selectDiverseSeeds(
        sortedStats: List<StreamStatisticsEntry>
    ): List<StreamStatisticsEntry> {
        val seeds = ArrayList<StreamStatisticsEntry>(MAX_SEEDS)
        val seedChannelCounts = HashMap<String, Int>()
        val selectedUrls = HashSet<String>()

        for (entry in sortedStats) {
            val channelKey = entry.streamEntity.uploaderUrl
                ?: entry.streamEntity.uploader
                ?: ""
            val count = seedChannelCounts[channelKey] ?: 0
            if (channelKey.isNotEmpty() && count >= MAX_SEEDS_PER_CHANNEL) {
                continue
            }
            seedChannelCounts[channelKey] = count + 1
            seeds.add(entry)
            selectedUrls.add(entry.streamEntity.url)
            if (seeds.size >= MAX_SEEDS) {
                return seeds
            }
        }

        // Fallback if history has fewer distinct channels than needed to fill MAX_SEEDS
        for (entry in sortedStats) {
            if (selectedUrls.add(entry.streamEntity.url)) {
                seeds.add(entry)
                if (seeds.size >= MAX_SEEDS) {
                    break
                }
            }
        }
        return seeds
    }
}
