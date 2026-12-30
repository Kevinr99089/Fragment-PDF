package io.github.kevinr99089.fragmentpdf

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.EditText
import androidx.core.os.OperationCanceledException
import androidx.core.view.updatePadding
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.PdfDocument
import androidx.pdf.PdfFeature
import androidx.pdf.view.PdfView
import androidx.pdf.viewer.fragment.PdfViewerFragment
import com.google.android.material.color.MaterialColors

class ReaderFragment : PdfViewerFragment() {

    interface Host {
        fun onLoadingStarted()
        fun onDocumentLoaded(pageCount: Int, isSearchable: Boolean)
        fun onFirstPageReady()
        fun onPasswordRequested()
        fun onDocumentFailed()
        fun onPasswordCancelled()
        fun onImmersiveModeRequested(immersive: Boolean)
        fun onSearchToggled()
    }

    var isPasswordProtected = false
        private set

    private var pageView: PdfView? = null
    private var searchBar: View? = null
    private var searchBarPadding = 0
    private var statusBarHeight = 0
    private var navigationBarHeight = 0
    private var isKeyboardOpen = false

    private val host: Host
        get() = requireActivity() as Host

    private val passwordPromptWatcher = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentStarted(fm: FragmentManager, f: Fragment) {
            if (f !is DialogFragment) return
            isPasswordProtected = true
            host.onPasswordRequested()
        }
    }

    fun open(uri: Uri) {
        if (uri == documentUri) return
        isPasswordProtected = false
        host.onLoadingStarted()
        documentUri = uri
    }

    fun setSystemBars(statusBarHeight: Int, navigationBarHeight: Int, isKeyboardOpen: Boolean) {
        this.statusBarHeight = statusBarHeight
        this.navigationBarHeight = navigationBarHeight
        this.isKeyboardOpen = isKeyboardOpen
        keepClearOfControls()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        pageView = null
        searchBar = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isPasswordProtected = savedInstanceState?.getBoolean(KEY_PASSWORD_PROTECTED) ?: false
        childFragmentManager.registerFragmentLifecycleCallbacks(passwordPromptWatcher, false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_PASSWORD_PROTECTED, isPasswordProtected)
    }

    @OptIn(ExperimentalPdfApi::class)
    override fun onPdfViewCreated(pdfView: PdfView) {
        pdfView.clipToPadding = false
        pdfView.verticalAlignment = PdfView.VERTICAL_ALIGNMENT_TOP
        pageView = pdfView
        searchBar = requireView().findViewById<View>(androidx.pdf.R.id.searchViewContainer).parent as View
        searchBarPadding = searchBar?.paddingBottom ?: 0
        keepClearOfControls()
        fadeSearchCursor()
        watchSearch()
        pdfView.addOnFirstContentLoadListener { if (isAdded) host.onFirstPageReady() }
    }

    @SuppressLint("RestrictedApi")
    override fun onLoadDocumentSuccess(document: PdfDocument) {
        host.onDocumentLoaded(document.pageCount, document.isFeatureSupported(PdfFeature.SEARCH))
    }

    override fun onLoadDocumentError(error: Throwable) {
        if (error is OperationCanceledException) host.onPasswordCancelled() else host.onDocumentFailed()
    }

    override fun onRequestImmersiveMode(enterImmersive: Boolean) {
        host.onImmersiveModeRequested(enterImmersive)
    }

    private fun watchSearch() {
        var wasSearching = isTextSearchActive
        requireView().viewTreeObserver.addOnGlobalLayoutListener {
            if (view == null || isTextSearchActive == wasSearching) return@addOnGlobalLayoutListener
            wasSearching = isTextSearchActive
            host.onSearchToggled()
        }
    }

    private fun fadeSearchCursor() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val field = requireView().findViewById<EditText>(androidx.pdf.R.id.searchQueryBox)
        field.textCursorDrawable = FadingCursor(
            field = field,
            color = MaterialColors.getColor(field, androidx.appcompat.R.attr.colorPrimary),
            thickness = resources.getDimensionPixelSize(R.dimen.cursor_thickness),
        )
    }

    private fun keepClearOfControls() {
        pageView?.updatePadding(
            top = statusBarHeight + resources.getDimensionPixelSize(R.dimen.top_bar_height),
            bottom = navigationBarHeight,
        )
        searchBar?.updatePadding(bottom = searchBarPadding + if (isKeyboardOpen) 0 else navigationBarHeight)
    }

    private companion object {
        const val KEY_PASSWORD_PROTECTED = "passwordProtected"
    }
}
