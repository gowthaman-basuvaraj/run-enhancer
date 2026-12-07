package com.gowthaman.steady.cli

import org.junit.Assert.assertEquals
import com.gowthaman.steady.data.parseDistanceKm
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Argument parsing, which is where a logger quietly loses data.
 *
 * `steady log 7km 50:00 --partial` must not read "--partial" as taking a value, or the time
 * would be swallowed and the run logged as something else entirely. That is the case these
 * tests exist for.
 */
class ArgsTest {

    @Test
    fun `a switch does not swallow the token after it`() {
        val args = Args(listOf("log", "7km", "50:00", "--partial", "--felt", "3"))
        assertEquals(listOf("log", "7km", "50:00"), args.positional)
        assertTrue(args.has("partial"))
        assertEquals("3", args.value("felt"))
    }

    @Test
    fun `a flag may carry its value with an equals sign`() {
        val args = Args(listOf("log", "--dir=/data/runs", "7km", "50:00"))
        assertEquals("/data/runs", args.value("dir"))
        assertEquals(listOf("log", "7km", "50:00"), args.positional)
    }

    @Test
    fun `flags may come before the command`() {
        val args = Args(listOf("--dir", "/data", "log", "7km", "50:00"))
        assertEquals("log", args.takeCommand())
        assertEquals("/data", args.value("dir"))
        assertEquals(listOf("7km", "50:00"), args.positional)
    }

    @Test
    fun `a value flag with nothing after it is a switch, not a crash`() {
        val args = Args(listOf("log", "--notes"))
        assertTrue(args.has("notes"))
        assertNull(args.value("notes"))
    }

    @Test
    fun `a negative-looking value still parses`() {
        val args = Args(listOf("gate", "--decide", "advance"))
        assertEquals("advance", args.value("decide"))
        assertFalse(args.has("extend"))
    }

    @Test
    fun `a missing positional is a user error with a hint`() {
        val args = Args(listOf("log"))
        args.takeCommand()
        val failure = runCatching { args.next("the distance", "steady log 7.2km 52:30") }
            .exceptionOrNull()
        assertTrue(failure is UserError)
        assertEquals("steady log 7.2km 52:30", (failure as UserError).hint)
    }
}

class DistanceTest {

    @Test
    fun `kilometres are the default and the common forms all work`() {
        assertEquals(7.2, parseDistanceKm("7.2km")!!, 0.0001)
        assertEquals(7.2, parseDistanceKm("7.2")!!, 0.0001)
        assertEquals(5.0, parseDistanceKm("5k")!!, 0.0001)
        assertEquals(7.2, parseDistanceKm(" 7.2 KM ")!!, 0.0001)
        assertEquals(7.2, parseDistanceKm("7,2km")!!, 0.0001)
    }

    @Test
    fun `metres are metres`() {
        assertEquals(7.2, parseDistanceKm("7200m")!!, 0.0001)
        assertEquals(0.4, parseDistanceKm("400m")!!, 0.0001)
    }

    /** "mi" has to be checked before "m", or every mile is read as a few metres. */
    @Test
    fun `miles are not metres`() {
        assertEquals(7.242, parseDistanceKm("4.5mi")!!, 0.001)
    }

    @Test
    fun `nonsense is rejected rather than guessed at`() {
        assertNull(parseDistanceKm("a bit"))
        assertNull(parseDistanceKm(""))
        assertNull(parseDistanceKm("0"))
        assertNull(parseDistanceKm("-5km"))
    }
}
