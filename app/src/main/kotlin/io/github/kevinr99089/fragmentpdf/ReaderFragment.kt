package io.github.kevinr99089.fragmentpdf

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SparseArray
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout.LayoutParams
import android.widget.TextView
import androidx.core.os.OperationCanceledException
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.PdfDocument
import androidx.pdf.PdfFeature
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.view.PdfView
import androidx.pdf.viewer.fragment.PdfDocumentViewModel
import androidx.pdf.viewer.fragment.PdfViewerFragment
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import com.google.android.material.loadingindicator.LoadingIndicator
import io.github.kevinr99089.fragmentpdf.pages.PageSharpener
import io.github.kevinr99089.fragmentpdf.pages.PreloadingDocument
import io.github.kevinr99089.fragmentpdf.pages.PreloadingLoader
import io.github.kevinr99089.fragmentpdf.selection.SmoothSelectionLoader
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@SuppressLint("RestrictedApi")
class ReaderFragment : PdfViewerFragment() {

    interface Host : PageHandle.Host {
        val searchBar: ViewGroup
        val pageHandle: View
        fun onLoadingStarted()
        fun onDocumentLoaded(pageCount: Int, isSearchable: Boolean)
        fun onFirstPageReady()
        fun onPasswordRequested()
        fun onDocumentFailed()
        fun onPasswordCancelled()
        fun onImmersiveModeRequested(immersive: Boolean)
        fun onSearchToggled()
    }

    override val documentViewModel: PdfDocumentViewModel by viewModels {
        viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY])
                val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
                val loader = SmoothSelectionLoader(application, SandboxedPdfLoader(application, worker))
                PdfDocumentViewModel(createSavedStateHandle(), PreloadingLoader(loader))
            }
        }
    }

    var isPasswordProtected = false
        private set

    val openDocument: PreloadingDocument?
        get() = pageView?.pdfDocument as? PreloadingDocument

    val currentPage: Int
        get() {
            val view = pageView ?: return 0
            val middle = PointF(view.width / 2f, view.height / 2f)
            return view.viewToPdfPoint(middle)?.pageNum ?: view.firstVisiblePage
        }

    private var pageView: PdfView? = null
    private var centering: ShortDocumentCentering? = null
    private var pageHandle: PageHandle? = null
    private var measuredDocument: PdfDocument? = null
    private var spaceAbove = 0
    private var spaceBelow = 0
    private var handleRoom = 0..0
    private var handleRoomWhileReading = 0..0

    private val host: Host
        get() = requireActivity() as Host

    private val passwordPromptWatcher = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentStarted(fm: FragmentManager, f: Fragment) {
            if (f !is DialogFragment) return
            isPasswordProtected = true
            host.onPasswordRequested()
        }
    }

    private val viewportWatcher = object : PdfView.OnViewportChangedListener {
        override fun onViewportChanged(
            firstVisiblePage: Int,
            visiblePagesCount: Int,
            pageLocations: SparseArray<RectF>,
            zoomLevel: Float,
        ) {
            val document = pageView?.pdfDocument ?: return
            (document as? PreloadingDocument)?.setZoom(zoomLevel)
            if (firstVisiblePage + visiblePagesCount == document.pageCount) centerWhenShort(document)
        }
    }

    fun open(uri: Uri) {
        if (uri == documentUri) return
        isPasswordProtected = false
        host.onLoadingStarted()
        centering?.clear()
        documentUri = uri
    }

    fun keepClear(above: Int, below: Int) {
        spaceAbove = above
        spaceBelow = below
        reserveSpace()
    }

    fun setHandleRoom(current: IntRange, whileReading: IntRange) {
        handleRoom = current
        handleRoomWhileReading = whileReading
        pageHandle?.setRoom(current, whileReading)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        pageView = null
        centering = null
        pageHandle = null
        measuredDocument = null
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
        centering = ShortDocumentCentering(pdfView).also(pdfView.viewTreeObserver::addOnPreDrawListener)
        pageHandle = PageHandle(pdfView, host.pageHandle, host).also(pdfView.viewTreeObserver::addOnPreDrawListener)
        PageSharpener(pdfView).let {
            pdfView.viewTreeObserver.addOnPreDrawListener(it)
            pdfView.addOnGestureStateChangedListener(it)
        }
        setHandleRoom(handleRoom, handleRoomWhileReading)
        pageView = pdfView
        reserveSpace()
        fadeSearchCursor()
        showSearchProgress()
        moveSearchBar()
        watchSearch()
        pdfView.addOnViewportChangedListener(viewportWatcher)
        pdfView.addOnFirstContentLoadListener { if (isAdded) host.onFirstPageReady() }
    }

    override fun onLoadDocumentSuccess(document: PdfDocument) {
        host.onDocumentLoaded(document.pageCount, document.isFeatureSupported(PdfFeature.SEARCH))
    }

    private fun centerWhenShort(document: PdfDocument) {
        if (document === measuredDocument) return
        measuredDocument = document
        val lastPage = document.pageCount - 1
        viewLifecycleOwner.lifecycleScope.launch {
            val height = runCatching { document.getPageInfo(lastPage).height }.getOrNull() ?: return@launch
            centering?.setLastPage(lastPage, height)
        }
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

    /** Takes the search bar out of the page, so that the page can be seen blurred behind it. */
    private fun moveSearchBar() {
        val bar = pdfSearchView
        (bar.parent as ViewGroup).removeView(bar)
        bar.getChildAt(0).run {
            background = null
            setPadding(0, 0, 0, 0)
        }
        bar.findViewById<View>(androidx.pdf.R.id.searchViewContainer).backgroundTintList =
            requireContext().getColorStateList(R.color.glass_field)
        val icons = mapOf(
            bar.findPrevButton to R.drawable.ic_previous,
            bar.findNextButton to R.drawable.ic_next,
            bar.closeButton to R.drawable.ic_close,
        )
        for ((button, icon) in icons) {
            button.setImageResource(icon)
            button.setBackgroundResource(R.drawable.search_button)
            button.imageTintList = ColorStateList.valueOf(MaterialColors.getColor(button, MaterialR.attr.colorOnSurface))
        }
        host.searchBar.addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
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

    private fun showSearchProgress() {
        val field = requireView().findViewById<ViewGroup>(androidx.pdf.R.id.searchViewContainer)
        layoutInflater.inflate(R.layout.search_progress, field)
        val progress = field.findViewById<LoadingIndicator>(R.id.search_progress)
        progress.useStillShapeWithoutAnimations()
        val count = field.findViewById<TextView>(androidx.pdf.R.id.matchStatusTextView)
        count.doAfterTextChanged { text ->
            if (text != null && text.endsWith(ELLIPSIS)) count.text = text.removeSuffix(ELLIPSIS)
        }
        val queryBox = field.findViewById<EditText>(androidx.pdf.R.id.searchQueryBox)
        val query = MutableStateFlow(queryBox.text.toString())
        queryBox.doAfterTextChanged { query.value = it.toString() }
        viewLifecycleOwner.lifecycleScope.launch {
            documentViewModel.isSearching(query).collect { progress.isVisible = it }
        }
    }

    private fun reserveSpace() {
        pageView?.updatePadding(top = spaceAbove, bottom = spaceBelow)
    }

    private companion object {
        const val KEY_PASSWORD_PROTECTED = "passwordProtected"
        const val ELLIPSIS = "…"
    }
}
