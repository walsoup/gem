package com.walsoup.gemwallet.domain

import androidx.compose.runtime.Immutable
import java.time.LocalDate

/** An entry the assistant wrote down, before it has an id. */
@Immutable
data class Draft(
    val cents: Long,
    val type: String,
    val categoryId: String,
    val note: String?,
    val date: LocalDate,
)
