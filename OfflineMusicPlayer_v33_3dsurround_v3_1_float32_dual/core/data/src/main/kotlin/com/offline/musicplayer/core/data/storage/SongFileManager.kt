package com.offline.musicplayer.core.data.storage

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

sealed interface DeletePreparationResult {
    data object DeletedImmediately : DeletePreparationResult
    data class RequiresUserConsent(val intentSender: IntentSender) : DeletePreparationResult
    data class Failed(val reason: String) : DeletePreparationResult
}

@Singleton
class SongFileManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /**
     * Must only be invoked AFTER the user confirms deletion in the in-app confirmation dialog.
     * Strictly honors Android 10-16 Scoped Storage & MediaStore permission requirements.
     */
    fun prepareDelete(uriString: String): DeletePreparationResult {
        val uri = Uri.parse(uriString)
        return try {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                val deleted = DocumentsContract.deleteDocument(context.contentResolver, uri)
                if (deleted) DeletePreparationResult.DeletedImmediately
                else DeletePreparationResult.Failed("Permission denied or document could not be deleted.")
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val pending = MediaStore.createDeleteRequest(context.contentResolver, listOf(uri))
                DeletePreparationResult.RequiresUserConsent(pending.intentSender)
            } else {
                val rows = context.contentResolver.delete(uri, null, null)
                if (rows > 0) DeletePreparationResult.DeletedImmediately
                else DeletePreparationResult.Failed("File could not be deleted.")
            }
        } catch (se: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && se is RecoverableSecurityException) {
                DeletePreparationResult.RequiresUserConsent(se.userAction.actionIntent.intentSender)
            } else {
                DeletePreparationResult.Failed("Storage permission required to delete this file.")
            }
        } catch (e: Exception) {
            DeletePreparationResult.Failed(e.message ?: "Delete operation failed.")
        }
    }

    fun createShareIntent(uriString: String, title: String): Intent {
        val uri = Uri.parse(uriString)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Share $title")
    }
}
