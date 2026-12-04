package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A4 (1.30.0) — trash-hold pure-logic tests (plain JVM).
 * Pins: trash path shape, name-age round-trip, the 24 h + 200 MB
 * cleanup plan, and the trash-dir delete guard.
 */
class TrashHoldTest {

    @Test
    fun `trash path encodes time and keeps basename distinct per dir`() {
        val a = FilePower.trashPathFor("/sdcard/notes/todo.txt", 1_000L)
        val b = FilePower.trashPathFor("/sdcard/other/todo.txt", 1_000L)
        assertTrue(a.startsWith(FilePower.TRASH_DIR + "/1000_"))
        assertTrue(a.endsWith("_todo.txt"))
        assertFalse(a == b)
    }

    @Test
    fun `trash file name round-trips its trash time`() {
        val path = FilePower.trashPathFor("/sdcard/a/b.txt", 1_700_000_000_000L)
        val name = path.substringAfterLast('/')
        assertEquals(1_700_000_000_000L, FilePower.parseTrashFileName(name))
    }

    @Test
    fun `unparseable trash names yield null age`() {
        assertNull(FilePower.parseTrashFileName("random.txt"))
        assertNull(FilePower.parseTrashFileName("0_hash_x.txt"))
        assertNull(FilePower.parseTrashFileName(""))
    }

    @Test
    fun `trash move command creates the dir then moves`() {
        val cmd = FilePower.trashMoveCommand("/sdcard/notes/todo.txt", 5_000L)
        assertTrue(cmd.startsWith("mkdir -p '/sdcard/JarvisTrash' && mv "))
        assertTrue(cmd.contains("'/sdcard/notes/todo.txt'"))
        assertTrue(cmd.contains("5000_"))
    }

    @Test
    fun `cleanup deletes expired files even under the cap`() {
        val now = 100_000_000L
        val files = listOf(
            FilePower.TrashFile("old", 10L, now - FilePower.TRASH_RETENTION_MS - 1L),
            FilePower.TrashFile("fresh", 10L, now - 1_000L)
        )
        val planned = FilePower.planTrashCleanup(files, now)
        assertEquals(listOf("old"), planned.map { it.name })
    }

    @Test
    fun `cleanup evicts oldest first above 200 MB`() {
        val now = 100_000_000L
        val mb = 1024L * 1024
        val files = listOf(
            FilePower.TrashFile("newest", 150 * mb, now - 1_000L),
            FilePower.TrashFile("oldest", 100 * mb, now - 2_000L),
            FilePower.TrashFile("middle", 10 * mb, now - 1_500L)
        )
        // Total 260 MB > 200 MB: oldest (100 MB) evicted first,
        // leaving 160 MB — newest + middle survive.
        val planned = FilePower.planTrashCleanup(files, now)
        assertEquals(listOf("oldest"), planned.map { it.name })
    }

    @Test
    fun `cleanup deletes nothing when fresh and under the cap`() {
        val now = 100_000_000L
        val files = listOf(
            FilePower.TrashFile("a", 10L, now - 1_000L),
            FilePower.TrashFile("b", 20L, now - 2_000L)
        )
        assertTrue(FilePower.planTrashCleanup(files, now).isEmpty())
    }

    @Test
    fun `trash dir itself is never a safe delete target`() {
        assertFalse(FilePower.isSafeDeleteTarget(FilePower.TRASH_DIR))
        // ...but a normal writable file still is (the gate itself
        // is unchanged for non-trash paths).
        assertTrue(FilePower.isSafeDeleteTarget("/sdcard/notes/todo.txt"))
        assertTrue(FilePower.isTrashPath(FilePower.TRASH_DIR + "/123_hash_x.txt"))
        assertFalse(FilePower.isTrashPath("/sdcard/notes/todo.txt"))
    }
}
