/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.provider

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * App-scoped coordinator for on-device model downloads (issue #207). Unlike a download launched from a
 * screen's own coroutine scope, work started here survives the provider dialog closing or the user leaving
 * the app: the coroutine lives in an application-lifetime scope and a foreground service
 * ([ModelDownloadService]) keeps the process alive and shows an ongoing progress notification. Any UI that
 * is on screen observes [state] to render live progress, so re-opening the dialog resumes the bar at the
 * current percentage instead of losing it.
 */
object LocalModelDownloads {
    /**
     * Progress of one model download. [percent] is 0..100; a non-null [error] marks a failed download, and
     * [failure] says what kind of failure it was, so a screen can tell the user what to do about it
     * (TypeBetter's dictation setup picker: "you're offline" rather than a raw exception message).
     */
    data class State(
        val modelId: String,
        val percent: Int,
        val error: String? = null,
        val failure: DictationReadiness.Failure? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Who owns each model id's download. A cancelled job stays registered until it has unwound or a
    // restart replaces it, and only ever cleans up what is still its own (audit A3-05).
    private val jobs = DownloadJobSlots()

    private val _state = MutableStateFlow<Map<String, State>>(emptyMap())
    /** modelId -> current state. Present while downloading or holding a not-yet-dismissed error. */
    val state: StateFlow<Map<String, State>> = _state.asStateFlow()

    // Bumped whenever a download finishes successfully, so the settings UI can recompute the installed set.
    private val _installedTick = MutableStateFlow(0)
    val installedTick: StateFlow<Int> = _installedTick.asStateFlow()

    /** Whether any download is currently running (errors don't count) — the service stops when none are. */
    fun hasActiveDownloads(): Boolean = _state.value.values.any { it.error == null }

    /**
     * Starts the download for [spec] unless it is already running. Idempotent per model id.
     *
     * [onInstalled] runs once the model is on disk, in this app-lifetime scope, so it still runs when the
     * screen that asked for the download has closed (the keyboard's setup picker uses it to make the new
     * model the active engine). It is not called on failure or cancel, nor for a start that was ignored
     * because the same model was already downloading.
     */
    fun start(context: Context, spec: LocalModelSpec, onInstalled: (suspend () -> Unit)? = null) {
        val appContext = context.applicationContext
        if (jobs.isRunning(spec.id)) return
        // A download of this model that was cancelled a moment ago may still be unwinding: it only notices
        // at its next network read, which can wait out the whole read timeout. It shares the staging
        // folder with this one, so this one waits for it instead of starting beside it (A3-05). All of
        // them: a restart cancelled before it ran never waited for the one before it, which is still
        // unwinding, so the wait follows the whole chain rather than the latest job alone.
        val previous = jobs.unfinishedChain(spec.id)
        _state.update { it + (spec.id to State(spec.id, 0)) }
        ModelDownloadService.start(appContext)
        // Lazy, so the job is registered before any of it runs: its checks below ask whether it is still
        // the registered one.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val self = coroutineContext[Job]
            try {
                previous.forEach { it.join() }
                LocalModelManager.download(appContext, spec) { done, total ->
                    val pct = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
                    val cur = _state.value[spec.id]
                    if (cur != null && cur.percent != pct && jobs.owns(spec.id, self)) {
                        _state.update { it + (spec.id to cur.copy(percent = pct)) }
                    }
                }
                if (jobs.owns(spec.id, self)) _state.update { it - spec.id }
                _installedTick.update { it + 1 }
                onInstalled?.let { callback -> runCatching { callback() } }
            } catch (_: CancellationException) {
                // Only its own entry: a restart may already be showing its progress under this id.
                if (jobs.owns(spec.id, self)) _state.update { it - spec.id }
            } catch (t: Throwable) {
                when {
                    // Replaced by a restart: the entry under this id is the new download's.
                    !jobs.owns(spec.id, self) -> Unit
                    // Cancelled, and the read it was waiting in failed instead of returning (a timeout, a
                    // closed socket). That is the cancel arriving, not a failed download to report.
                    self?.isCancelled == true -> _state.update { it - spec.id }
                    else -> {
                        val pct = _state.value[spec.id]?.percent ?: 0
                        val failure = DictationReadiness.classify(t)
                        _state.update {
                            it + (spec.id to State(spec.id, pct, error = t.message ?: "download failed", failure = failure))
                        }
                    }
                }
            } finally {
                // Cancelled while still waiting for the one before: stay registered until that one has
                // ended too, so the next restart goes on waiting for it.
                if (previous.any { !it.isCompleted }) withContext(NonCancellable) { previous.forEach { it.join() } }
                jobs.release(spec.id, self)
            }
        }
        jobs.claim(spec.id, job, after = previous)
        job.start()
    }

    /**
     * Cancels an in-flight download and clears its state (staging dir is cleaned up by the manager).
     *
     * The job stays registered until it has actually ended, which can be a network timeout later: a
     * restart in the meantime finds it there and waits for it (A3-05).
     */
    fun cancel(modelId: String) {
        jobs.current(modelId)?.cancel()
        _state.update { it - modelId }
    }

    /**
     * Tells observers of [installedTick] that the installed set changed for another reason than a finished
     * download — a model deleted in settings — so the keyboard's mic greys out again at once.
     */
    fun notifyInstalledChanged() {
        _installedTick.update { it + 1 }
    }

    /** Dismisses a failed download's error entry. */
    fun clearError(modelId: String) {
        val cur = _state.value[modelId] ?: return
        if (cur.error != null) _state.update { it - modelId }
    }
}
