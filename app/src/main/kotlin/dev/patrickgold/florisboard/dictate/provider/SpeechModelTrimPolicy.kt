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

import android.content.ComponentCallbacks2

/**
 * Whether an `onTrimMemory` [level] is a reason to free the on-device speech model.
 *
 * The levels are not one scale. [ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN] (20) sits between "running
 * critical" (15) and "background" (40) but says nothing about memory: it is sent every time the app's
 * own screen leaves view. A plain `level >= TRIM_MEMORY_RUNNING_LOW` matched it, so the model was
 * unloaded whenever the settings screen was closed and the next dictation paid for the load again
 * (audit A8-18). Real pressure while running (low, critical) and every background level still unload.
 */
internal fun shouldUnloadSpeechModelOnTrim(level: Int): Boolean =
    level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW &&
        level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
