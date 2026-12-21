package com.personal.tunevault.data.local.db.mapper

import com.personal.tunevault.domain.model.SliceSegment
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Singleton
class SliceSegmentsSerializer @Inject constructor(
    private val json: Json
) {
    constructor() : this(defaultJson)
    fun encode(segments: List<SliceSegment>): String {
        val dtos = segments.map { segment ->
            SliceSegmentDto(
                id = segment.id,
                trackNumber = segment.trackNumber,
                title = segment.title,
                startMs = segment.startMs,
                endMs = segment.endMs
            )
        }
        return json.encodeToString(ListSerializer(SliceSegmentDto.serializer()), dtos)
    }

    fun decode(rawJson: String): List<SliceSegment> {
        if (rawJson.isBlank()) return emptyList()
        val dtos = json.decodeFromString(ListSerializer(SliceSegmentDto.serializer()), rawJson)
        return dtos.map { dto ->
            SliceSegment(
                id = dto.id,
                trackNumber = dto.trackNumber,
                title = dto.title,
                startMs = dto.startMs,
                endMs = dto.endMs
            )
        }
    }

    @Serializable
    private data class SliceSegmentDto(
        val id: String,
        val trackNumber: Int,
        val title: String,
        val startMs: Long,
        val endMs: Long
    )

    companion object {
        val defaultJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
