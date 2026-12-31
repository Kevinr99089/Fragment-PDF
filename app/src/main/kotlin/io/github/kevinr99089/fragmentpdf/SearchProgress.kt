@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package io.github.kevinr99089.fragmentpdf

import android.annotation.SuppressLint
import androidx.pdf.viewer.fragment.PdfDocumentViewModel
import androidx.pdf.viewer.fragment.model.SearchViewUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Whether pages remain to be searched for the current query. */
@get:SuppressLint("RestrictedApi")
val PdfDocumentViewModel.isSearching: Flow<Boolean>
    get() = searchViewUiState.map { it is SearchViewUiState.Active && it.isSearching }.distinctUntilChanged()
