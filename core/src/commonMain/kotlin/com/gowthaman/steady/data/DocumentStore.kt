package com.gowthaman.steady.data

/**
 * A place that holds the data set's files, addressed by name.
 *
 * This is the whole of what a platform has to provide. Everything above it -- which files
 * exist, what a row looks like, when a month is rewritten -- is in :core and shared, so
 * adding a platform means writing these five methods and nothing else.
 *
 * What is deliberately *not* here matters as much as what is. There is no folder picking,
 * no permission model, no URI and no MIME type, because that is exactly where the platforms
 * disagree: Android hands over a user-chosen tree through the Storage Access Framework and
 * needs a MIME type to create a file; a desktop just takes a path on the command line; iOS
 * gives an app its own Documents directory instead of letting it roam. All three can answer
 * "read me the file called run-slot-2027-01.csv", so that is the port.
 *
 * Implementations are expected to be forgiving rather than strict: a missing or unreadable
 * file reads as null, not an exception. A half-synced folder is a normal state here, not an
 * error -- the storage model is a directory other programs also write to.
 */
interface DocumentStore {

    /** Every file in the store, by name. Order is not significant. */
    fun list(): List<String>

    /** The file's text, or null when it does not exist or cannot be read. */
    fun read(name: String): String?

    /**
     * Replaces the file's contents, creating it when absent.
     *
     * Must truncate. Writing a shorter document over a longer one and leaving the old tail
     * behind would corrupt the file in a way CSV parsing does not catch.
     */
    fun write(name: String, text: String)

    /**
     * Adds to the end of the file, creating it when absent.
     *
     * Separate from [write] because appending one row is a far smaller window for a sync
     * client to trip over than rewriting a whole month, and that difference is the reason
     * the desktop logger appends at all.
     */
    fun append(name: String, text: String)

    /** Removes the file. Does nothing when it is already gone. */
    fun delete(name: String)
}

/**
 * Small, named values that belong to the device rather than to the data set.
 *
 * The folder's location is the whole motivating case: it is a `content://` URI on Android
 * and a path on a laptop, means nothing on the other machine, and so must not live in a
 * synced file.
 */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
}
