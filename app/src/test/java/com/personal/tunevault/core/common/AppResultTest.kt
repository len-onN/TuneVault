package com.personal.tunevault.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppResultTest {

    @Test
    fun `map transforms success data and preserves failure`() {
        val success: AppResult<Int, DomainError> = AppResult.Success(21)
        val mappedSuccess = success.map { it * 2 }
        assertEquals(AppResult.Success(42), mappedSuccess)

        val error = DomainError.InvalidInput("URL inválida")
        val failure: AppResult<Int, DomainError> = AppResult.Failure(error)
        val mappedFailure = failure.map { it * 2 }
        assertEquals(AppResult.Failure(error), mappedFailure)
    }

    @Test
    fun `flatMap chains operations and short-circuits on failure`() {
        val result = AppResult.Success("123")
            .flatMap { raw ->
                val value = raw.toIntOrNull()
                if (value != null) AppResult.Success(value)
                else AppResult.Failure(DomainError.InvalidInput("Not a number"))
            }
            .flatMap { number ->
                AppResult.Success(number + 7)
            }

        assertEquals(130, result.getOrNull())
        assertNull(result.errorOrNull())

        val failedChain = AppResult.Success("abc")
            .flatMap<String, DomainError, Int> {
                AppResult.Failure(DomainError.InvalidInput("Not a number"))
            }
            .flatMap { number ->
                AppResult.Success(number + 7)
            }

        assertNull(failedChain.getOrNull())
        assertTrue(failedChain.errorOrNull() is DomainError.InvalidInput)
    }

    @Test
    fun `fold and mapError handle both branches`() {
        val failure = AppResult.Failure(DomainError.Network("Timeout", httpCode = 504))
        val remapped = failure.mapError { DomainError.Unexpected("Wrapped: ${it.message}") }

        val label = remapped.fold(
            onSuccess = { "ok" },
            onFailure = { it.message }
        )

        assertEquals("Wrapped: Timeout", label)
    }
}
