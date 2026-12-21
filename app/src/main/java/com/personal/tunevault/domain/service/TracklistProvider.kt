package com.personal.tunevault.domain.service

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.TracklistCandidate
import com.personal.tunevault.domain.model.TracklistQuery

/**
 * Strategy Pattern contract: each tracklist discovery source (YouTube metadata, comments,
 * MusicBrainz, pasted free text) returns a unified list of [TracklistCandidate].
 */
interface TracklistProvider {
    val sourceType: SegmentSource
    suspend fun discover(query: TracklistQuery): AppResult<List<TracklistCandidate>, DomainError>
}
