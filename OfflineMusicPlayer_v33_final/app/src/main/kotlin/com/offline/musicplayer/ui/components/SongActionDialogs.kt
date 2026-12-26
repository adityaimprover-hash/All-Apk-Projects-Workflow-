package com.offline.musicplayer.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.offline.musicplayer.core.model.Playlist
import com.offline.musicplayer.core.model.Song
import com.offline.musicplayer.ui.motion.Motion3DDialogEntrance
import com.offline.musicplayer.ui.motion.press3DTilt
import com.offline.musicplayer.ui.motion.tactileButton3D

@Composable
fun SongInfoDialog(
    song: Song,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Song Information") },
        text = {
            Motion3DDialogEntrance {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    InfoRow("Title", song.title)
                    InfoRow("Artist", song.displayArtist)
                    InfoRow("Album", song.displayAlbum)
                    InfoRow("Album Artist", song.albumArtist.ifBlank { "—" })
                    InfoRow("Genre", song.genre.ifBlank { "—" })
                    InfoRow("Year", if (song.year > 0) song.year.toString() else "—")
                    InfoRow("Track Number", if (song.trackNumber > 0) song.trackNumber.toString() else "—")
                    InfoRow("Disc Number", song.discNumber.ifBlank { "—" })
                    InfoRow("Composer", song.composer.ifBlank { "—" })
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    InfoRow("Duration", formatDuration(song.durationMs))
                    InfoRow("Audio Codec", song.audioCodec.ifBlank { "Unknown" })
                    InfoRow("Sample Rate", if (song.sampleRateHz > 0) "${song.sampleRateHz} Hz" else "Unknown")
                    InfoRow("Bitrate", if (song.bitrateKbps > 0) "${song.bitrateKbps} kbps" else "Unknown")
                    InfoRow("File Size", formatFileSize(song.fileSizeBytes))
                    InfoRow("Folder", song.folderPath)
                    InfoRow("File Path", song.filePath)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.tactileButton3D()) { Text("Close") }
        }
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun DeleteSongConfirmationDialog(
    song: Song,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Song") },
        text = {
            Motion3DDialogEntrance {
                Text("Permanently delete \"${song.title}\" from device storage? Android will ask for your permission before modifying storage.")
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.tactileButton3D()) { Text("Delete") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.tactileButton3D()) { Text("Cancel") }
        }
    )
}

@Composable
fun AddToPlaylistDialog(
    playlists: List<Playlist>,
    onSelectPlaylist: (Long) -> Unit,
    onCreateNewPlaylist: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to Playlist") },
        text = {
            Motion3DDialogEntrance {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (playlists.isEmpty()) {
                        Text(
                            text = "No playlists yet. Create one below.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        playlists.forEach { playlist ->
                            Text(
                                text = "${playlist.name} (${playlist.songCount})",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .press3DTilt(maxAngleDeg = 3f, pressedScale = 0.98f)
                                    .clickable { onSelectPlaylist(playlist.id) }
                                    .padding(vertical = 10.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("New playlist name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = newName.trim().isNotEmpty(),
                onClick = {
                    onCreateNewPlaylist(newName.trim())
                    newName = ""
                },
                modifier = Modifier.tactileButton3D(enabled = newName.trim().isNotEmpty())
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.tactileButton3D()) { Text("Close") }
        }
    )
}

@Composable
fun CreatePlaylistDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Playlist") },
        text = {
            Motion3DDialogEntrance {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.trim().isNotEmpty(),
                onClick = { onConfirm(name.trim()) },
                modifier = Modifier.tactileButton3D(enabled = name.trim().isNotEmpty())
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.tactileButton3D()) { Text("Cancel") }
        }
    )
}

@Composable
fun RenamePlaylistDialog(
    playlist: Playlist,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(playlist.id) { mutableStateOf(playlist.name) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Playlist") },
        text = {
            Motion3DDialogEntrance {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            val canSave = name.trim().isNotEmpty() && name.trim() != playlist.name
            TextButton(
                enabled = canSave,
                onClick = { onConfirm(name.trim()) },
                modifier = Modifier.tactileButton3D(enabled = canSave)
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.tactileButton3D()) { Text("Cancel") }
        }
    )
}
