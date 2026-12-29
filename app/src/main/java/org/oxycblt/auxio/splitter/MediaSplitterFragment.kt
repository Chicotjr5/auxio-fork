/*
 * Copyright (c) 2026 Auxio Project
 * MediaSplitterFragment.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.splitter

import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.tabs.TabLayout
import com.google.android.material.transition.MaterialSharedAxis
import dagger.hilt.android.AndroidEntryPoint
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentMediaSplitterBinding
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.showToast
import org.oxycblt.auxio.util.systemBarInsetsCompat

@AndroidEntryPoint
class MediaSplitterFragment : ViewBindingFragment<FragmentMediaSplitterBinding>() {
    private val viewModel: MediaSplitterViewModel by viewModels()
    private val musicModel: MusicViewModel by activityViewModels()
    private val args: MediaSplitterFragmentArgs by navArgs()

    private var isUpdatingUi = false
    private var autoLaunchedPicker = false
    private var previewPlayer: MediaPlayer? = null
    private var previewStopJob: Job? = null
    private var isPreviewPlaying = false
    private var exportDialog: AlertDialog? = null
    private var lastRenderedCoverBytes: ByteArray? = null
    private var lastRenderedCoverBitmap: android.graphics.Bitmap? = null

    private val pickMediaLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) {
                try {
                    requireContext()
                        .contentResolver
                        .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) {}
                stopPreview()
                viewModel.loadFromUri(requireContext(), uri)
            }
        }

    private val pickCoverLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) {
                viewModel.setCoverFromUri(requireContext(), uri)
            }
        }

    private val pickFolderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri != null) {
                try {
                    val flags =
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    requireContext().contentResolver.takePersistableUriPermission(uri, flags)
                } catch (_: Exception) {}
                viewModel.setDestinationTreeUri(uri)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterTransition = MaterialSharedAxis(MaterialSharedAxis.Z, true)
        returnTransition = MaterialSharedAxis(MaterialSharedAxis.Z, false)
        exitTransition = MaterialSharedAxis(MaterialSharedAxis.Z, true)
        reenterTransition = MaterialSharedAxis(MaterialSharedAxis.Z, false)
        autoLaunchedPicker = savedInstanceState?.getBoolean(KEY_AUTO_LAUNCHED, false) ?: false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_AUTO_LAUNCHED, autoLaunchedPicker)
    }

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentMediaSplitterBinding.inflate(inflater)

    override fun onBindingCreated(
        binding: FragmentMediaSplitterBinding,
        savedInstanceState: Bundle?,
    ) {
        super.onBindingCreated(binding, savedInstanceState)

        binding.splitterToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        val initialBottomPadding = binding.splitterBottomBar.paddingBottom
        binding.splitterBottomBar.setOnApplyWindowInsetsListener { view, insets ->
            view.updatePadding(bottom = insets.systemBarInsetsCompat.bottom + initialBottomPadding)
            insets
        }

        binding.splitterPickButton.setOnClickListener { launchMediaPicker() }
        binding.splitterDetectButton.setOnClickListener {
            stopPreview()
            viewModel.detectSegments(requireContext(), getString(R.string.lbl_split_track_prefix))
        }
        binding.splitterDetectCancel.setOnClickListener { viewModel.cancelDetection() }
        binding.splitterAddButton.setOnClickListener {
            stopPreview()
            viewModel.addTrack(getString(R.string.lbl_split_track_prefix))
        }
        binding.splitterDeleteButton.setOnClickListener {
            stopPreview()
            viewModel.removeCurrentTrack()
        }

        val pickCover = { pickCoverLauncher.launch(arrayOf("image/*")) }
        binding.splitterCoverPreview.setOnClickListener { pickCover() }
        binding.splitterCoverButton.setOnClickListener { pickCover() }
        binding.splitterFrameButton.setOnClickListener {
            viewModel.captureFrameForCurrent(requireContext()) { ok ->
                if (ok && isAdded) {
                    requireContext().showToast(R.string.lng_split_frame_captured)
                }
            }
        }
        binding.splitterApplyCoverAll.setOnClickListener {
            viewModel.applyCurrentCoverToAll()
            requireContext().showToast(R.string.lng_split_cover_applied_all)
        }
        binding.splitterApplyTagsAll.setOnClickListener {
            viewModel.applyCurrentTagsToAll()
            requireContext().showToast(R.string.lng_split_tags_applied_all)
        }

        binding.splitterPreviewButton.setOnClickListener { togglePreview() }
        binding.splitterMoreToggle.setOnClickListener {
            val expanded = !binding.splitterMoreSection.isVisible
            binding.splitterMoreSection.isVisible = expanded
            binding.splitterMoreToggle.setIconResource(
                if (expanded) R.drawable.ic_expand_less_24 else R.drawable.ic_expand_more_24,
            )
        }
        binding.splitterDestinationRow.setOnClickListener { pickFolderLauncher.launch(null) }
        binding.splitterExportButton.setOnClickListener { attemptExport() }

        binding.splitterTabs.addOnTabSelectedListener(
            object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) {
                    if (!isUpdatingUi) {
                        stopPreview()
                        viewModel.selectTab(tab.position)
                    }
                }

                override fun onTabUnselected(tab: TabLayout.Tab) {}

                override fun onTabReselected(tab: TabLayout.Tab) {}
            },
        )

        attachTextWatchers(binding)

        val songUid = args.songUid
        if (songUid != null && viewModel.source.value == null) {
            viewModel.loadFromSongUid(requireContext(), songUid)
        } else if (songUid == null && viewModel.source.value == null && !autoLaunchedPicker) {
            autoLaunchedPicker = true
            launchMediaPicker()
        }

        collectImmediately(viewModel.source, ::renderSource)
        collectImmediately(viewModel.drafts, viewModel.selectedIndex, ::renderDrafts)
        collectImmediately(viewModel.destinationTreeUri) {
            binding.splitterDestinationLabel.text = viewModel.formatDestinationLabel()
        }
        collectImmediately(viewModel.detectionState, ::renderDetectionState)
        collectImmediately(viewModel.exportState, ::renderExportState)
        collectImmediately(viewModel.sourceLoadFailed) { failed ->
            if (failed) {
                requireContext().showToast(R.string.err_split_load_failed)
                viewModel.clearSourceLoadFailed()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        stopPreview()
    }

    override fun onDestroyBinding(binding: FragmentMediaSplitterBinding) {
        super.onDestroyBinding(binding)
        stopPreview()
        lastRenderedCoverBytes = null
        lastRenderedCoverBitmap = null
        exportDialog?.dismiss()
        exportDialog = null
    }

    private fun launchMediaPicker() {
        pickMediaLauncher.launch(arrayOf("video/*", "audio/*"))
    }

    private fun attachTextWatchers(binding: FragmentMediaSplitterBinding) {
        binding.splitterTitleInput.addSimpleWatcher { text ->
            if (!isUpdatingUi) {
                viewModel.updateCurrentTitle(text)
                binding.splitterTitleLayout.error = null
            }
        }
        binding.splitterFilenameInput.addSimpleWatcher { text ->
            if (!isUpdatingUi) {
                viewModel.updateCurrentFileName(text)
                binding.splitterFilenameLayout.error = null
            }
        }
        binding.splitterStartInput.addSimpleWatcher { text ->
            if (!isUpdatingUi) {
                val parsed = SplitTimeParser.parseTimeMs(text)
                binding.splitterStartLayout.error =
                    if (parsed == null) getString(R.string.err_split_time_format) else null
                if (parsed != null) viewModel.updateCurrentStart(text)
            }
        }
        binding.splitterEndInput.addSimpleWatcher { text ->
            if (!isUpdatingUi) {
                val parsed = SplitTimeParser.parseTimeMs(text)
                binding.splitterEndLayout.error =
                    if (parsed == null) getString(R.string.err_split_time_format) else null
                if (parsed != null) viewModel.updateCurrentEnd(text)
            }
        }
        binding.splitterArtistInput.addSimpleWatcher { text ->
            if (!isUpdatingUi) viewModel.updateCurrentArtist(text)
        }
        binding.splitterAlbumInput.addSimpleWatcher { text ->
            if (!isUpdatingUi) viewModel.updateCurrentAlbum(text)
        }
    }

    private fun renderSource(source: SplitSource?) {
        val binding = binding ?: return
        binding.splitterEmptyState.isVisible = source == null
        binding.splitterContent.isVisible = source != null
        if (source == null) return

        binding.splitterSourceName.text = source.displayName
        val durationText = SplitTimeParser.formatTimeMs(source.durationMs)
        val formatLabel =
            when (source.outputFormat) {
                SplitOutputFormat.OPUS -> getString(R.string.lbl_split_fmt_opus_lossless)
                SplitOutputFormat.M4A_LOSSLESS -> getString(R.string.lbl_split_fmt_m4a_lossless)
                SplitOutputFormat.M4A_TRANSCODED -> getString(R.string.lbl_split_fmt_m4a_transcode)
            }
        binding.splitterSourceInfo.text = "$durationText · $formatLabel"
        binding.splitterFilenameLayout.suffixText = ".${source.outputFormat.extension}"
        binding.splitterFrameButton.isVisible = source.hasVideo
    }

    private fun renderDrafts(drafts: List<SplitTrackDraft>, selectedIndex: Int) {
        val binding = binding ?: return
        val source = viewModel.source.value
        if (drafts.isEmpty() || source == null) return

        val safeIdx = selectedIndex.coerceIn(0, drafts.lastIndex)
        isUpdatingUi = true
        try {
            // Sync tab count and labels without triggering selection loops.
            val tabLayout = binding.splitterTabs
            while (tabLayout.tabCount > drafts.size) {
                tabLayout.removeTabAt(tabLayout.tabCount - 1)
            }
            while (tabLayout.tabCount < drafts.size) {
                tabLayout.addTab(tabLayout.newTab(), false)
            }
            drafts.forEachIndexed { i, draft ->
                val label =
                    draft.title.trim().ifEmpty {
                        getString(R.string.lbl_split_track_prefix) + " ${i + 1}"
                    }
                tabLayout.getTabAt(i)?.text = "${i + 1}. $label"
            }
            if (tabLayout.selectedTabPosition != safeIdx) {
                tabLayout.getTabAt(safeIdx)?.select()
            }

            val current = drafts[safeIdx]
            setTextIfDifferent(binding.splitterTitleInput, current.title)
            setTextIfDifferent(binding.splitterFilenameInput, current.fileName)
            setTextIfDifferent(
                binding.splitterStartInput,
                SplitTimeParser.formatTimeMs(current.startMs),
            )
            setTextIfDifferent(
                binding.splitterEndInput,
                SplitTimeParser.formatTimeMs(current.endMs),
            )
            setTextIfDifferent(binding.splitterArtistInput, current.artist)
            setTextIfDifferent(binding.splitterAlbumInput, current.album)

            if (current.coverBytes != null) {
                if (current.coverBytes !== lastRenderedCoverBytes) {
                    lastRenderedCoverBytes = current.coverBytes
                    lastRenderedCoverBitmap =
                        BitmapFactory.decodeByteArray(
                            current.coverBytes,
                            0,
                            current.coverBytes.size,
                        )
                }
                binding.splitterCoverPreview.setImageBitmap(lastRenderedCoverBitmap)
                binding.splitterCoverPreview.setPadding(0, 0, 0, 0)
            } else {
                lastRenderedCoverBytes = null
                lastRenderedCoverBitmap = null
                binding.splitterCoverPreview.setImageResource(R.drawable.ic_image_24)
                val pad = (28 * resources.displayMetrics.density).toInt()
                binding.splitterCoverPreview.setPadding(pad, pad, pad, pad)
            }

            binding.splitterApplyCoverAll.isVisible =
                drafts.size > 1 && current.coverBytes != null
            binding.splitterApplyTagsAll.isVisible = drafts.size > 1
            binding.splitterDeleteButton.isVisible = drafts.size > 1
            binding.splitterExportButton.text =
                getString(
                    R.string.fmt_split_export_cta,
                    drafts.size,
                    source.outputFormat.extension,
                )
        } finally {
            isUpdatingUi = false
        }
    }

    private fun renderDetectionState(state: DetectionState) {
        val binding = binding ?: return
        when (state) {
            is DetectionState.Idle -> {
                binding.splitterDetectProgressRow.isVisible = false
                binding.splitterDetectButton.isEnabled = true
            }
            is DetectionState.Running -> {
                binding.splitterDetectProgressRow.isVisible = true
                binding.splitterDetectButton.isEnabled = false
                binding.splitterDetectProgress.setProgressCompat(state.progress, true)
                binding.splitterDetectStatus.text = "${state.progress}%"
            }
            is DetectionState.Done -> {
                binding.splitterDetectProgressRow.isVisible = false
                binding.splitterDetectButton.isEnabled = true
                val msg =
                    if (state.usedChapters) {
                        getString(R.string.fmt_split_detected_chapters, state.foundCount)
                    } else {
                        getString(R.string.fmt_split_detected_silence, state.foundCount)
                    }
                showDetectionMessage(msg)
                viewModel.consumeDetectionState()
            }
            is DetectionState.NoSplitsFound -> {
                binding.splitterDetectProgressRow.isVisible = false
                binding.splitterDetectButton.isEnabled = true
                showDetectionMessage(getString(R.string.lng_split_no_silence_found))
                viewModel.consumeDetectionState()
            }
        }
    }

    private fun showDetectionMessage(message: String) {
        val binding = binding ?: return
        Snackbar.make(binding.root, message, 4000)
            .setAnchorView(binding.splitterBottomBar)
            .show()
    }

    private fun renderExportState(state: ExportState) {
        when (state) {
            is ExportState.Idle -> {
                exportDialog?.dismiss()
                exportDialog = null
            }
            is ExportState.Running -> {
                val message =
                    getString(
                        R.string.fmt_split_exporting,
                        state.current,
                        state.total,
                        state.title,
                    )
                val existing = exportDialog
                if (existing != null && existing.isShowing) {
                    existing.setMessage(message)
                } else {
                    exportDialog =
                        MaterialAlertDialogBuilder(requireContext())
                            .setTitle(R.string.lbl_split_exporting_title)
                            .setMessage(message)
                            .setCancelable(false)
                            .show()
                }
            }
            is ExportState.Done -> {
                exportDialog?.dismiss()
                exportDialog = null
                val r = state.result
                if (r.exportedCount > 0) {
                    musicModel.rescan()
                    val msg =
                        if (r.failedCount > 0) {
                            getString(R.string.fmt_split_export_partial, r.exportedCount, r.failedCount)
                        } else if (r.usedFallbackM4a) {
                            getString(R.string.fmt_split_export_done_fallback, r.exportedCount)
                        } else {
                            getString(R.string.fmt_split_export_done, r.exportedCount)
                        }
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    viewModel.consumeExportState()
                    findNavController().navigateUp()
                } else {
                    requireContext().showToast(R.string.err_split_export_failed)
                    viewModel.consumeExportState()
                }
            }
        }
    }

    private fun attemptExport() {
        stopPreview()
        val errors = viewModel.validate()
        if (errors.isNotEmpty()) {
            val firstEntry = errors.entries.first()
            val drafts = viewModel.drafts.value
            val badIdx = drafts.indexOfFirst { it.id == firstEntry.key }
            if (badIdx >= 0) viewModel.selectTab(badIdx)
            val errRes =
                when (firstEntry.value) {
                    ValidationError.INVALID_RANGE -> R.string.err_split_invalid_range
                    ValidationError.EXCEEDS_DURATION -> R.string.err_split_exceeds_duration
                    ValidationError.EMPTY_TITLE -> R.string.err_split_empty_title
                    ValidationError.EMPTY_FILENAME -> R.string.err_split_empty_filename
                    ValidationError.DUPLICATE_FILENAME -> R.string.err_split_duplicate_filename
                }
            requireContext().showToast(errRes)
            return
        }
        viewModel.startExport(requireContext())
    }

    private fun togglePreview() {
        if (isPreviewPlaying || previewPlayer != null) {
            stopPreview()
            return
        }
        val source = viewModel.source.value ?: return
        val draft = viewModel.drafts.value.getOrNull(viewModel.selectedIndex.value) ?: return
        val durationToPlayMs = (draft.endMs - draft.startMs).coerceAtLeast(250L)
        try {
            val player =
                MediaPlayer().apply {
                    setDataSource(requireContext(), source.uri)
                    setOnPreparedListener { mp ->
                        mp.seekTo(draft.startMs.toInt().coerceAtLeast(0))
                        mp.start()
                        isPreviewPlaying = true
                        binding?.splitterPreviewButton?.setIconResource(R.drawable.ic_pause_24)
                        previewStopJob?.cancel()
                        previewStopJob =
                            viewLifecycleOwner.lifecycleScope.launch {
                                delay(durationToPlayMs)
                                stopPreview()
                            }
                    }
                    setOnCompletionListener { stopPreview() }
                    setOnErrorListener { _, _, _ ->
                        stopPreview()
                        true
                    }
                    prepareAsync()
                }
            previewPlayer = player
        } catch (_: Exception) {
            stopPreview()
        }
    }

    private fun stopPreview() {
        previewStopJob?.cancel()
        previewStopJob = null
        isPreviewPlaying = false
        try {
            previewPlayer?.stop()
        } catch (_: Exception) {}
        try {
            previewPlayer?.release()
        } catch (_: Exception) {}
        previewPlayer = null
        binding?.splitterPreviewButton?.setIconResource(R.drawable.ic_play_24)
    }

    private fun setTextIfDifferent(editText: android.widget.EditText, value: String) {
        if (!editText.hasFocus() && editText.text?.toString() != value) {
            editText.setText(value)
        }
    }

    private fun android.widget.EditText.addSimpleWatcher(onChanged: (String) -> Unit) {
        addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) {}

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

                override fun afterTextChanged(s: Editable?) {
                    onChanged(s?.toString().orEmpty())
                }
            },
        )
    }

    companion object {
        private const val KEY_AUTO_LAUNCHED = "auto_launched_picker"
    }
}
