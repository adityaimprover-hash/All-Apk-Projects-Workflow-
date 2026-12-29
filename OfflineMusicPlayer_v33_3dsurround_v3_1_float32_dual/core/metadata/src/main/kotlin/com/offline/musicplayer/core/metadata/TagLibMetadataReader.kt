package com.offline.musicplayer.core.metadata

import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TagLibMetadataReader @Inject constructor() {

    private val loadResult: Pair<Boolean, String?> = try {
        System.loadLibrary("music_metadata")
        true to null
    } catch (e: UnsatisfiedLinkError) {
        false to (e.message ?: "UnsatisfiedLinkError loading libmusic_metadata.so")
    } catch (e: SecurityException) {
        false to (e.message ?: "SecurityException loading libmusic_metadata.so")
    }

    val isLibraryLoaded: Boolean get() = loadResult.first
    val libraryLoadError: String? get() = loadResult.second

    fun isNativeTagLibReady(): Boolean = isLibraryLoaded && nativeIsTagLibAvailable()

    fun isFfmpegProbeReady(): Boolean = isLibraryLoaded && nativeIsFfmpegProbeAvailable()

    fun getTagLibVersion(): String {
        if (!isLibraryLoaded) return "UNAVAILABLE"
        return try {
            nativeGetTagLibVersion()
        } catch (_: UnsatisfiedLinkError) {
            "UNAVAILABLE"
        }
    }

    fun readFromFd(fd: Int, displayName: String, fallbackTitle: String): RawTrackMetadata? {
        if (!isLibraryLoaded) return null
        return nativeReadFromFd(fd, displayName, fallbackTitle)
    }

    private external fun nativeIsTagLibAvailable(): Boolean
    private external fun nativeGetTagLibVersion(): String
    private external fun nativeIsFfmpegProbeAvailable(): Boolean
    private external fun nativeReadFromFd(
        fd: Int,
        displayName: String,
        fallbackTitle: String
    ): RawTrackMetadata?
}
