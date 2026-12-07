package com.gowthaman.steady.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

/**
 * [DocumentStore] over a folder the user picked through the Storage Access Framework.
 *
 * Everything SAF makes awkward is handled here and nowhere else: tree URIs, content
 * resolvers, the MIME type a document has to be created with, and providers that rename
 * files behind your back. :core asks for "run-slot-2027-01.csv" and is told what is in it.
 *
 * One directory listing is cached, and every write throws it away.
 *
 * Not an optimisation for its own sake: reading a month of training means asking for about
 * two dozen files, and a SAF lookup is a provider query over the whole directory. Doing that
 * once per file made the first screen take thirteen seconds on an emulator. The cache lives
 * for the length of one read pass -- [list] refreshes it, every write drops it -- so a sync
 * client or Uncomplicated writing into the folder is still picked up on the next pass, which
 * is the next time the app is resumed.
 */
class SafStore(context: Context, private val treeUri: Uri) : DocumentStore {

    private val appContext = context.applicationContext
    private val resolver get() = appContext.contentResolver

    private var index: Map<String, DocumentFile>? = null

    // Always a fresh listing: this is the call that asks "what is in the folder now", and
    // the answer may have been changed by a sync client or by Uncomplicated while the app
    // was in the background. The reads that follow it reuse what it found.
    override fun list(): List<String> {
        index = null
        return scan().keys.toList()
    }

    override fun read(name: String): String? {
        val file = find(name) ?: return null
        return runCatching {
            resolver.openInputStream(file.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull()
    }

    // "wt" truncates first, so a shorter file never keeps a tail from the old one.
    override fun write(name: String, text: String) = openAndWrite(name, text, mode = "wt")

    override fun append(name: String, text: String) = openAndWrite(name, text, mode = "wa")

    override fun delete(name: String) {
        find(name)?.delete()
        index = null
    }

    private fun openAndWrite(name: String, text: String, mode: String) {
        val file = find(name)
            ?: root().createFile(mimeFor(name), name)?.also { index = null }
            ?: error("Could not create $name in the data folder.")
        val stream = resolver.openOutputStream(file.uri, mode)
            ?: error("Could not write $name in the data folder.")
        stream.use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }

    private fun root(): DocumentFile =
        DocumentFile.fromTreeUri(appContext, treeUri)
            ?: error("The data folder is not reachable. Choose it again in Settings.")

    /** The directory, by file name, read once per pass. */
    private fun scan(): Map<String, DocumentFile> {
        index?.let { return it }
        val fresh = root().listFiles()
            .filter { it.isFile }
            .mapNotNull { file -> file.name?.let { it to file } }
            .toMap()
        index = fresh
        return fresh
    }

    /**
     * Looks a file up by base name, tolerating providers that append an extension of their
     * own on create: ask for run-plan-sub6-10k.json, get run-plan-sub6-10k.json.txt, and the
     * next run should find that file rather than create a second one beside it.
     */
    private fun find(name: String): DocumentFile? {
        val files = scan()
        files[name]?.let { return it }
        val stem = name.substringBeforeLast('.')
        return files.entries.firstOrNull { it.key.startsWith("$stem.") }?.value
    }

    /**
     * SAF will not create a document without a MIME type. That is an Android requirement
     * rather than anything :core should know about, so it is derived here from the name
     * :core asked for.
     */
    private fun mimeFor(name: String): String = when {
        name.endsWith(".csv") -> "text/csv"
        name.endsWith(".json") -> "application/json"
        name.endsWith(".md") -> "text/markdown"
        else -> "text/plain"
    }
}
