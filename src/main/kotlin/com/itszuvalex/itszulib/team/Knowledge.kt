package com.itszuvalex.itszulib.team

import com.itszuvalex.itszulib.ItszuLib
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.world.entity.player.Player
import net.neoforged.bus.api.Event
import net.neoforged.neoforge.common.NeoForge
import java.util.UUID

/**
 * Things a team has learned: ids by category, both chosen by mods (discovered creatures, read books, known recipes), and
 * how often something was counted (repeat studies, kills). An id can be counted without being known. Joining a team
 * unions what is known and keeps the larger count, leaving copies it.
 *
 * @param known No empty categories.
 * @param counts Positive counts only, no empty categories.
 */
data class Knowledge @JvmOverloads constructor(
    val known: Map<Identifier, Set<Identifier>> = emptyMap(),
    val counts: Map<Identifier, Map<Identifier, Int>> = emptyMap(),
) {
    init {
        problem(known, counts)?.let { throw IllegalArgumentException(it) }
    }

    fun knows(category: Identifier, id: Identifier): Boolean = id in known(category)

    /** Everything known in [category]. */
    fun known(category: Identifier): Set<Identifier> = known[category].orEmpty()

    fun count(category: Identifier, id: Identifier): Int = counts[category]?.get(id) ?: 0

    fun learn(category: Identifier, id: Identifier): Knowledge =
        if (knows(category, id)) this else copy(known = known + (category to known(category) + id))

    /** Forgets [id] and its count. */
    fun forget(category: Identifier, id: Identifier): Knowledge {
        val ids = known(category) - id
        val counted = counts[category].orEmpty() - id
        return Knowledge(
            if (ids.isEmpty()) known - category else known + (category to ids),
            if (counted.isEmpty()) counts - category else counts + (category to counted),
        )
    }

    /** Adds [by] (0 or less adds nothing) to [id]'s count, which stops at the largest integer. */
    fun counted(category: Identifier, id: Identifier, by: Int = 1): Knowledge {
        if (by <= 0) return this
        val total = minOf(count(category, id).toLong() + by, Int.MAX_VALUE.toLong()).toInt()
        return copy(counts = counts + (category to counts[category].orEmpty() + (id to total)))
    }

    companion object {
        @JvmField
        val EMPTY = Knowledge()

        private fun problem(known: Map<Identifier, Set<Identifier>>, counts: Map<Identifier, Map<Identifier, Int>>): String? = when {
            known.values.any { it.isEmpty() } -> "Empty knowledge category: $known"
            counts.values.any { it.isEmpty() } -> "Empty knowledge count category: $counts"
            counts.values.any { m -> m.values.any { it <= 0 } } -> "Knowledge counts must be positive: $counts"
            else -> null
        }

        private data class Fields(val known: Map<Identifier, List<Identifier>>, val counts: Map<Identifier, Map<Identifier, Int>>)

        @JvmField
        val CODEC: Codec<Knowledge> = RecordCodecBuilder.create<Fields> { i ->
            i.group(
                Codec.unboundedMap(Identifier.CODEC, Identifier.CODEC.listOf()).optionalFieldOf("known", emptyMap()).forGetter(Fields::known),
                Codec.unboundedMap(Identifier.CODEC, Codec.unboundedMap(Identifier.CODEC, Codec.INT)).optionalFieldOf("counts", emptyMap()).forGetter(Fields::counts),
            ).apply(i, ::Fields)
        }.comapFlatMap(
            { f ->
                val known = f.known.mapValues { it.value.toSet() }
                problem(known, f.counts)?.let { DataResult.error { it } } ?: DataResult.success(Knowledge(known, f.counts))
            },
            { k -> Fields(k.known.mapValues { it.value.sorted() }.toSortedMap(), k.counts.mapValues { it.value.toSortedMap() }.toSortedMap()) },
        )

        @JvmStatic
        fun merge(team: Knowledge, joining: Knowledge): Knowledge = Knowledge(
            (team.known.keys + joining.known.keys).associateWith { team.known(it) + joining.known(it) },
            (team.counts.keys + joining.counts.keys).associateWith { c ->
                (team.counts[c].orEmpty().keys + joining.counts[c].orEmpty().keys).associateWith { maxOf(team.count(c, it), joining.count(c, it)) }
            },
        )

        @JvmField
        val TYPE: TeamDataType<Knowledge> = TeamDataType(
            Identifier.fromNamespaceAndPath(ItszuLib.ID, "knowledge"),
            CODEC,
            { EMPTY },
            ::merge,
        )
    }
}

/**
 * Reads and changes teams' [Knowledge]. Changes go through [ItszuLib.TEAMS] on the server thread, and each one syncs the
 * team to its members, so count things as they are finished, not every tick.
 */
object TeamKnowledge {
    /** [player]'s team's knowledge, on either side (on a client, only the local player's own team is known). */
    @JvmStatic
    fun of(player: Player): Knowledge {
        val team = if (player.level().isClientSide) ClientTeam.current?.takeIf { player.uuid in it.members } else ItszuLib.TEAMS.state.teamOf(player.uuid)
        return team?.get(Knowledge.TYPE) ?: Knowledge.EMPTY
    }

    @JvmStatic
    fun knows(player: Player, category: Identifier, id: Identifier): Boolean = of(player).knows(category, id)

    /**
     * Teaches [team] [id] and posts [KnowledgeLearnedEvent].
     *
     * @return False if the team already knew it, or does not exist.
     */
    @JvmStatic
    fun learn(server: MinecraftServer, team: UUID, category: Identifier, id: Identifier): Boolean {
        if (!change(team) { it.learn(category, id) }) return false
        NeoForge.EVENT_BUS.post(KnowledgeLearnedEvent(server, team, category, id))
        return true
    }

    /** @return False if there was nothing to forget. */
    @JvmStatic
    fun forget(team: UUID, category: Identifier, id: Identifier): Boolean = change(team) { it.forget(category, id) }

    /** Adds [by] to how often [team] has counted [id], known or not. */
    @JvmStatic
    @JvmOverloads
    fun count(team: UUID, category: Identifier, id: Identifier, by: Int = 1): Boolean = change(team) { it.counted(category, id, by) }

    private fun change(team: UUID, change: (Knowledge) -> Knowledge): Boolean {
        val current = ItszuLib.TEAMS.state.team(team)?.get(Knowledge.TYPE) ?: return false
        val updated = change(current)
        if (updated == current) return false
        ItszuLib.TEAMS.change { state -> state.update(team, Knowledge.TYPE) { updated } }
        return true
    }
}

/** Posted on the game bus (server thread) after a team learns something for the first time ([TeamKnowledge.learn]). */
class KnowledgeLearnedEvent(val server: MinecraftServer, val team: UUID, val category: Identifier, val id: Identifier) : Event()
