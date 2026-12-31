@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package io.github.kevinr99089.fragmentpdf

import android.annotation.SuppressLint
import androidx.pdf.viewer.fragment.PdfDocumentViewModel
import androidx.pdf.viewer.fragment.model.SearchViewUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

private const val SEARCH_START_TIMEOUT_MS = 2_000L

/** Whether the final number of matches for [query] is still unknown, from the first letter typed to the last page. */
@OptIn(ExperimentalCoroutinesApi::class)
@SuppressLint("RestrictedApi")
fun PdfDocumentViewModel.isSearching(query: Flow<String>): Flow<Boolean> =
    combine(query, searchViewUiState, ::Pair).transformLatest { (text, state) ->
        val results = (state as? SearchViewUiState.Active)?.takeIf { it.query == text }
        emit(text.isNotEmpty() && results?.isSearching != false)
        if (results == null) {
            delay(SEARCH_START_TIMEOUT_MS)
            emit(false)
        }
    }.distinctUntilChanged()
