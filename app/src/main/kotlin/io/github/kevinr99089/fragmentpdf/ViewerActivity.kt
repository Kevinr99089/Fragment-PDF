package io.github.kevinr99089.fragmentpdf

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.print.PrintManager
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.marginBottom
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import com.google.android.material.snackbar.Snackbar
import io.github.kevinr99089.fragmentpdf.databinding.ActivityViewerBinding
import io.github.kevinr99089.fragmentpdf.pages.PreloadingDocument
import io.github.kevinr99089.fragmentpdf.watermark.WatermarkSheet
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ViewerActivity : AppCompatActivity(), ReaderFragment.Host, WatermarkSheet.Host {

    private val viewModel: ViewerViewModel by viewModels()
    private lateinit var binding: ActivityViewerBinding
    private var pageCount = 0
    private var isImmersive = false
    private var isHandleDragged = false
    private var isImmersiveRequested = false
    private var systemBars = Insets.NONE
    private var keyboardHeight = 0
    private var loadingTimeout: Job? = null

    private val glassSurfaces: List<GlassLayout>
        get() = listOf(
            binding.topBar,
            binding.navigationBar,
            binding.toolbarGlass,
            binding.searchGlass,
            binding.searchBar,
            binding.pageHandleGlass,
        )

    private val reader: ReaderFragment by lazy { binding.reader.getFragment() }

    @VisibleForTesting
    val keyboardFollower: KeyboardFollower by lazy { KeyboardFollower(binding.root, ::liftSearchBar) }

    private val saveCopy = registerForActivityResult(CreateDocument(PDF_MIME_TYPE)) { destination ->
        val source = intent.data
        if (source != null && destination != null) viewModel.saveCopy(source, destination)
    }

    private val closeSearchOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            isEnabled = false
            if (reader.isTextSearchActive) {
                reader.isTextSearchActive = false
            } else {
                onBackPressedDispatcher.onBackPressed()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val systemBars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(systemBars, systemBars)
        super.onCreate(savedInstanceState)
        binding = ActivityViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        glassSurfaces.forEach { it.source = binding.glassSource }
        keepContentClearOfSystemBars()
        binding.loadingIndicator.useStillShapeWithoutAnimations()
        connectActions()
        onBackPressedDispatcher.addCallback(this, closeSearchOnBack)
        showDocumentActions(search = false, print = false)
        observeViewModel()
        openDocument(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openDocument(intent)
    }

    override val searchBar: ViewGroup
        get() = binding.searchBar

    override val pageHandle: View
        get() = binding.pageHandle

    override val isLoading: Boolean
        get() = binding.loading.isVisible

    override val openDocument: PreloadingDocument?
        get() = reader.openDocument

    override val currentPage: Int
        get() = reader.currentPage

    override fun onLoadingStarted() = showLoading()

    override fun onDocumentLoaded(pageCount: Int, isSearchable: Boolean) {
        this.pageCount = pageCount
        showDocumentActions(search = isSearchable, print = true)
        showLoading()
        loadingTimeout = lifecycleScope.launch {
            delay(FIRST_PAGE_TIMEOUT_MS)
            hideLoading()
        }
    }

    override fun onFirstPageReady() = hideLoading()

    override fun onPasswordRequested() = hideLoading()

    override fun onDocumentFailed() {
        showDocumentActions(search = false, print = false)
        isImmersiveRequested = false
        isImmersive = false
        updateBars()
        hideLoading()
    }

    override fun onPasswordCancelled() = finish()

    override fun onImmersiveModeRequested(immersive: Boolean) {
        isImmersiveRequested = immersive
        if (isHandleDragged) return
        isImmersive = immersive
        updateBars()
    }

    override fun onHandleDragged(isDragged: Boolean) {
        isHandleDragged = isDragged
        isImmersive = isDragged || isImmersiveRequested
        updateBars()
    }

    override fun onSearchToggled() = updateBars()

    private fun openDocument(intent: Intent) {
        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        viewModel.describe(uri)
        reader.open(uri)
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.document.collect(::showDocumentInfo) }
                launch { viewModel.messages.collect(::showMessage) }
                launch { viewModel.newDocuments.collect { startActivity(DocumentIntents.openHere(this@ViewerActivity, it)) } }
            }
        }
    }

    private fun connectActions() {
        binding.actionClose.setOnClickListener { finish() }
        binding.actionSearch.setOnClickListener { startSearch() }
        binding.actionWatermark.setOnClickListener { openWatermarkSheet() }
        binding.actionSaveCopy.setOnClickListener { chooseSaveLocation() }
        binding.actionShare.setOnDocumentClick { launchExternally(DocumentIntents.share(it, currentFileName())) }
        binding.actionOpenWith.setOnDocumentClick {
            launchExternally(DocumentIntents.openWith(this, it, currentFileName()))
        }
        binding.actionPrint.setOnDocumentClick(::print)
    }

    private fun View.setOnDocumentClick(action: (Uri) -> Unit) = setOnClickListener { intent.data?.let(action) }

    private fun startSearch() {
        reader.isTextSearchActive = true
        updateBars()
        closeSearchOnBack.isEnabled = true
    }

    private fun openWatermarkSheet() {
        if (supportFragmentManager.findFragmentByTag(WatermarkSheet.TAG) != null) return
        WatermarkSheet().show(supportFragmentManager, WatermarkSheet.TAG)
    }

    private fun launchExternally(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            showMessage(R.string.error_no_app)
        } catch (_: SecurityException) {
            showMessage(R.string.error_share)
        }
    }

    private fun chooseSaveLocation() {
        try {
            saveCopy.launch(currentFileName())
        } catch (_: ActivityNotFoundException) {
            showMessage(R.string.error_no_app)
        }
    }

    private fun print(uri: Uri) {
        if (reader.isPasswordProtected) {
            showMessage(R.string.error_print_protected)
            return
        }
        val adapter = PdfPrintAdapter(contentResolver, uri, currentFileName(), pageCount)
        getSystemService(PrintManager::class.java).print(currentFileName(), adapter, null)
    }

    private fun currentFileName(): String = viewModel.document.value?.name ?: DEFAULT_FILE_NAME

    private fun showDocumentInfo(document: DocumentInfo?) {
        binding.fileName.text = document?.name
        binding.fileSize.text = document?.size?.let { Formatter.formatShortFileSize(this, it) }
        binding.fileSize.isVisible = document?.size != null
        document?.name?.let { setTaskDescription(taskDescription(it)) }
    }

    private fun taskDescription(label: String): ActivityManager.TaskDescription =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityManager.TaskDescription.Builder().setLabel(label).build()
        } else {
            @Suppress("DEPRECATION")
            ActivityManager.TaskDescription(label)
        }

    override fun showMessage(@StringRes message: Int) {
        Snackbar.make(binding.content, message, Snackbar.LENGTH_LONG)
            .setAnchorView(binding.actions.takeIf { it.translationY == 0f })
            .setBackgroundTint(MaterialColors.getColor(binding.root, MaterialR.attr.colorSurfaceContainerHigh))
            .setTextColor(MaterialColors.getColor(binding.root, MaterialR.attr.colorOnSurface))
            .show()
    }

    private fun showDocumentActions(search: Boolean, print: Boolean) {
        binding.searchGlass.isVisible = search
        binding.actionPrint.isVisible = print
        binding.actionWatermark.isVisible = print
    }

    private fun showLoading() {
        loadingTimeout?.cancel()
        binding.loading.animate().cancel()
        binding.loading.alpha = 1f
        binding.loading.isVisible = true
    }

    private fun hideLoading() {
        loadingTimeout?.cancel()
        binding.loading.animate()
            .alpha(0f)
            .setDuration(FADE_MS)
            .withEndAction { binding.loading.isVisible = false }
    }

    private fun updateBars() {
        placeBars()
        showSearchBar()
        val isSearching = reader.isTextSearchActive
        showSystemBar(WindowInsetsCompat.Type.statusBars(), visible = !isImmersive && !isSearching)
        showSystemBar(WindowInsetsCompat.Type.navigationBars(), visible = !isImmersive || isSearching)
    }

    private fun placeBars() {
        val isSearching = reader.isTextSearchActive
        val hideControls = isImmersive || isSearching
        val hideNavigation = isImmersive && !isSearching
        slide(binding.topBar, if (hideControls) -binding.topBar.height else 0)
        slide(binding.actions, if (hideControls) binding.actions.height + binding.actions.marginBottom else 0)
        slide(binding.navigationBar, if (hideNavigation) binding.navigationBar.height else 0)
        placeHandle(hideControls)
    }

    private fun placeHandle(isReading: Boolean) {
        val screen = binding.content.height
        val reach = resources.getDimensionPixelSize(R.dimen.page_handle_reach)
        val searchBar = binding.searchBar
        val bottom = if (searchBar.isVisible) spaceBelowPages() else minOf(systemBars.bottom, reach)
        val whileReading = minOf(systemBars.top, reach)..screen - bottom
        val betweenBars = spaceAbovePages()..screen - systemBars.bottom - binding.actions.height
        reader.setHandleRoom(if (isReading) whileReading else betweenBars, whileReading)
    }

    private fun showSystemBar(type: Int, visible: Boolean) {
        with(WindowCompat.getInsetsController(window, window.decorView)) {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (visible) show(type) else hide(type)
        }
    }

    private fun slide(view: View, translation: Int) {
        if (translation == 0) view.isInvisible = false
        view.animate()
            .translationY(translation.toFloat())
            .setDuration(CONTROLS_ANIMATION_MS)
            .setInterpolator(CONTROLS_INTERPOLATOR)
            .setUpdateListener { glassSurfaces.forEach(View::invalidate) }
            .withEndAction { view.isInvisible = translation != 0 }
    }

    private fun showSearchBar() {
        val isSearching = reader.isTextSearchActive
        if (binding.searchBar.isVisible == isSearching) return
        binding.searchBar.isVisible = isSearching
        binding.searchBar.alpha = 0f
        binding.searchBar.animate().alpha(1f).setDuration(FADE_MS)
        reserveSpaceForPages()
    }

    private fun liftSearchBar(keyboardHeight: Int) {
        binding.searchBar.translationY = minOf(systemBars.bottom - keyboardHeight, 0).toFloat()
        binding.searchBar.invalidate()
    }

    private fun reserveSpaceForPages() {
        reader.keepClear(above = spaceAbovePages(), below = spaceBelowPages())
        placeHandle(isReading = isImmersive || reader.isTextSearchActive)
    }

    private fun spaceAbovePages() = systemBars.top + resources.getDimensionPixelSize(R.dimen.top_bar_height)

    private fun spaceBelowPages(): Int {
        val searchBar = binding.searchBar
        if (!searchBar.isVisible) return systemBars.bottom
        val margins = 2 * resources.getDimensionPixelSize(R.dimen.search_bar_margin)
        return maxOf(systemBars.bottom, keyboardHeight) + searchBar.height + margins
    }

    private fun keepContentClearOfSystemBars() {
        binding.searchBar.keepInsetsFromContent()
        binding.searchBar.addOnLayoutChangeListener { bar, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) bar.post(::reserveSpaceForPages)
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsetsIgnoringVisibility(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            systemBars = bars
            keyboardHeight = insets.keyboardHeight
            view.updatePadding(left = bars.left, right = bars.right)
            binding.topBar.updatePadding(top = bars.top)
            binding.navigationBar.updateLayoutParams { height = bars.bottom }
            binding.actions.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = bars.bottom }
            binding.searchBar.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = bars.bottom + resources.getDimensionPixelSize(R.dimen.search_bar_margin)
            }
            keyboardFollower.onInsetsChanged(insets)
            reserveSpaceForPages()
            view.doOnNextLayout { placeBars() }
            insets
        }
    }

    private companion object {
        const val DEFAULT_FILE_NAME = "document.pdf"
        const val FIRST_PAGE_TIMEOUT_MS = 30_000L
        const val FADE_MS = 150L
        const val CONTROLS_ANIMATION_MS = 300L
        val CONTROLS_INTERPOLATOR = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
    }
}
