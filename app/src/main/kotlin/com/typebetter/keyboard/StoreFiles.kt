package com.typebetter.keyboard

import com.typebetter.personal.WordUsage
import java.io.File
import java.io.FileOutputStream

/**
 * File handling shared by TypeBetter's stores ([PersonalWords], [WordUsageStore], [LearningStatsStore]).
 * Plain java.io, no Android, so it is unit tested on the JVM.
 */
internal object StoreFiles {

    /**
     * Writes [text] (UTF-8) to [file] and asks the system to put it on the disk before returning.
     *
     * The stores save by writing a temporary file and renaming it over the real one. A rename alone does not
     * force the new file's contents out (f2fs, ext4 with delayed allocation): after a power cut the real name
     * could point at an empty or half-written file. Synced first, the real name always holds either the
     * complete old version or the complete new one (audit A4-03).
     *
     * A sync the storage refuses is not a reason to lose the save: the text is written either way.
     */
    fun writeTextSynced(file: File, text: String) {
        FileOutputStream(file).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            runCatching { out.fd.sync() }
        }
    }

    /**
     * Loads the first of [candidates] (the saved file, then its `.bak`) that holds at least one usable line
     * into [usage], and returns it; null when none does.
     *
     * A file that exists but is empty or unreadable is passed over: it used to be accepted as "no counts",
     * although the `.bak` beside it was intact, and the next save then copied it over that `.bak` (audit A4-13).
     */
    fun loadWordUsage(usage: WordUsage, candidates: List<File>): File? {
        for (file in candidates) {
            val text = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull() ?: continue
            if (usage.load(text) > 0) return file
        }
        return null
    }

    /**
     * Saves the word counts [text] as [file], through [temp], keeping the version it replaces as [bak].
     *
     * [primaryGood]: [file] is known to hold counts (it loaded, or this run wrote it). Only then is it copied
     * over [bak]; an empty or damaged file must not replace the good copy the counts were read from.
     *
     * An empty [text] is the list after its last count was forgotten. [loadWordUsage] cannot tell an empty
     * file from a damaged one and tries [bak] next, so the forgotten counts used to come back at the next
     * start. Empty on purpose therefore means no [bak] either: with both gone, nothing loads.
     */
    fun saveWordUsage(text: String, file: File, temp: File, bak: File, primaryGood: Boolean) {
        // On the disk before the rename, so a power cut never leaves the real name on a half-written file.
        writeTextSynced(temp, text)
        if (text.isEmpty()) {
            bak.delete()
        } else if (primaryGood && file.exists() && file.length() > 0L) {
            file.copyTo(bak, overwrite = true)
        }
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }
}
