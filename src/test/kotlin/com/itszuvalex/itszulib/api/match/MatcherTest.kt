package com.itszuvalex.itszulib.api.match

import com.mojang.serialization.JsonOps
import net.minecraft.resources.Identifier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private fun id(path: String) = Identifier.fromNamespaceAndPath("itszulib_test", path)

class MatcherTest {
    private val table = MatchTable(
        direct = mapOf(id("wheat") to listOf(id("wheat_entry")), id("beet") to listOf(id("z"), id("a"))),
        tagged = mapOf(id("crops") to listOf(id("a_crops")), id("plants") to listOf(id("plants_entry"), id("a_crops"))),
    )

    @Test
    fun Find_DirectBeatsTag() {
        assertEquals(id("wheat_entry"), table.find(id("wheat"), listOf(id("crops"))))
        assertEquals(id("a_crops"), table.find(id("carrot"), listOf(id("crops"))))
    }

    @Test
    fun Find_AmongEqualsLowestIdWins_WhateverTheTagOrder() {
        assertEquals(id("a"), table.find(id("beet"), emptyList()))
        assertEquals(id("a_crops"), table.find(id("carrot"), listOf(id("plants"), id("crops"))))
        assertEquals(id("a_crops"), table.find(id("carrot"), listOf(id("crops"), id("plants"))))
    }

    @Test
    fun Find_NothingMatches_ReturnsNull() {
        assertNull(table.find(id("stone"), listOf(id("rocks"))))
    }

    @Test
    fun Ties_ListsEntriesMatchingEquallyWell() {
        val ties = table.ties(mapOf(
            id("wheat") to listOf(id("plants")),
            id("beet") to emptyList(),
            id("carrot") to listOf(id("crops")),
            id("fern") to listOf(id("plants")),
            id("moss") to listOf(id("plants")),
        ))
        assertEquals(
            mapOf(
                listOf(id("a"), id("z")) to listOf(id("beet")),
                listOf(id("a_crops"), id("plants_entry")) to listOf(id("fern"), id("moss")),
            ),
            ties,
        )
    }

    @Test
    fun Codec_RoundTrips_AndEveryFieldIsOptional() {
        val m = Matcher(blocks = listOf(id("wheat")), entityTags = listOf(id("animals")), itemTags = listOf(id("seeds")))
        val json = Matcher.CODEC.encodeStart(JsonOps.INSTANCE, m).getOrThrow()
        assertEquals(setOf("blocks", "entity_tags", "item_tags"), json.asJsonObject.keySet())
        assertEquals(m, Matcher.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow())
        assertTrue(Matcher.CODEC.parse(JsonOps.INSTANCE, com.google.gson.JsonObject()).getOrThrow().isEmpty)
    }
}
