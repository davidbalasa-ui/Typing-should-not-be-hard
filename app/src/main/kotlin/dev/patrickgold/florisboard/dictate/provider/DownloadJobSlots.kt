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
    private val jobs = ConcurrentHashMap<String, Job>()

    /** The job registered for [id], running, unwinding or (briefly) finished; null when there is none. */
    fun current(id: String): Job? = jobs[id]

    /** True while a download for [id] is running and has not been cancelled. */
    fun isRunning(id: String): Boolean = jobs[id]?.isActive == true

    /**
     * The job registered for [id] if it has not finished yet (running, or cancelled and still unwinding):
     * what a new download of [id] has to wait for, because both use the same staging folder.
     */
    fun unfinished(id: String): Job? = jobs[id]?.takeIf { !it.isCompleted }

    /** Makes [job] the owner of [id], replacing whichever job was registered before. */
    fun claim(id: String, job: Job) {
        jobs[id] = job
    }

    /** Whether [job] is still the one registered for [id], i.e. nothing newer has replaced it. */
    fun owns(id: String, job: Job?): Boolean = job != null && jobs[id] === job

    /** Removes [id]'s entry, but only if it is still [job]'s. A replaced job leaves its successor alone. */
    fun release(id: String, job: Job?) {
        if (job != null) jobs.remove(id, job)
    }
}
