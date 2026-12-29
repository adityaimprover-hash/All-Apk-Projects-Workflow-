package com.offline.musicplayer.core.data.storage

import android.app.RecoverableSecurityException
import android.content.ClipData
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

data class BatchDeletePreparationResult(
    val deletedImmediatelyIds: List<Long>,
    val pendingConsentIds: List<Long>,
    val consentIntentSender: IntentSender?,
    val failedCount: Int,
    val failureMessage: String?
)

data class BatchSharePreparationResult(
    val intent: Intent?,
    val sharedCount: Int,
    val skippedCount: Int
)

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

    /**
     * Prepares deletion for multiple selected songs safely across both MediaStore and SAF URIs.
     * Handles permission denials and unavailable files per-entry without failing the entire batch.
     */
    fun prepareBatchDelete(entries: List<Pair<Long, String>>): BatchDeletePreparationResult {
        if (entries.isEmpty()) {
            return BatchDeletePreparationResult(
                deletedImmediatelyIds = emptyList(),
                pendingConsentIds = emptyList(),
                consentIntentSender = null,
                failedCount = 0,
                failureMessage = null
            )
        }

        val deletedImmediatelyIds = mutableListOf<Long>()
        val mediaStorePairs = mutableListOf<Pair<Long, Uri>>()
        var failedCount = 0
        var lastFailure: String? = null

        for ((songId, uriString) in entries.distinctBy { it.first }) {
            if (uriString.isBlank()) {
                failedCount++
                lastFailure = "One or more selected files are unavailable."
                continue
            }
            val uri = try {
                Uri.parse(uriString)
            } catch (_: Exception) {
                failedCount++
                lastFailure = "One or more selected files have an invalid URI."
                continue
            }

            if (DocumentsContract.isDocumentUri(context, uri)) {
                try {
                    val deleted = DocumentsContract.deleteDocument(context.contentResolver, uri)
                    if (deleted) {
                        deletedImmediatelyIds.add(songId)
                    } else {
                        failedCount++
                        lastFailure = "Permission denied or file unavailable for one or more SAF documents."
                    }
                } catch (se: SecurityException) {
                    failedCount++
                    lastFailure = "Storage permission required to delete selected folder files."
                } catch (e: Exception) {
                    failedCount++
                    lastFailure = e.message ?: "Could not delete selected file."
                }
            } else {
                mediaStorePairs.add(songId to uri)
            }
        }

        if (mediaStorePairs.isEmpty()) {
            return BatchDeletePreparationResult(
                deletedImmediatelyIds = deletedImmediatelyIds,
                pendingConsentIds = emptyList(),
                consentIntentSender = null,
                failedCount = failedCount,
                failureMessage = lastFailure
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val validPairs = mediaStorePairs.filter { (_, uri) -> isUriAccessible(uri) }
            val missingCount = mediaStorePairs.size - validPairs.size
            if (missingCount > 0) {
                failedCount += missingCount
                lastFailure = "Some selected files are no longer available on storage."
            }
            if (validPairs.isEmpty()) {
                return BatchDeletePreparationResult(
                    deletedImmediatelyIds = deletedImmediatelyIds,
                    pendingConsentIds = emptyList(),
                    consentIntentSender = null,
                    failedCount = failedCount,
                    failureMessage = lastFailure
                )
            }
            return try {
                val pending = MediaStore.createDeleteRequest(
                    context.contentResolver,
                    validPairs.map { it.second }
                )
                BatchDeletePreparationResult(
                    deletedImmediatelyIds = deletedImmediatelyIds,
                    pendingConsentIds = validPairs.map { it.first },
                    consentIntentSender = pending.intentSender,
                    failedCount = failedCount,
                    failureMessage = lastFailure
                )
            } catch (se: SecurityException) {
                BatchDeletePreparationResult(
                    deletedImmediatelyIds = deletedImmediatelyIds,
                    pendingConsentIds = emptyList(),
                    consentIntentSender = null,
                    failedCount = failedCount + validPairs.size,
                    failureMessage = "Storage permission required to delete selected files."
                )
            } catch (e: Exception) {
                BatchDeletePreparationResult(
                    deletedImmediatelyIds = deletedImmediatelyIds,
                    pendingConsentIds = emptyList(),
                    consentIntentSender = null,
                    failedCount = failedCount + validPairs.size,
                    failureMessage = e.message ?: "Batch delete request failed."
                )
            }
        } else {
            // Android 10 (API 29): attempt direct MediaStore delete per URI, surfacing first consent if needed
            var consentSender: IntentSender? = null
            val consentIds = mutableListOf<Long>()
            for ((songId, uri) in mediaStorePairs) {
                try {
                    val rows = context.contentResolver.delete(uri, null, null)
                    if (rows > 0) {
                        deletedImmediatelyIds.add(songId)
                    } else {
                        failedCount++
                        lastFailure = "Some selected files could not be deleted."
                    }
                } catch (se: SecurityException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        se is RecoverableSecurityException &&
                        consentSender == null
                    ) {
                        consentSender = se.userAction.actionIntent.intentSender
                        consentIds.add(songId)
                    } else {
                        failedCount++
                        lastFailure = "Storage permission required to delete selected files."
                    }
                } catch (e: Exception) {
                    failedCount++
                    lastFailure = e.message ?: "Delete operation failed."
                }
            }
            return BatchDeletePreparationResult(
                deletedImmediatelyIds = deletedImmediatelyIds,
                pendingConsentIds = consentIds,
                consentIntentSender = consentSender,
                failedCount = failedCount,
                failureMessage = lastFailure
            )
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

    fun createShareMultipleIntent(entries: List<Pair<String, String>>): BatchSharePreparationResult {
        if (entries.isEmpty()) {
            return BatchSharePreparationResult(intent = null, sharedCount = 0, skippedCount = 0)
        }

        val validEntries = mutableListOf<Pair<Uri, String>>()
        var skipped = 0
        for ((uriString, title) in entries) {
            if (uriString.isBlank()) {
                skipped++
                continue
            }
            val uri = try {
                Uri.parse(uriString)
            } catch (_: Exception) {
                skipped++
                continue
            }
            if (isUriReadable(uri)) {
                validEntries.add(uri to title)
            } else {
                skipped++
            }
        }

        if (validEntries.isEmpty()) {
            return BatchSharePreparationResult(intent = null, sharedCount = 0, skippedCount = skipped)
        }

        if (validEntries.size == 1) {
            val (uri, title) = validEntries.first()
            return BatchSharePreparationResult(
                intent = createShareIntent(uri.toString(), title),
                sharedCount = 1,
                skippedCount = skipped
            )
        }

        val uris = ArrayList(validEntries.map { it.first })
        val clipData = ClipData.newUri(context.contentResolver, "Shared audio files", uris.first()).apply {
            for (i in 1 until uris.size) {
                addItem(ClipData.Item(uris[i]))
            }
        }

        val sendMultiple = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "audio/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "${uris.size} audio tracks")
            this.clipData = clipData
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        return BatchSharePreparationResult(
            intent = Intent.createChooser(sendMultiple, "Share ${uris.size} songs"),
            sharedCount = uris.size,
            skippedCount = skipped
        )
    }

    private fun isUriAccessible(uri: Uri): Boolean {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns._ID),
                null,
                null,
                null
            )?.use { cursor -> cursor.moveToFirst() } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun isUriReadable(uri: Uri): Boolean {
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }
}
