package com.itszuvalex.itszulib.api.data

import com.mojang.logging.LogUtils
import com.mojang.serialization.Codec
import net.minecraft.core.Registry
import net.minecraft.core.RegistryAccess
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStartedEvent
import net.neoforged.neoforge.registries.DataPackRegistryEvent
import java.util.WeakHashMap

/**
 * A datapack registry of [T]s (`data/<ns>/<key's ns>/<key's path>/<id>.json`) read through a rules object [R]: an
 * immutable, preferably pure value built from the entries, which holds whatever is worked out from them (indexes,
 * layouts, lookups) and can be tested without a game. Keep one per registry, call [register] during mod construction and
 * read it with [of].
 *
 * @param networkCodec What clients are sent; null keeps the registry on the server.
 * @param rules Builds the rules from every entry, by id.
 * @param problems Mistakes in the data, logged as errors when a server starts. It gets the server's registries, so one
 * registry can check references into another; tags are bound by then.
 */
class DataRegistry<T : Any, R : Any> @JvmOverloads constructor(
    @JvmField val key: ResourceKey<Registry<T>>,
    private val codec: Codec<T>,
    private val networkCodec: Codec<T>? = codec,
    private val rules: (Map<Identifier, T>) -> R,
    private val problems: (R, RegistryAccess) -> List<String> = { _, _ -> emptyList() },
) {
    /** The rules of no entries. */
    val empty: R by lazy { rules(emptyMap()) }

    /**
     * Rules by registry instance. A single-player game has two at once (the server's and the client's synced copy), and
     * a new pair for each world.
     */
    private val cache = WeakHashMap<Registry<T>, R>()

    /** @param logName What the log calls this data in front of each problem, e.g. "Tech tree". */
    fun register(modBus: IEventBus, logName: String) {
        modBus.addListener { event: DataPackRegistryEvent.NewRegistry ->
            if (networkCodec == null) event.dataPackRegistry(key, codec) else event.dataPackRegistry(key, codec, networkCodec)
        }
        NeoForge.EVENT_BUS.addListener { event: ServerStartedEvent ->
            problems(event.server.registryAccess()).forEach { LOGGER.error("{}: {}", logName, it) }
        }
    }

    /** The rules of the entries in [access] (the server's, or a client level's), built once per registry; [empty] if it has no such registry. */
    fun of(access: RegistryAccess): R {
        val registry = access.lookup(key).orElse(null) ?: return empty
        return synchronized(cache) {
            cache.getOrPut(registry) { rules(registry.entrySet().associate { it.key.identifier() to it.value }) }
        }
    }

    /** Mistakes in the data in [access], as logged at server start. */
    fun problems(access: RegistryAccess): List<String> = problems(of(access), access)

    companion object {
        private val LOGGER = LogUtils.getLogger()
    }
}
