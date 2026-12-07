package com.gowthaman.steady.cli

import com.gowthaman.steady.data.CsvFormat
import com.gowthaman.steady.data.DocumentStore
import java.io.File

/**
 * [DocumentStore] over a directory on this machine.
 *
 * The whole platform layer of the CLI. Every rule about what the files mean is in :core;
 * this knows about paths and nothing else, which is the test of whether the port is drawn
 * in the right place.
 *
 * Forgiving by design: an unreadable file reads as null rather than throwing, because a
 * folder a sync client is halfway through writing is a normal state here, not an error.
 */
class DirectoryStore(private val dir: File) : DocumentStore {

    override fun list(): List<String> =
        dir.listFiles()?.filter { it.isFile }?.map { it.name } ?: emptyList()

    override fun read(name: String): String? =
        runCatching { File(dir, name).takeIf { it.isFile }?.readText() }.getOrNull()

    override fun write(name: String, text: String) {
        File(dir, name).writeText(text)
    }

    override fun append(name: String, text: String) {
        File(dir, name).appendText(text)
    }

    override fun delete(name: String) {
        File(dir, name).delete()
    }
}

/**
 * Where the data folder is, and how the CLI found out.
 *
 * Three sources, in order: an explicit `--dir`, the `STEADY_DIR` environment variable, then
 * the path remembered by `steady init`. If none of those answer, the current directory is
 * used when it looks like a data folder -- which makes `cd ~/training && steady next` work
 * without any setup at all.
 */
data class Folder(val dir: File, val source: String) {
    val store: DirectoryStore get() = DirectoryStore(dir)
}

object Folders {

    const val CONFIG = ".steady"
    const val LAST = ".steady-last"

    fun resolve(args: Args): Folder {
        args.value("dir")?.let { return at(File(it), "--dir") }
        System.getenv("STEADY_DIR")?.takeIf { it.isNotBlank() }
            ?.let { return at(File(it), "STEADY_DIR") }

        configFile().takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { return at(File(it), "~/$CONFIG") }

        val here = File(".").canonicalFile
        if (looksLikeFolder(here)) return Folder(here, "the current directory")

        throw UserError(
            "I do not know where your data folder is.",
            "Run:  steady init /path/to/your/synced/folder",
        )
    }

    private fun at(dir: File, source: String): Folder {
        if (!dir.isDirectory) throw UserError("$dir is not a directory (from $source).")
        return Folder(dir.canonicalFile, source)
    }

    /** Enough of Steady's or Uncomplicated's files to be confident, and nothing more. */
    private fun looksLikeFolder(dir: File): Boolean =
        dir.listFiles()?.any {
            it.isFile && (
                CsvFormat.isPlanFile(it.name) ||
                    it.name.startsWith(CsvFormat.SLOT_PREFIX) ||
                    it.name.startsWith(CsvFormat.CARDIO_PREFIX)
                )
        } == true

    fun configFile(): File = File(System.getProperty("user.home"), CONFIG)

    fun lastFile(): File = File(System.getProperty("user.home"), LAST)
}

/**
 * What the last command wrote, so `undo` has something to remove.
 *
 * Lives next to the config rather than in the data folder on purpose: it is about this
 * machine's last keystroke, not about the training, and syncing it between devices would
 * make `undo` on the laptop delete something the phone wrote.
 */
object LastWrite {

    data class Row(val prefix: String, val id: String, val date: String)

    fun remember(rows: List<Row>) {
        Folders.lastFile().writeText(rows.joinToString("\n") { "${it.prefix}\t${it.id}\t${it.date}" })
    }

    fun recall(): List<Row> {
        val file = Folders.lastFile()
        if (!file.isFile) return emptyList()
        return file.readLines().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size == 3) Row(parts[0], parts[1], parts[2]) else null
        }
    }

    fun forget() {
        Folders.lastFile().delete()
    }
}
