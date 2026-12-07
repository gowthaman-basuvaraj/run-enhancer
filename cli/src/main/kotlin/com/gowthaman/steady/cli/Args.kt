package com.gowthaman.steady.cli

/** A problem the user can fix, with the fix attached where there is an obvious one. */
class UserError(message: String, val hint: String? = null) : Exception(message)

/**
 * Flags and positional arguments, parsed before dispatch.
 *
 * Parsed up front rather than per command so `--dir` and friends may appear anywhere:
 * `steady --dir /data log 7km 50:00` and `steady log 7km 50:00 --dir /data` are the same
 * command, because people type both.
 *
 * `--name value` needs to know whether `name` takes one, or `steady log 7km 50:00 --done`
 * would swallow nothing and `--felt 3` would swallow "3" as a positional. The answer is a
 * list of the flags that are switches; everything else takes a value.
 */
class Args(raw: List<String>) {

    private val values = HashMap<String, String>()
    private val switches = HashSet<String>()
    val positional = ArrayList<String>()

    init {
        var i = 0
        while (i < raw.size) {
            val token = raw[i]
            when {
                token.startsWith("--") && token.contains('=') -> {
                    val (name, value) = token.removePrefix("--").split('=', limit = 2)
                    values[name] = value
                }
                token.startsWith("--") -> {
                    val name = token.removePrefix("--")
                    val next = raw.getOrNull(i + 1)
                    if (name in SWITCHES || next == null || next.startsWith("--")) {
                        switches.add(name)
                    } else {
                        values[name] = next
                        i++
                    }
                }
                else -> positional.add(token)
            }
            i++
        }
    }

    fun has(name: String): Boolean = name in switches || name in values

    fun value(name: String): String? = values[name]

    fun require(name: String, hint: String? = null): String =
        values[name] ?: throw UserError("--$name needs a value.", hint)

    /** Removes and returns the leading positional -- the command word. */
    fun takeCommand(): String? = positional.removeFirstOrNull()

    fun next(what: String, hint: String? = null): String =
        positional.removeFirstOrNull() ?: throw UserError("Missing $what.", hint)

    companion object {
        /** Flags that are on-or-off, so the token after them is never their value. */
        private val SWITCHES = setOf(
            "help", "version", "invalid", "week", "all", "done", "partial",
            "extra", "quiet", "force",
        )
    }
}
