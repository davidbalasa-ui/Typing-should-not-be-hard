/*
 * Copyright (C) 2026 TypeBetter contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.provider

import kotlinx.coroutines.Job
import java.util.concurrent.ConcurrentHashMap

/**
 * Which download job currently owns each model id (audit A3-05).
 *
 * A cancelled download does not end at once: it only notices at its next loop pass, after a network read
 * that can wait out its whole timeout. Until then it is still going to run its cleanup, and that cleanup
 * used to be keyed by model id alone, so it deleted the staging folder, the progress entry and the handle
 * of a download restarted in the meantime. Here a job may only clean up what is still its own ([owns],
 * [release]), and a restart can ask for the job it has to wait for ([unfinished]).
 *
 * Safe to use from the main thread and the IO pool at once.
 */
internal class DownloadJobSlots {
    /**
     * A registered job and the downloads of the same id it has to wait for ([after]). Those are carried
     * forward from one registration to the next, so a restart waits for every earlier download that has
     * not ended, not only the latest one: a job cancelled before its body ever ran ends at once without
     * having waited for its own predecessor, and must not open a gap through which a third start runs
     * beside the first in the shared staging folder.
     */
    private class Entry(val job: Job, val after: List<Job>)

    private val jobs = ConcurrentHashMap<String, Entry>()

    /** The job registered for [id], running, unwinding or (briefly) finished; null when there is none. */
    fun current(id: String): Job? = jobs[id]?.job

    /** True while a download for [id] is running and has not been cancelled. */
    fun isRunning(id: String): Boolean = jobs[id]?.job?.isActive == true

    /**
     * The job registered for [id] if it has not finished yet (running, or cancelled and still unwinding):
     * what a new download of [id] has to wait for, because both use the same staging folder.
     */
    fun unfinished(id: String): Job? = jobs[id]?.job?.takeIf { !it.isCompleted }

    /**
     * Every download of [id] that has not ended yet: the registered job and whatever it was itself still
     * waiting for. What a new download of [id] has to wait for before it touches the staging folder.
     */
    fun unfinishedChain(id: String): List<Job> {
        val entry = jobs[id] ?: return emptyList()
        return (entry.after + entry.job).filter { !it.isCompleted }.distinct()
    }

    /**
     * Makes [job] the owner of [id], replacing whichever job was registered before. [after] is what it
     * waits for ([unfinishedChain] at the time it was made), kept so the next restart waits for it too.
     */
    fun claim(id: String, job: Job, after: List<Job> = emptyList()) {
        jobs[id] = Entry(job, after.filter { !it.isCompleted && it !== job })
    }

    /** Whether [job] is still the one registered for [id], i.e. nothing newer has replaced it. */
    fun owns(id: String, job: Job?): Boolean = job != null && jobs[id]?.job === job

    /** Removes [id]'s entry, but only if it is still [job]'s. A replaced job leaves its successor alone. */
    fun release(id: String, job: Job?) {
        if (job != null) jobs.computeIfPresent(id) { _, entry -> if (entry.job === job) null else entry }
    }
}
