/*
 * Copyright (c) 2026 Auxio Project
 * EditTagsDialog.kt is part of Auxio.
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
 
package org.oxycblt.auxio.detail

import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.DialogInterface
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.LayoutInflater
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.DialogEditTagsBinding
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.ui.ViewBindingMaterialDialogFragment
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.metadata.TagLibWriter
import org.oxycblt.musikr.tag.Name
import timber.log.Timber as L

@AndroidEntryPoint
class EditTagsDialog : ViewBindingMaterialDialogFragment<DialogEditTagsBinding>() {
    private val musicModel: MusicViewModel by activityViewModels()
    @Inject lateinit var musicRepository: MusicRepository

    private var targetSong: Song? = null
    private var pendingRetry = false

    private val writePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && pendingRetry) {
                pendingRetry = false
                saveTags(allowPermissionPrompt = false)
            } else {
                pendingRetry = false
                setButtonsEnabled(true)
                context?.showToast(R.string.err_tags_save_failed)
            }
        }

    override fun onCreateBinding(inflater: LayoutInflater) = DialogEditTagsBinding.inflate(inflater)

    override fun onConfigDialog(builder: AlertDialog.Builder) {
        builder
            .setTitle(R.string.lbl_edit_tags)
            .setPositiveButton(R.string.lbl_save, null)
            .setNegativeButton(R.string.lbl_cancel, null)
    }

    override fun onBindingCreated(binding: DialogEditTagsBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)
        pendingRetry = savedInstanceState?.getBoolean(KEY_PENDING_RETRY, false) ?: false

        val rawUid = arguments?.getString(ARG_SONG_UID)
        val uid = rawUid?.let { Music.UID.fromString(it) }
        val song = uid?.let { musicRepository.library?.findSong(it) }
        if (song == null) {
            dismiss()
            return
        }
        targetSong = song

        if (savedInstanceState == null) {
            binding.editTagTitle.setText(song.name.raw)
            binding.editTagArtist.setText(
                song.artists.mapNotNull { (it.name as? Name.Known)?.raw }.joinToString(", "),
            )
            binding.editTagAlbum.setText((song.album.name as? Name.Known)?.raw ?: "")
            binding.editTagGenre.setText(
                song.genres.mapNotNull { (it.name as? Name.Known)?.raw }.joinToString(", "),
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_PENDING_RETRY, pendingRetry)
    }

    override fun onStart() {
        super.onStart()
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            saveTags(allowPermissionPrompt = true)
        }
    }

    private fun saveTags(allowPermissionPrompt: Boolean) {
        val song = targetSong ?: return
        val binding = binding ?: return
        val title = binding.editTagTitle.text?.toString()?.trim().orEmpty()
        val artist = binding.editTagArtist.text?.toString()?.trim().orEmpty()
        val album = binding.editTagAlbum.text?.toString()?.trim().orEmpty()
        val genre = binding.editTagGenre.text?.toString()?.trim().orEmpty()
        val ctx = requireContext().applicationContext

        setButtonsEnabled(false)
        lifecycleScope.launch {
            val outcome =
                withContext(Dispatchers.IO) {
                    try {
                        val ok =
                            TagLibWriter.writeTags(
                                context = ctx,
                                uri = song.uri,
                                displayName = song.path.name,
                                title = title,
                                artist = artist,
                                album = album,
                                genre = genre,
                            )
                        if (ok) WriteOutcome.Success else WriteOutcome.Failed
                    } catch (e: SecurityException) {
                        WriteOutcome.SecurityError(e)
                    } catch (e: Exception) {
                        L.w("Failed to write tags: ${e.message}")
                        WriteOutcome.Failed
                    }
                }

            when (outcome) {
                is WriteOutcome.Success -> {
                    musicModel.rescan()
                    ctx.showToast(R.string.lng_tags_saved)
                    dismissAllowingStateLoss()
                }
                is WriteOutcome.SecurityError -> {
                    if (!allowPermissionPrompt || !launchWritePermission(song, outcome.error)) {
                        setButtonsEnabled(true)
                        ctx.showToast(R.string.err_tags_save_failed)
                    }
                }
                is WriteOutcome.Failed -> {
                    setButtonsEnabled(true)
                    ctx.showToast(R.string.err_tags_save_failed)
                }
            }
        }
    }

    private fun launchWritePermission(song: Song, error: SecurityException): Boolean {
        val ctx = context ?: return false
        val resolver = ctx.contentResolver
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val targetUri =
                    if (song.uri.authority == MediaStore.AUTHORITY) {
                        song.uri
                    } else {
                        MediaStore.getMediaUri(ctx, song.uri) ?: return false
                    }
                val pi = MediaStore.createWriteRequest(resolver, listOf(targetUri))
                pendingRetry = true
                writePermissionLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                true
            } else if (
                Build.VERSION.SDK_INT == Build.VERSION_CODES.Q &&
                    error is RecoverableSecurityException
            ) {
                pendingRetry = true
                writePermissionLauncher.launch(
                    IntentSenderRequest.Builder(error.userAction.actionIntent.intentSender).build(),
                )
                true
            } else {
                false
            }
        } catch (e: Exception) {
            L.w("Unable to launch write permission prompt: ${e.message}")
            pendingRetry = false
            false
        }
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        val alert = dialog as? AlertDialog ?: return
        alert.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = enabled
        alert.getButton(DialogInterface.BUTTON_NEGATIVE)?.isEnabled = enabled
    }

    private sealed interface WriteOutcome {
        data object Success : WriteOutcome

        data object Failed : WriteOutcome

        data class SecurityError(val error: SecurityException) : WriteOutcome
    }

    companion object {
        private const val ARG_SONG_UID = "song_uid"
        private const val KEY_PENDING_RETRY = "pending_retry"

        fun newInstance(uid: Music.UID): EditTagsDialog =
            EditTagsDialog().apply {
                arguments = Bundle().apply { putString(ARG_SONG_UID, uid.toString()) }
            }
    }
}
