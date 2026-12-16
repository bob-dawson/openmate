package com.openmate.feature.session

enum class BtwError {
    FAILED,
    EMPTY,
    UNSUPPORTED,
}

data class BtwState(
    val question: String,
    val answer: String? = null,
    val loading: Boolean = true,
    val error: BtwError? = null,
)
