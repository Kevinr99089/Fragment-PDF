package io.github.kevinr99089.fragmentpdf.watermark

import android.content.ActivityNotFoundException
import android.content.DialogInterface
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import io.github.kevinr99089.fragmentpdf.KeyboardFollower
import io.github.kevinr99089.fragmentpdf.PDF_MIME_TYPE
import io.github.kevinr99089.fragmentpdf.R
import io.github.kevinr99089.fragmentpdf.ViewerViewModel
import io.github.kevinr99089.fragmentpdf.databinding.SheetWatermarkBinding
import io.github.kevinr99089.fragmentpdf.pages.PreloadingDocument
import io.github.kevinr99089.fragmentpdf.useStillShapeWithoutAnimations
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class WatermarkSheet : BottomSheetDialogFragment() {

    interface Host {
        val openDocument: PreloadingDocument?
        val currentPage: Int
        fun showMessage(message: Int)
    }

    private val viewModel: ViewerViewModel by activityViewModels()
    private var binding: SheetWatermarkBinding? = null
    private var page: Bitmap? = null

    private val host: Host
        get() = requireActivity() as Host

    private val text: String
        get() = binding?.watermarkText?.text?.toString().orEmpty().trim()

    private val chooseLocation = registerForActivityResult(CreateDocument(PDF_MIME_TYPE)) { destination ->
        val document = host.openDocument
        if (destination != null && document != null) viewModel.addWatermark(document, text, destination)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        SheetWatermarkBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = requireNotNull(binding)
        (dialog as? BottomSheetDialog)?.apply {
            window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            behavior.skipCollapsed = true
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
        }
        keepAboveKeyboard(binding.content)
        binding.progressIndicator.useStillShapeWithoutAnimations()
        binding.watermarkText.doAfterTextChanged { showPreview() }
        binding.actionSaveWatermark.setOnClickListener { chooseWhereToSave() }
        viewLifecycleOwner.lifecycleScope.launch { loadPreview() }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.watermarkProgress.collect(::showProgress) }
                launch { viewModel.watermarkFinished.collect { dismissAllowingStateLoss() } }
            }
        }
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        viewModel.cancelWatermark()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
        page = null
    }

    private fun keepAboveKeyboard(content: View) {
        val padding = content.paddingBottom
        var navigationBar = 0
        val follower = KeyboardFollower(content) { height ->
            content.updatePadding(bottom = padding + maxOf(height, navigationBar))
        }
        ViewCompat.setOnApplyWindowInsetsListener(content) { _, insets ->
            navigationBar = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            follower.onInsetsChanged(insets)
            insets
        }
    }

    private fun chooseWhereToSave() {
        val name = viewModel.document.value?.name.orEmpty().removeSuffix(".pdf")
        try {
            chooseLocation.launch(watermarkedFileName(name, text))
        } catch (_: ActivityNotFoundException) {
            host.showMessage(R.string.error_no_app)
        }
    }

    private suspend fun loadPreview() {
        val document = host.openDocument ?: return dismissAllowingStateLoss()
        val pageNumber = host.currentPage.coerceIn(0, document.pageCount - 1)
        page = try {
            val size = document.getPageInfo(pageNumber).let { Size(it.width, it.height) }
            document.drawPage(pageNumber, previewSize(size))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        showPreview()
    }

    private fun previewSize(page: Size): Size {
        val height = resources.getDimension(R.dimen.watermark_preview_height)
        val width = resources.displayMetrics.widthPixels * PREVIEW_WIDTH
        val scale = PREVIEW_QUALITY * min(height / page.height, width / page.width)
        return Size((page.width * scale).roundToInt().coerceAtLeast(1), (page.height * scale).roundToInt().coerceAtLeast(1))
    }

    private fun showPreview() {
        val binding = binding ?: return
        binding.actionSaveWatermark.isEnabled = text.isNotEmpty() && page != null
        val image = page?.copy(Bitmap.Config.ARGB_8888, true) ?: return
        Watermark(text).draw(Canvas(image), image.width, image.height)
        binding.preview.setImageBitmap(image)
    }

    private fun showProgress(progress: WatermarkProgress?) {
        val binding = binding ?: return
        val isWorking = progress != null
        binding.actionSaveWatermark.isInvisible = isWorking
        binding.progress.isVisible = isWorking
        binding.watermarkField.isEnabled = !isWorking
        if (progress != null) binding.progressCount.text = getString(R.string.watermark_progress, progress.done, progress.total)
    }

    companion object {
        const val TAG = "watermark"
        private const val PREVIEW_WIDTH = 0.8f
        private const val PREVIEW_QUALITY = 2f
        private const val MAX_LABEL_LENGTH = 40
        private val FORBIDDEN = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

        fun watermarkedFileName(name: String, text: String): String {
            val label = text.replace(FORBIDDEN, " ").trim().take(MAX_LABEL_LENGTH).trim()
            return listOf(name, label).filter(String::isNotEmpty).joinToString(" - ") + ".pdf"
        }
    }
}
