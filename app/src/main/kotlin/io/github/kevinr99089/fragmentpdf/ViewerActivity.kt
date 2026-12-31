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
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsAnimationCompat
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ViewerActivity : AppCompatActivity(), ReaderFragment.Host {

    private val viewModel: ViewerViewModel by viewModels()
    private lateinit var binding: ActivityViewerBinding
    private var pageCount = 0
    private var isImmersive = false
    private var loadingTimeout: Job? = null

    private val glassSurfaces: List<GlassLayout>
        get() = listOf(binding.topBar, binding.navigationBar, binding.toolbarGlass, binding.searchGlass)

    private val reader: ReaderFragment
        get() = binding.reader.getFragment()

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
        followKeyboard()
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
        isImmersive = false
        updateBars()
        hideLoading()
    }

    override fun onPasswordCancelled() = finish()

    override fun onImmersiveModeRequested(immersive: Boolean) {
        isImmersive = immersive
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
            }
        }
    }

    private fun connectActions() {
        binding.actionClose.setOnClickListener { finish() }
        binding.actionSearch.setOnClickListener { startSearch() }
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

    private fun showMessage(@StringRes message: Int) {
        Snackbar.make(binding.content, message, Snackbar.LENGTH_LONG)
            .setAnchorView(binding.actions.takeIf { it.translationY == 0f })
            .setBackgroundTint(MaterialColors.getColor(binding.root, MaterialR.attr.colorSurfaceContainerHigh))
            .setTextColor(MaterialColors.getColor(binding.root, MaterialR.attr.colorOnSurface))
            .show()
    }

    private fun showDocumentActions(search: Boolean, print: Boolean) {
        binding.searchGlass.isVisible = search
        binding.actionPrint.isVisible = print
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

    private fun keepContentClearOfSystemBars() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsetsIgnoringVisibility(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(left = bars.left, right = bars.right)
            binding.topBar.updatePadding(top = bars.top)
            binding.navigationBar.updateLayoutParams { height = bars.bottom }
            binding.actions.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = bars.bottom }
            reader.setSystemBars(bars.top, bars.bottom, keyboard.bottom)
            view.doOnNextLayout { placeBars() }
            insets
        }
    }

    private fun followKeyboard() {
        val callback = object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            private var current: WindowInsetsAnimationCompat? = null

            override fun onPrepare(animation: WindowInsetsAnimationCompat) {
                if (animation.typeMask and WindowInsetsCompat.Type.ime() == 0) return
                current = animation
                reader.onKeyboardStarted()
            }

            override fun onProgress(
                insets: WindowInsetsCompat,
                runningAnimations: List<WindowInsetsAnimationCompat>,
            ): WindowInsetsCompat {
                if (current in runningAnimations) {
                    reader.onKeyboardMoved(insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
                }
                return insets
            }

            override fun onEnd(animation: WindowInsetsAnimationCompat) {
                if (animation != current) return
                current = null
                reader.onKeyboardStopped()
            }
        }
        ViewCompat.setWindowInsetsAnimationCallback(binding.root, callback)
    }

    private companion object {
        const val DEFAULT_FILE_NAME = "document.pdf"
        const val FIRST_PAGE_TIMEOUT_MS = 30_000L
        const val FADE_MS = 150L
        const val CONTROLS_ANIMATION_MS = 300L
        val CONTROLS_INTERPOLATOR = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
    }
}
