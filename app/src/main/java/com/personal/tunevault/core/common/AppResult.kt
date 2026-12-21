package com.personal.tunevault.core.common

/**
 * Explicit outcome type for operations that can fail in expected ways (I/O, network, extraction, SAF).
 * Pure Kotlin with zero Android dependencies so it can be shared directly by the domain layer.
 */
sealed interface AppResult<out D, out E : DomainError> {
    data class Success<out D>(val data: D) : AppResult<D, Nothing>
    data class Failure<out E : DomainError>(val error: E) : AppResult<Nothing, E>
}

inline fun <D, E : DomainError, R> AppResult<D, E>.map(
    transform: (D) -> R
): AppResult<R, E> = when (this) {
    is AppResult.Success -> AppResult.Success(transform(data))
    is AppResult.Failure -> this
}

inline fun <D, E : DomainError, R> AppResult<D, E>.flatMap(
    transform: (D) -> AppResult<R, @UnsafeVariance E>
): AppResult<R, E> = when (this) {
    is AppResult.Success -> transform(data)
    is AppResult.Failure -> this
}

inline fun <D, E : DomainError, F : DomainError> AppResult<D, E>.mapError(
    transform: (E) -> F
): AppResult<D, F> = when (this) {
    is AppResult.Success -> this
    is AppResult.Failure -> AppResult.Failure(transform(error))
}

inline fun <D, E : DomainError> AppResult<D, E>.onSuccess(
    action: (D) -> Unit
): AppResult<D, E> {
    if (this is AppResult.Success) action(data)
    return this
}

inline fun <D, E : DomainError> AppResult<D, E>.onFailure(
    action: (E) -> Unit
): AppResult<D, E> {
    if (this is AppResult.Failure) action(error)
    return this
}

inline fun <D, E : DomainError, R> AppResult<D, E>.fold(
    onSuccess: (D) -> R,
    onFailure: (E) -> R
): R = when (this) {
    is AppResult.Success -> onSuccess(data)
    is AppResult.Failure -> onFailure(error)
}

fun <D, E : DomainError> AppResult<D, E>.getOrNull(): D? = when (this) {
    is AppResult.Success -> data
    is AppResult.Failure -> null
}

fun <D, E : DomainError> AppResult<D, E>.errorOrNull(): E? = when (this) {
    is AppResult.Success -> null
    is AppResult.Failure -> error
}
