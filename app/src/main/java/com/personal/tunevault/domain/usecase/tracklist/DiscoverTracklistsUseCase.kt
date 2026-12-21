package com.personal.tunevault.domain.usecase.tracklist

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery
import com.personal.tunevault.domain.service.TracklistProvider

/**
 * Aggregated result when running multiple [TracklistProvider] strategies together.
 */
data class TracklistDiscoveryResult(
    val candidates: List<TracklistCandidate>,
    val errorsBySource: Map<SegmentSource, DomainError>
)

/**
 * Orchestrates tracklist discovery across injected [TracklistProvider] strategies (Strategy Pattern).
 *
 * Pure Kotlin domain use case with zero Android or framework imports.
 */
class DiscoverTracklistsUseCase(
    private val providers: Set<TracklistProvider>
) {
    /**
     * Executes the strategy matching [source].
     *
     * When [source] is [SegmentSource.YOUTUBE_DESCRIPTION] and no dedicated provider is registered,
     * delegates to the [SegmentSource.YOUTUBE_NATIVE] provider with `nativeChapters` cleared so
     * the caller can explicitly parse the cached description even when native chapters exist (RN-B01).
     */
    suspend operator fun invoke(
        source: SegmentSource,
        query: TracklistQuery
    ): AppResult<List<TracklistCandidate>, DomainError> {
        val exactProvider = providers.firstOrNull { it.sourceType == source }
        if (exactProvider != null) {
            return exactProvider.discover(query)
        }

        if (source == SegmentSource.YOUTUBE_DESCRIPTION) {
            val metadataProvider = providers.firstOrNull { it.sourceType == SegmentSource.YOUTUBE_NATIVE }
            if (metadataProvider != null) {
                val descriptionOnlyQuery = query.copy(nativeChapters = emptyList())
                return metadataProvider.discover(descriptionOnlyQuery)
            }
        }

        return AppResult.Failure(
            DomainError.NotFound("Nenhum provedor de tracklist registrado para a fonte $source.")
        )
    }

    /**
     * Runs every registered (and optionally filtered) eligible strategy sequentially,
     * collecting candidates and isolating per-source failures so one offline/errored source
     * never blocks the others.
     */
    suspend fun discoverAll(
        query: TracklistQuery,
        sources: Set<SegmentSource>? = null
    ): TracklistDiscoveryResult {
        val selectedProviders = providers
            .filter { provider -> sources == null || provider.sourceType in sources }
            .filter { provider -> isEligibleForQuery(provider.sourceType, query) }
            .sortedBy { provider -> sourcePriority(provider.sourceType) }

        val allCandidates = mutableListOf<TracklistCandidate>()
        val errors = LinkedHashMap<SegmentSource, DomainError>()

        for (provider in selectedProviders) {
            when (val result = provider.discover(query)) {
                is AppResult.Success -> allCandidates += result.data
                is AppResult.Failure -> errors[provider.sourceType] = result.error
            }
        }

        return TracklistDiscoveryResult(
            candidates = allCandidates,
            errorsBySource = errors
        )
    }

    private fun isEligibleForQuery(source: SegmentSource, query: TracklistQuery): Boolean =
        when (source) {
            SegmentSource.YOUTUBE_NATIVE,
            SegmentSource.YOUTUBE_DESCRIPTION ->
                query.nativeChapters.isNotEmpty() ||
                    !query.rawDescription.isNullOrBlank() ||
                    !query.youtubeUrl.isNullOrBlank() ||
                    !query.youtubeId.isNullOrBlank()

            SegmentSource.YOUTUBE_COMMENT ->
                !query.youtubeUrl.isNullOrBlank() || !query.youtubeId.isNullOrBlank()

            SegmentSource.MUSICBRAINZ ->
                !query.artistQuery.isNullOrBlank() || !query.albumQuery.isNullOrBlank()

            SegmentSource.USER_MANUAL ->
                !query.pastedText.isNullOrBlank()
        }

    private fun sourcePriority(source: SegmentSource): Int = when (source) {
        SegmentSource.YOUTUBE_NATIVE -> 0
        SegmentSource.YOUTUBE_DESCRIPTION -> 1
        SegmentSource.USER_MANUAL -> 2
        SegmentSource.YOUTUBE_COMMENT -> 3
        SegmentSource.MUSICBRAINZ -> 4
    }
}
