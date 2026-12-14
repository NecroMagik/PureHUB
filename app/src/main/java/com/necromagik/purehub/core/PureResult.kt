package com.necromagik.purehub.core

enum class PureErrorCode { UNAVAILABLE, PERMISSION_DENIED, TIMEOUT, INVALID_INPUT, IO, INTERNAL }

data class PureError(val code: PureErrorCode, val message: String)

sealed interface PureResult<out T> {
    data class Success<T>(val value: T) : PureResult<T>
    data class Failure(val error: PureError) : PureResult<Nothing>

    fun <R> map(transform: (T) -> R): PureResult<R> = when (this) {
        is Success -> Success(transform(value))
        is Failure -> this
    }
}

sealed interface OperationState<out T> {
    data object Idle : OperationState<Nothing>
    data object Running : OperationState<Nothing>
    data class Finished<T>(val result: PureResult<T>) : OperationState<T>
}
