/*
 * Copyright (c) 2026 Auxio Project
 * WrappedManageDialog.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped.ui

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.DialogWrappedManageBinding
import org.oxycblt.auxio.ui.ViewBindingMaterialDialogFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.showToast
import org.oxycblt.auxio.wrapped.WrappedViewModel

@AndroidEntryPoint
class WrappedManageDialog : ViewBindingMaterialDialogFragment<DialogWrappedManageBinding>() {
    private val wrappedModel: WrappedViewModel by activityViewModels()

    private var exportJsonLauncher: ActivityResultLauncher<String>? = null
    private var exportCsvLauncher: ActivityResultLauncher<String>? = null
    private var importLauncher: ActivityResultLauncher<Array<String>>? = null

    override fun onCreateBinding(inflater: LayoutInflater) =
        DialogWrappedManageBinding.inflate(inflater)

    override fun onConfigDialog(builder: AlertDialog.Builder) {
        super.onConfigDialog(builder)
        builder.setTitle(R.string.lbl_wrapped_manage).setPositiveButton(R.string.lbl_ok, null)
    }

    override fun onBindingCreated(
        binding: DialogWrappedManageBinding,
        savedInstanceState: Bundle?,
    ) {
        super.onBindingCreated(binding, savedInstanceState)

        exportJsonLauncher =
            registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
                uri ->
                if (uri != null) writeExport(uri, isJson = true)
            }

        exportCsvLauncher =
            registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
                if (uri != null) writeExport(uri, isJson = false)
            }

        importLauncher =
            registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) performImport(uri)
            }

        binding.wrappedManagePauseSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (wrappedModel.trackingPaused.value != isChecked) {
                wrappedModel.setTrackingPaused(isChecked)
            }
        }

        binding.wrappedManageFoldersBtn.setOnClickListener { showFolderExclusions() }
        binding.wrappedManageGenresBtn.setOnClickListener { showGenreExclusions() }
        binding.wrappedManageExportJsonBtn.setOnClickListener {
            exportJsonLauncher?.launch("auxio_wrapped_history.json")
        }
        binding.wrappedManageExportCsvBtn.setOnClickListener {
            exportCsvLauncher?.launch("auxio_wrapped_history.csv")
        }
        binding.wrappedManageImportBtn.setOnClickListener {
            importLauncher?.launch(
                arrayOf(
                    "application/json",
                    "text/csv",
                    "text/comma-separated-values",
                    "text/plain",
                    "*/*",
                ),
            )
        }
        binding.wrappedManageClearBtn.setOnClickListener { confirmClearHistory() }

        collectImmediately(wrappedModel.trackingPaused) { paused ->
            val switch = requireBinding().wrappedManagePauseSwitch
            if (switch.isChecked != paused) {
                switch.isChecked = paused
            }
        }
        collectImmediately(wrappedModel.excludedFolders) { folders ->
            requireBinding().wrappedManageFoldersBtn.text =
                if (folders.isEmpty()) {
                    getString(R.string.lbl_wrapped_excluded_folders)
                } else {
                    getString(R.string.fmt_wrapped_excluded_folders_count, folders.size)
                }
        }
        collectImmediately(wrappedModel.excludedGenres) { genres ->
            requireBinding().wrappedManageGenresBtn.text =
                if (genres.isEmpty()) {
                    getString(R.string.lbl_wrapped_excluded_genres)
                } else {
                    getString(R.string.fmt_wrapped_excluded_genres_count, genres.size)
                }
        }
    }

    override fun onDestroyBinding(binding: DialogWrappedManageBinding) {
        super.onDestroyBinding(binding)
        exportJsonLauncher = null
        exportCsvLauncher = null
        importLauncher = null
    }

    private fun showFolderExclusions() {
        val ctx = requireContext()
        val folders = wrappedModel.availableFolders()
        if (folders.isEmpty()) {
            ctx.showToast(R.string.lng_wrapped_no_folders)
            return
        }
        val current = wrappedModel.excludedFolders.value.toMutableSet()
        val checked = BooleanArray(folders.size) { folders[it] in current }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.lbl_wrapped_excluded_folders)
            .setMultiChoiceItems(folders.toTypedArray(), checked) { _, which, isChecked ->
                if (isChecked) current += folders[which] else current -= folders[which]
            }
            .setPositiveButton(R.string.lbl_ok) { _, _ -> wrappedModel.setExcludedFolders(current) }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun showGenreExclusions() {
        val ctx = requireContext()
        val genres = wrappedModel.availableGenres()
        if (genres.isEmpty()) {
            ctx.showToast(R.string.lng_wrapped_no_genres)
            return
        }
        val current = wrappedModel.excludedGenres.value.toMutableSet()
        val checked = BooleanArray(genres.size) { genres[it].lowercase() in current }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.lbl_wrapped_excluded_genres)
            .setMultiChoiceItems(genres.toTypedArray(), checked) { _, which, isChecked ->
                val key = genres[which].lowercase()
                if (isChecked) current += key else current -= key
            }
            .setPositiveButton(R.string.lbl_ok) { _, _ -> wrappedModel.setExcludedGenres(current) }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun confirmClearHistory() {
        val ctx = requireContext()
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.lbl_wrapped_clear_history)
            .setMessage(R.string.lng_wrapped_clear_confirm)
            .setPositiveButton(R.string.lbl_delete) { _, _ ->
                wrappedModel.clearAllHistory()
                ctx.showToast(R.string.lng_wrapped_cleared)
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun writeExport(uri: Uri, isJson: Boolean) {
        val ctx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val ok =
                try {
                    val content =
                        if (isJson) {
                            wrappedModel.buildExportJson()
                        } else {
                            wrappedModel.buildExportCsv()
                        }
                    withContext(Dispatchers.IO) {
                        ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                            it.write(content)
                        } != null
                    }
                } catch (_: Exception) {
                    false
                }
            ctx.showToast(if (ok) R.string.lng_wrapped_exported else R.string.err_wrapped_export)
        }
    }

    private fun performImport(uri: Uri) {
        val ctx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val result =
                try {
                    val rawText =
                        withContext(Dispatchers.IO) {
                            ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                                it.readText()
                            }
                        }
                    if (rawText == null) {
                        ctx.showToast(R.string.err_wrapped_import)
                        return@launch
                    }
                    wrappedModel.importHistory(rawText)
                } catch (_: Exception) {
                    ctx.showToast(R.string.err_wrapped_import)
                    return@launch
                }

            val msg =
                if (result.importedFavorites > 0) {
                    ctx.getString(
                        R.string.fmt_wrapped_imported_with_favorites,
                        result.imported,
                        result.skippedDuplicates,
                        result.matchedInLibrary,
                        result.importedFavorites,
                    )
                } else {
                    ctx.getString(
                        R.string.fmt_wrapped_imported,
                        result.imported,
                        result.skippedDuplicates,
                        result.matchedInLibrary,
                    )
                }
            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
