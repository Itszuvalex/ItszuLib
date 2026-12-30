package com.itszuvalex.itszulib.team

import com.mojang.serialization.JsonOps
import net.minecraft.resources.Identifier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private fun id(path: String) = Identifier.fromNamespaceAndPath("itszulib_test", path)

class KnowledgeTest {
    private val books = id("books")
    private val birds = id("birds")

    @Test
    fun Learn_IsPerCategory_AndOnlyOnce() {
        val k = Knowledge.EMPTY.learn(books, id("a"))
        assertTrue(k.knows(books, id("a")))
        assertFalse(k.knows(birds, id("a")))
        assertSame(k, k.learn(books, id("a")))
    }

    @Test
    fun Counted_AddsUp_WithoutMakingItKnown() {
        val k = Knowledge.EMPTY.counted(books, id("a")).counted(books, id("a"), 4).counted(books, id("a"), 0)
        assertEquals(5, k.count(books, id("a")))
        assertFalse(k.knows(books, id("a")))
        assertEquals(Int.MAX_VALUE, k.counted(books, id("a"), Int.MAX_VALUE).count(books, id("a")), "does not overflow")
    }

    @Test
    fun Forget_DropsTheIdAndItsCount() {
        val k = Knowledge.EMPTY.learn(books, id("a")).counted(books, id("a"))
        assertEquals(Knowledge.EMPTY, k.forget(books, id("a")))
        assertEquals(k, k.forget(books, id("b")))
    }

    @Test
    fun Merge_UnionsKnown_AndKeepsLargerCounts() {
        val a = Knowledge.EMPTY.learn(books, id("a")).counted(books, id("a"), 3).counted(books, id("b"), 1)
        val b = Knowledge.EMPTY.learn(books, id("b")).learn(birds, id("owl")).counted(books, id("a"), 2).counted(books, id("b"), 5)
        val merged = Knowledge.merge(a, b)
        assertEquals(setOf(id("a"), id("b")), merged.known(books))
        assertEquals(setOf(id("owl")), merged.known(birds))
        assertEquals(3, merged.count(books, id("a")))
        assertEquals(5, merged.count(books, id("b")))
        assertEquals(a, Knowledge.merge(a, Knowledge.EMPTY))
    }

    @Test
    fun Codec_RoundTrips_AndRefusesBadCounts() {
        val k = Knowledge.EMPTY.learn(books, id("a")).learn(birds, id("owl")).counted(books, id("z"), 3)
        val json = Knowledge.CODEC.encodeStart(JsonOps.INSTANCE, k).getOrThrow()
        assertEquals(k, Knowledge.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow())
        assertThrows(IllegalArgumentException::class.java) { Knowledge(counts = mapOf(books to mapOf(id("a") to 0))) }
        val bad = com.google.gson.JsonParser.parseString("""{"counts":{"itszulib_test:books":{"itszulib_test:a":-1}}}""")
        assertTrue(Knowledge.CODEC.parse(JsonOps.INSTANCE, bad).isError)
    }
}
