package io.github.xlopec.tea.time.travel.plugin.feature.server

import com.google.gson.JsonElement
import io.github.xlopec.tea.time.travel.gson.Gson
import io.github.xlopec.tea.time.travel.plugin.feature.notification.ComponentAttached
import io.github.xlopec.tea.time.travel.plugin.feature.settings.Host
import io.github.xlopec.tea.time.travel.plugin.feature.settings.Port
import io.github.xlopec.tea.time.travel.plugin.feature.settings.ServerAddress
import io.github.xlopec.tea.time.travel.plugin.integration.Message
import io.github.xlopec.tea.time.travel.protocol.ComponentId
import io.github.xlopec.tea.time.travel.protocol.NotifyClient
import io.github.xlopec.tea.time.travel.protocol.NotifyComponentAttached
import io.github.xlopec.tea.time.travel.protocol.NotifyServer
import io.github.xlopec.tea.time.travel.protocol.ProtocolVersion
import io.github.xlopec.tea.time.travel.protocol.ReplayMessage
import io.github.xlopec.tea.time.travel.protocol.SnapshotId
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import java.net.ServerSocket
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

private data class TestState(val value: Int)

@RunWith(JUnit4::class)
internal class KtorServerTest {

    @Suppress("DEPRECATION")
    private val gson = Gson()

    @Test
    fun `test server exchanges packets with a client over websocket`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val events = MutableSharedFlow<Message>(replay = 1)
        val calls = MutableSharedFlow<RemoteCall>()
        val server = KtorServer(ServerAddress(Host.newOrNull("localhost")!!, Port(port)), events, calls, gson)
        val client = HttpClient(CIO) { install(WebSockets) }
        val componentId = ComponentId("test")

        server.start()

        try {
            withTimeout(10.seconds) {
                client.webSocket(host = "localhost", port = port, path = "/") {
                    val attached = NotifyServer(
                        Uuid.random(),
                        componentId,
                        NotifyComponentAttached(SnapshotId(Uuid.random()), ProtocolVersion, gson.toJsonTree(TestState(1)), setOf()),
                    )
                    send(Frame.Text(gson.toJson(attached)))

                    val event = events.first()

                    assertIs<ComponentAttached>(event, "unexpected event $event")
                    assertEquals(componentId, event.id)

                    val message = ReplayMessage(SnapshotId(Uuid.random()))
                    calls.subscriptionCount.first { it > 0 }
                    server(componentId, message)

                    val json = (incoming.receive() as Frame.Text).readText()
                    val received = gson.fromJson<NotifyClient<JsonElement>>(json, NotifyClient::class.java)

                    assertEquals(componentId, received.component)
                    assertEquals(message, received.message)
                }
            }
        } finally {
            client.close()
            server.stop()
        }
    }
}
