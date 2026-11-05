/*
 * Copyright (C) 2021. Maksym Oliinyk.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:Suppress("FunctionName")

package io.github.xlopec.tea.time.travel.plugin.feature.server

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import io.github.xlopec.tea.time.travel.plugin.feature.notification.AppendSnapshot
import io.github.xlopec.tea.time.travel.plugin.feature.notification.ComponentAttached
import io.github.xlopec.tea.time.travel.plugin.feature.notification.ComponentSynced
import io.github.xlopec.tea.time.travel.plugin.feature.notification.CursorMoved
import io.github.xlopec.tea.time.travel.plugin.feature.notification.OperationException
import io.github.xlopec.tea.time.travel.plugin.feature.notification.Restarted
import io.github.xlopec.tea.time.travel.plugin.feature.notification.Resumed
import io.github.xlopec.tea.time.travel.plugin.feature.notification.SnapshotNotFound
import io.github.xlopec.tea.time.travel.plugin.feature.settings.ServerAddress
import io.github.xlopec.tea.time.travel.plugin.integration.IncompatibleClientException
import io.github.xlopec.tea.time.travel.plugin.integration.Message
import io.github.xlopec.tea.time.travel.plugin.integration.PacketDecodeException
import io.github.xlopec.tea.time.travel.plugin.model.OriginalSnapshot
import io.github.xlopec.tea.time.travel.plugin.model.Server
import io.github.xlopec.tea.time.travel.plugin.model.SnapshotId
import io.github.xlopec.tea.time.travel.plugin.model.SnapshotMeta
import io.github.xlopec.tea.time.travel.protocol.ClientMessage
import io.github.xlopec.tea.time.travel.protocol.ComponentId
import io.github.xlopec.tea.time.travel.protocol.NotifyClient
import io.github.xlopec.tea.time.travel.protocol.NotifyComponentAttached
import io.github.xlopec.tea.time.travel.protocol.NotifyComponentSnapshot
import io.github.xlopec.tea.time.travel.protocol.NotifyComponentSynced
import io.github.xlopec.tea.time.travel.protocol.NotifyCursorMoved
import io.github.xlopec.tea.time.travel.protocol.NotifyRestarted
import io.github.xlopec.tea.time.travel.protocol.NotifyResumed
import io.github.xlopec.tea.time.travel.protocol.NotifyServer
import io.github.xlopec.tea.time.travel.protocol.NotifySnapshotNotFound
import io.github.xlopec.tea.time.travel.protocol.ProtocolVersion
import io.github.xlopec.tea.time.travel.protocol.SnapshotId as ProtocolSnapshotId
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.plugins.calllogging.*
import io.ktor.server.plugins.conditionalheaders.*
import io.ktor.server.request.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import io.ktor.websocket.CloseReason
import io.ktor.websocket.close
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.event.Level
import java.time.LocalDateTime.now
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

class KtorServer(
    override val address: ServerAddress,
    private val events: MutableSharedFlow<Message>,
    private val calls: MutableSharedFlow<RemoteCall> = MutableSharedFlow(),
    private val gson: Gson = PacketGson(),
) : Server {

    private val server = ServerEngine(address, events, calls, gson)

    fun start() {
        server.start()
    }

    override suspend operator fun invoke(
        component: ComponentId,
        message: ClientMessage<JsonElement>,
    ) = calls.emit(RemoteCall(Uuid.random(), component, message))

    override suspend fun stop() =
        withContext(IO) {
            server.stop(1, 1)
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as KtorServer

        if (address != other.address) return false

        return true
    }

    override fun hashCode(): Int {
        return address.hashCode()
    }
}

private fun ServerEngine(
    address: ServerAddress,
    events: MutableSharedFlow<Message>,
    calls: MutableSharedFlow<RemoteCall>,
    gson: Gson
): EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration> =
    embeddedServer(
        CIO,
        host = address.host.value,
        port = address.port.value
    ) {

        install(CallLogging) {
            // colors make it install jansi, which replaces System.out of the whole IDE
            disableDefaultColors()
            level = Level.INFO
            filter { call -> call.request.path().startsWith("/") }
        }

        install(ConditionalHeaders)

        install(WebSockets) {
            pingPeriod = 10.seconds
            timeout = 5.seconds
        }

        routing {

            webSocket("/") {

                launch {
                    calls.collect { call -> outgoing.processOutgoingCall(call, gson) }
                }

                for (frame in incoming) {
                    val incompatible = (frame as? Frame.Text)?.readText()?.let(::incompatibleClientOrNull)

                    if (incompatible != null) {
                        events.emit(OperationException(incompatible))
                        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Incompatible protocol version"))
                        break
                    }

                    if (frame is Frame.Text) {
                        processIncomingFrame(frame, events, gson)
                    }
                }
            }
        }
    }

private suspend fun SendChannel<Frame>.processOutgoingCall(
    remoteCall: RemoteCall,
    gson: Gson
) {
    val json = gson.toJson(NotifyClient(remoteCall.callId, remoteCall.component, remoteCall.message))

    send(Frame.Text(json))
}

// Checked before decoding, a client speaking another protocol version may send packets the decoder can't read.
// Clients that don't tell their version speak protocol v1
// packets a component starts a session with, they tell the protocol version it talks
private val VersionedPackets = setOf(NotifyComponentAttached::class.java.name, NotifyComponentSynced::class.java.name)

private fun incompatibleClientOrNull(
    json: String,
): IncompatibleClientException? {
    val packet = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return null
    val payload = packet.getAsJsonObject("payload")?.takeIf { it["@type"]?.asString in VersionedPackets } ?: return null
    val version = payload["protocolVersion"]?.asInt ?: 1

    return if (version == ProtocolVersion) {
        null
    } else {
        IncompatibleClientException(
            "Component \"${packet["componentId"]?.asString}\" speaks protocol version $version, but the plugin speaks " +
                "$ProtocolVersion. Update the tea-time-travel library or the plugin, so they match",
        )
    }
}

private suspend fun processIncomingFrame(
    frame: Frame.Text,
    events: MutableSharedFlow<Message>,
    gson: Gson
) =
    withContext(IO) {
        try {
            val json = frame.readText()
            val packet = gson.fromJson<NotifyServer<JsonElement>>(json, NotifyServer::class.java)

            when (val message = packet.payload) {
                is NotifyComponentSnapshot -> events.emit(
                    message.toNotification(packet.componentId, SnapshotMeta(message.id)),
                )

                is NotifyComponentAttached -> events.emit(
                    message.toNotification(packet.componentId, SnapshotMeta(message.id)),
                )

                is NotifyCursorMoved -> events.emit(CursorMoved(packet.componentId, SnapshotId(message.id.value)))
                is NotifyResumed -> events.emit(Resumed(packet.componentId, SnapshotId(message.id.value)))
                is NotifyRestarted -> events.emit(Restarted(packet.componentId, SnapshotId(message.id.value)))
                is NotifyComponentSynced -> events.emit(message.toNotification(packet.componentId))
                is NotifySnapshotNotFound -> events.emit(SnapshotNotFound(packet.componentId, SnapshotId(message.id.value)))
            }
        } catch (e: Throwable) {
            events.emit(OperationException(PacketDecodeException("Couldn't decode client packet", e)))
        }
    }

private fun NotifyComponentSnapshot<JsonElement>.toNotification(
    componentId: ComponentId,
    meta: SnapshotMeta
) = AppendSnapshot(
    componentId,
    meta,
    message.asJsonObject.toValue(),
    oldState.asJsonObject.toValue(),
    newState.asJsonObject.toValue(),
    commands.toCollectionWrapper(),
)

private fun NotifyComponentSynced<JsonElement>.toNotification(
    componentId: ComponentId,
) = ComponentSynced(
    componentId,
    snapshots.map { snapshot ->
        OriginalSnapshot(
            SnapshotMeta(snapshot.id),
            snapshot.message?.toValue(),
            snapshot.state.toValue(),
            snapshot.commands.toCollectionWrapper(),
        )
    },
    previewing?.let { id -> SnapshotId(id.value) },
)

private fun NotifyComponentAttached<JsonElement>.toNotification(
    id: ComponentId,
    meta: SnapshotMeta
) = ComponentAttached(id, meta, state.asJsonObject.toValue(), commands.toCollectionWrapper())

// snapshot ids are assigned by the client, so the plugin and the client refer to the same snapshot
private fun SnapshotMeta(
    id: ProtocolSnapshotId,
) = SnapshotMeta(SnapshotId(id.value), now())
