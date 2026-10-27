package io.github.xlopec.tea.time.travel.plugin.feature.server

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.google.gson.JsonSerializationContext
import com.google.gson.JsonSerializer
import io.github.xlopec.tea.time.travel.protocol.ClientMessage
import io.github.xlopec.tea.time.travel.protocol.ComponentId
import io.github.xlopec.tea.time.travel.protocol.JumpTo
import io.github.xlopec.tea.time.travel.protocol.NotifyClient
import io.github.xlopec.tea.time.travel.protocol.NotifyComponentAttached
import io.github.xlopec.tea.time.travel.protocol.NotifyComponentSnapshot
import io.github.xlopec.tea.time.travel.protocol.NotifyComponentSynced
import io.github.xlopec.tea.time.travel.protocol.NotifyCursorMoved
import io.github.xlopec.tea.time.travel.protocol.NotifyRestarted
import io.github.xlopec.tea.time.travel.protocol.NotifyResumed
import io.github.xlopec.tea.time.travel.protocol.NotifySnapshotNotFound
import io.github.xlopec.tea.time.travel.protocol.ReplayMessage
import io.github.xlopec.tea.time.travel.protocol.RestartFrom
import io.github.xlopec.tea.time.travel.protocol.Resume
import io.github.xlopec.tea.time.travel.protocol.ServerMessage
import io.github.xlopec.tea.time.travel.protocol.SnapshotId
import io.github.xlopec.tea.time.travel.protocol.SyncedSnapshot
import java.lang.reflect.Type
import kotlin.uuid.Uuid

// reads and writes packets in the wire format the protocol fixtures pin
internal fun PacketGson(): Gson =
    GsonBuilder()
        .serializeNulls()
        .registerTypeHierarchyAdapter(ServerMessage::class.java, ServerMessageAdapter)
        .registerTypeHierarchyAdapter(ClientMessage::class.java, ClientMessageAdapter)
        .registerTypeAdapter(Uuid::class.java, UUIDAdapter)
        .registerTypeAdapter(ComponentId::class.java, ComponentIdAdapter)
        .registerTypeAdapter(NotifyClient::class.java, NotifyClientAdapter)
        .create()

// the wire format names the type of the envelope too
internal object NotifyClientAdapter : JsonSerializer<NotifyClient<*>> {

    override fun serialize(
        src: NotifyClient<*>,
        typeOfSrc: Type?,
        context: JsonSerializationContext,
    ): JsonElement = JsonObject {
        add("id", context.serialize(src.id, Uuid::class.java))
        add("component", context.serialize(src.component, ComponentId::class.java))
        add("message", context.serialize(src.message, ClientMessage::class.java))
        addProperty("@type", NotifyClient::class.java.name)
    }
}

internal object UUIDAdapter : JsonSerializer<Uuid>, JsonDeserializer<Uuid> {

    override fun serialize(
        src: Uuid,
        typeOfSrc: Type?,
        context: JsonSerializationContext,
    ): JsonElement = JsonPrimitive(src.toString())

    override fun deserialize(
        json: JsonElement,
        typeOfT: Type?,
        context: JsonDeserializationContext,
    ): Uuid = Uuid.parse(json.asString)
}

internal object ComponentIdAdapter : JsonSerializer<ComponentId>, JsonDeserializer<ComponentId> {

    override fun serialize(
        src: ComponentId,
        typeOfSrc: Type?,
        context: JsonSerializationContext,
    ): JsonElement = JsonPrimitive(src.value)

    override fun deserialize(
        json: JsonElement,
        typeOfT: Type?,
        context: JsonDeserializationContext,
    ): ComponentId =
        ComponentId(json.asString)
}

internal object ServerMessageAdapter : JsonSerializer<ServerMessage<JsonElement>>,
    JsonDeserializer<ServerMessage<JsonElement>> {

    override fun serialize(
        src: ServerMessage<JsonElement>,
        typeOfSrc: Type?,
        context: JsonSerializationContext,
    ): JsonElement {

        val tree: JsonObject = when (src) {
            is NotifyComponentSnapshot -> src.toJsonElement()
            is NotifyComponentAttached -> src.toJsonElement()
            is NotifyCursorMoved -> JsonObject { addProperty("id", src.id.value.toString()) }
            is NotifyResumed -> JsonObject { addProperty("id", src.id.value.toString()) }
            is NotifyRestarted -> JsonObject { addProperty("id", src.id.value.toString()) }
            is NotifyComponentSynced -> src.toJsonElement()
            is NotifySnapshotNotFound -> JsonObject { addProperty("id", src.id.value.toString()) }
        }

        tree.addProperty("@type", src::class.java.name)

        return tree
    }

    override fun deserialize(
        json: JsonElement,
        typeOfT: Type?,
        context: JsonDeserializationContext,
    ): ServerMessage<JsonElement> = json.asJsonObject.let { obj ->

        when (obj["@type"].asString) {
            NotifyComponentSnapshot::class.java.name -> json.asNotifyComponentSnapshot()
            NotifyComponentAttached::class.java.name -> json.asNotifyComponentAttached()
            NotifyCursorMoved::class.java.name -> NotifyCursorMoved(json.asSnapshotId())
            NotifyResumed::class.java.name -> NotifyResumed(json.asSnapshotId())
            NotifyRestarted::class.java.name -> NotifyRestarted(json.asSnapshotId())
            NotifyComponentSynced::class.java.name -> json.asNotifyComponentSynced()
            NotifySnapshotNotFound::class.java.name -> NotifySnapshotNotFound(json.asSnapshotId())

            else -> error("unknown server message type, json\n\n$json\n")
        }
    }

    private fun NotifyComponentSnapshot<JsonElement>.toJsonElement() =
        JsonObject {
            addProperty("id", id.value.toString())
            add("message", message)
            add("oldState", oldState)
            add("newState", newState)
            add("commands", commands.toJsonArray())
        }

    private fun JsonElement.asNotifyComponentSnapshot() =
        NotifyComponentSnapshot(
            asSnapshotId(),
            asJsonObject["message"],
            asJsonObject["oldState"],
            asJsonObject["newState"],
            asJsonObject["commands"].asJsonArray.toJsonElementSet(),
        )

    private fun NotifyComponentSynced<JsonElement>.toJsonElement(): JsonObject = JsonObject {
        addProperty("protocolVersion", protocolVersion)
        add(
            "snapshots",
            JsonArray(snapshots.size).apply {
                snapshots.forEach { snapshot ->
                    add(
                        JsonObject {
                            addProperty("id", snapshot.id.value.toString())
                            snapshot.message?.let { message -> add("message", message) }
                            add("state", snapshot.state)
                            add("commands", snapshot.commands.toJsonArray())
                        },
                    )
                }
            },
        )
        previewing?.let { id -> addProperty("previewing", id.value.toString()) }
    }

    private fun JsonElement.asNotifyComponentSynced() =
        NotifyComponentSynced(
            asJsonObject["protocolVersion"].asInt,
            asJsonObject["snapshots"].asJsonArray.map { snapshot ->
                SyncedSnapshot(
                    snapshot.asSnapshotId(),
                    snapshot.asJsonObject["message"]?.takeUnless(JsonElement::isJsonNull),
                    snapshot.asJsonObject["state"],
                    snapshot.asJsonObject["commands"].asJsonArray.toJsonElementSet(),
                )
            },
            asJsonObject["previewing"]?.takeUnless(JsonElement::isJsonNull)?.let { id -> SnapshotId(Uuid.parse(id.asString)) },
        )

    private fun NotifyComponentAttached<JsonElement>.toJsonElement(): JsonObject = JsonObject {
        addProperty("id", id.value.toString())
        addProperty("protocolVersion", protocolVersion)
        add("state", state)
        add("commands", commands.toJsonArray())
    }

    private fun JsonElement.asNotifyComponentAttached() =
        NotifyComponentAttached(
            asSnapshotId(),
            asJsonObject["protocolVersion"].asInt,
            asJsonObject["state"],
            asJsonObject["commands"].asJsonArray.toJsonElementSet(),
        )
}

internal object ClientMessageAdapter : JsonSerializer<ClientMessage<JsonElement>>,
    JsonDeserializer<ClientMessage<JsonElement>> {

    override fun serialize(
        src: ClientMessage<JsonElement>,
        typeOfSrc: Type?,
        context: JsonSerializationContext,
    ): JsonElement {

        val tree: JsonObject = when (src) {
            is JumpTo -> JsonObject { addProperty("id", src.id.value.toString()) }
            Resume -> JsonObject {}
            is RestartFrom -> JsonObject {
                addProperty("id", src.id.value.toString())
                addProperty("rerunCommands", src.rerunCommands)
            }
            is ReplayMessage -> JsonObject { addProperty("id", src.id.value.toString()) }
        }

        tree.addProperty("@type", src::class.java.name)

        return tree
    }

    override fun deserialize(
        json: JsonElement,
        typeOfT: Type?,
        context: JsonDeserializationContext,
    ): ClientMessage<JsonElement> = json.asJsonObject.let { obj ->

        when (obj["@type"].asString) {
            JumpTo::class.java.name -> JumpTo(json.asSnapshotId())
            Resume::class.java.name -> Resume
            RestartFrom::class.java.name -> RestartFrom(json.asSnapshotId(), json.asJsonObject["rerunCommands"].asBoolean)
            ReplayMessage::class.java.name -> ReplayMessage(json.asSnapshotId())
            else -> error("unknown server message type, json\n\n$json\n")
        }
    }
}

private fun JsonElement.asSnapshotId() = SnapshotId(Uuid.parse(asJsonObject["id"].asString))

private inline fun JsonObject(
    builder: JsonObject.() -> Unit,
): JsonObject = JsonObject().apply(builder)

private fun Set<JsonElement>.toJsonArray() = JsonArray(size).apply { this@toJsonArray.forEach(::add) }

private fun JsonArray.toJsonElementSet(): Set<JsonElement> = mapTo(HashSet(size())) { it }
