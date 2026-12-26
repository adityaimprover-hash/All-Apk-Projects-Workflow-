package com.offline.musicplayer.lyrics

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks one in-flight lyrics job per song so duplicate transcription work can never run twice.
 * Starting a new song cancels the previous job immediately.
 */
@Singleton
class LyricsTaskManager @Inject constructor() {
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val completed = ConcurrentHashMap.newKeySet<Long>()

    fun isRunning(songId: Long): Boolean = jobs[songId]?.isActive == true

    fun hasCompleted(songId: Long): Boolean = completed.contains(songId)

    fun launch(scope: CoroutineScope, songId: Long, block: suspend () -> Unit): Job? {
        if (isRunning(songId)) return jobs[songId]
        val job = scope.launch {
            try {
                block()
            } finally {
                jobs.remove(songId)
                completed.add(songId)
            }
        }
        jobs[songId] = job
        return job
    }

    fun cancel(songId: Long) {
        jobs.remove(songId)?.cancel()
        completed.remove(songId)
    }

    fun cancelAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        completed.clear()
    }
}
