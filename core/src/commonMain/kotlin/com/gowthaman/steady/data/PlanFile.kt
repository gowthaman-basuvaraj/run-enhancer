package com.gowthaman.steady.data

/**
 * The plan as a *file type*, rather than as a document the app happens to be able to read.
 *
 * The bytes are unchanged -- a plan is JSON, validated by `schema/plan.schema.json`, and
 * that is not going to change. What is new is a name for the type and an extension of its
 * own, so that a plan arriving by message, mail or cable is something the phone recognises:
 * tap it, and Steady opens with the plan in front of you, instead of a text viewer showing
 * you nine hundred lines of braces.
 *
 * That only works if three places agree on two strings: this object, the Android manifest's
 * intent filters, and the file picker's list of acceptable types. The manifest cannot import
 * Kotlin, so `PlanFileTest` reads it and fails if it has drifted. It is a strange-looking
 * test and it is the only thing standing between here and a file type that silently stops
 * opening.
 *
 * `.plan.json` was the extension before the type had a name, and is still accepted
 * everywhere -- a plan somebody saved last year must not stop working because the app
 * learned a tidier name for it.
 */
object PlanFile {

    /** What a plan is called when it travels: `sub6-10k.steadyplan`. */
    const val EXTENSION = ".steadyplan"

    /**
     * A vendor media type, in the `+json` convention of RFC 6839: anything that understands
     * JSON can still read it, while a phone that knows this app knows what it is for.
     *
     * Most providers will never report it -- Android derives a type from the extension, and
     * an extension it does not know becomes `application/octet-stream` -- which is why the
     * manifest matches on the name as well as on the type.
     */
    const val MIME = "application/vnd.steadyrun.plan+json"

    /** The extension plans were published under before the type had a name. */
    const val LEGACY_EXTENSION = ".plan.json"

    /**
     * Types to put in front of a file picker.
     *
     * Deliberately wide. A picker that cannot see the file the user is looking at is
     * indistinguishable from a broken one, and the same plan arrives as our own type, as
     * `application/json`, as `text/plain` or as an octet-stream depending entirely on which
     * app wrote it to the disk.
     */
    val PICKER_TYPES = arrayOf(
        MIME,
        "application/json",
        "text/plain",
        "application/octet-stream",
    )

    /** True for a name a person would expect this app to open. */
    fun isPlanDocument(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(EXTENSION) || lower.endsWith(LEGACY_EXTENSION)
    }

    /** What to call a plan when writing it out for somebody else. */
    fun fileName(planId: String): String = planId + EXTENSION
}
