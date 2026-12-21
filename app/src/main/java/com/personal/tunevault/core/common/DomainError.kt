package com.personal.tunevault.core.common

/**
 * Pure Kotlin error hierarchy for expected failures across domain, data, playback, and workers.
 */
sealed interface DomainError {
    val message: String

    data class Network(
        override val message: String,
        val httpCode: Int? = null,
        val cause: Throwable? = null
    ) : DomainError

    data class Storage(
        override val message: String,
        val cause: Throwable? = null
    ) : DomainError

    data class PermissionDenied(
        override val message: String
    ) : DomainError

    data class Extraction(
        override val message: String,
        val cause: Throwable? = null
    ) : DomainError

    data class MediaProcessing(
        override val message: String,
        val exitCode: Int? = null,
        val cause: Throwable? = null
    ) : DomainError

    data class InvalidInput(
        override val message: String
    ) : DomainError

    data class NotFound(
        override val message: String
    ) : DomainError

    data class Unexpected(
        override val message: String,
        val cause: Throwable? = null
    ) : DomainError
}
