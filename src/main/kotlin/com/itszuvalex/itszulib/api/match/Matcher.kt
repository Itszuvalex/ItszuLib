package com.itszuvalex.itszulib.api.match

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.DefaultedRegistry
import net.minecraft.core.Holder
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.EntityType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.TagsUpdatedEvent
import java.util.concurrent.ConcurrentHashMap

/**
 * Which blocks, entity types and items a datapack entry is about, each by id or by tag. Ids are plain identifiers, so an
 * entry may name content of a mod that is not installed; [problems] reports the ids nothing is registered under.
 * Look entries up by what they match with a [MatcherIndex].
 */
data class Matcher @JvmOverloads constructor(
    val blocks: List<Identifier> = emptyList(),
    val blockTags: List<Identifier> = emptyList(),
    val entities: List<Identifier> = emptyList(),
    val entityTags: List<Identifier> = emptyList(),
    val items: List<Identifier> = emptyList(),
    val itemTags: List<Identifier> = emptyList(),
) {
    val isEmpty: Boolean
        get() = blocks.isEmpty() && blockTags.isEmpty() && entities.isEmpty() && entityTags.isEmpty() && items.isEmpty() && itemTags.isEmpty()

    /** Matches nothing, or names a block, entity type or item that does not exist. Needs the built-in registries. */
    fun problems(): List<String> = buildList {
        if (isEmpty) add("matches nothing")
        for (id in blocks) if (!BuiltInRegistries.BLOCK.containsKey(id)) add("unknown block $id")
        for (id in entities) if (!BuiltInRegistries.ENTITY_TYPE.containsKey(id)) add("unknown entity type $id")
        for (id in items) if (!BuiltInRegistries.ITEM.containsKey(id)) add("unknown item $id")
    }

    companion object {
        @JvmField
        val EMPTY = Matcher()

        @JvmField
        val CODEC: Codec<Matcher> = RecordCodecBuilder.create { i ->
            fun ids(name: String, get: (Matcher) -> List<Identifier>) = Identifier.CODEC.listOf().optionalFieldOf(name, emptyList()).forGetter(get)
            i.group(
                ids("blocks", Matcher::blocks),
                ids("block_tags", Matcher::blockTags),
                ids("entities", Matcher::entities),
                ids("entity_tags", Matcher::entityTags),
                ids("items", Matcher::items),
                ids("item_tags", Matcher::itemTags),
            ).apply(i, ::Matcher)
        }
    }
}

/**
 * The lookup rule for one kind of thing, by id and tag ids only: an entry naming a thing directly beats one naming a tag
 * it has, and among equals the lowest entry id wins. Pure.
 */
class MatchTable(direct: Map<Identifier, Collection<Identifier>>, tagged: Map<Identifier, Collection<Identifier>>) {
    private val direct = direct.mapValues { it.value.distinct().sorted() }
    private val tagged = tagged.mapValues { it.value.distinct().sorted() }

    /** Every entry that matches [thing] at the most specific level that has any, best first. */
    fun candidates(thing: Identifier, tags: Collection<Identifier>): List<Identifier> =
        direct[thing] ?: tags.flatMapTo(sortedSetOf()) { tagged[it].orEmpty() }.toList()

    fun find(thing: Identifier, tags: Collection<Identifier>): Identifier? = candidates(thing, tags).firstOrNull()

    /** Things (with their tags) that several entries match equally well: each such set of entries, and what they tie on. */
    fun ties(things: Map<Identifier, Collection<Identifier>>): Map<List<Identifier>, List<Identifier>> =
        things.keys.sorted().groupBy { candidates(it, things.getValue(it)) }.filterKeys { it.size > 1 }
}

/**
 * Finds which of [entries] is about a block, an entity type or an item, the most specific first ([MatchTable]). Answers
 * are remembered per block, entity type and item until tags are reloaded, so asking is cheap enough for every
 * position of an area scan. Usable from any thread.
 */
class MatcherIndex<E : Any>(private val entries: Map<Identifier, E>, matcher: (E) -> Matcher) {
    data class Match<E>(val id: Identifier, val entry: E)

    private inner class Kind<T : Any>(private val registry: DefaultedRegistry<T>, private val name: String, private val table: MatchTable) {
        /** What was looked up under one set of tags ([generation]); null answers are stored as [NONE]. */
        private inner class Memo(val generation: Int) {
            val found = ConcurrentHashMap<T, Any>()
        }

        @Volatile
        private var memo = Memo(tagGeneration)

        private fun tags(holder: Holder<T>): List<Identifier> = holder.tags().map { it.location() }.toList()

        fun find(thing: T): Match<E>? {
            // Read before looking tags up: an answer found while tags change goes to the memo that is about to be dropped.
            val generation = tagGeneration
            val current = memo.takeIf { it.generation == generation } ?: Memo(generation).also { memo = it }
            val found = current.found.computeIfAbsent(thing) {
                table.find(registry.getKey(thing), tags(registry.wrapAsHolder(thing)))?.let { Match(it, entries.getValue(it)) } ?: NONE
            }
            @Suppress("UNCHECKED_CAST")
            return if (found === NONE) null else found as Match<E>
        }

        fun ties(): List<String> = table.ties(registry.associate { registry.getKey(it) to tags(registry.wrapAsHolder(it)) })
            .map { (tied, things) ->
                val shown = things.take(MAX_SHOWN).joinToString() + if (things.size > MAX_SHOWN) " and ${things.size - MAX_SHOWN} more" else ""
                "${tied.joinToString(" and ")} match the same $name equally well ($shown); ${tied.first()} is used"
            }
    }

    private fun table(matcher: (E) -> Matcher, direct: (Matcher) -> List<Identifier>, tagged: (Matcher) -> List<Identifier>): MatchTable {
        fun invert(get: (Matcher) -> List<Identifier>) =
            entries.flatMap { (id, e) -> get(matcher(e)).map { it to id } }.groupBy({ it.first }, { it.second })
        return MatchTable(invert(direct), invert(tagged))
    }

    // Lazy: the tables are pure, the registries behind the kinds need a game.
    private val blocks by lazy { Kind(BuiltInRegistries.BLOCK, "blocks", table(matcher, Matcher::blocks, Matcher::blockTags)) }
    private val entities by lazy { Kind(BuiltInRegistries.ENTITY_TYPE, "entity types", table(matcher, Matcher::entities, Matcher::entityTags)) }
    private val items by lazy { Kind(BuiltInRegistries.ITEM, "items", table(matcher, Matcher::items, Matcher::itemTags)) }

    fun forBlock(state: BlockState): Match<E>? = blocks.find(state.block)

    fun forEntity(type: EntityType<*>): Match<E>? = entities.find(type)

    /** @return Null for an empty stack. */
    fun forItem(stack: ItemStack): Match<E>? = if (stack.isEmpty) null else items.find(stack.item)

    /**
     * Entries that match something equally well, so that only their ids decide between them: usually a mistake in the
     * data. Goes through every block, entity type and item with the current tags; meant for a check at server start.
     */
    fun ties(): List<String> = blocks.ties() + entities.ties() + items.ties()

    companion object {
        private val NONE = Any()
        private const val MAX_SHOWN = 3

        /** Counts tag loads: answers from an earlier generation are stale. */
        @Volatile
        private var tagGeneration = 0

        /** Called once by ItszuLib. */
        internal fun register() {
            NeoForge.EVENT_BUS.addListener { _: TagsUpdatedEvent -> synchronized(this) { tagGeneration++ } }
        }
    }
}
