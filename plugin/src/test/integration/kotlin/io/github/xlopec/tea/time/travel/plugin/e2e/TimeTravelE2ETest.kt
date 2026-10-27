package io.github.xlopec.tea.time.travel.plugin.e2e

import com.google.gson.internal.LazilyParsedNumber
import io.github.xlopec.tea.core.Initializer
import io.github.xlopec.tea.time.travel.plugin.environment.SimpleTestNotificationResolver
import io.github.xlopec.tea.time.travel.plugin.environment.SimpleTestStorageResolver
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.ApplyMessage
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.ApplyState
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.PreviewSnapshot
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.RemoveComponent
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.RestartFromSnapshot
import io.github.xlopec.tea.time.travel.plugin.feature.component.integration.ResumeLive
import io.github.xlopec.tea.time.travel.plugin.feature.notification.NotificationResolver
import io.github.xlopec.tea.time.travel.plugin.feature.server.ServerCommandResolver
import io.github.xlopec.tea.time.travel.plugin.feature.server.StartServer
import io.github.xlopec.tea.time.travel.plugin.feature.server.StopServer
import io.github.xlopec.tea.time.travel.plugin.feature.settings.Settings
import io.github.xlopec.tea.time.travel.plugin.feature.settings.ValidatedHost
import io.github.xlopec.tea.time.travel.plugin.feature.settings.ValidatedPort
import io.github.xlopec.tea.time.travel.plugin.feature.storage.StorageResolver
import io.github.xlopec.tea.time.travel.plugin.integration.AppResolver
import io.github.xlopec.tea.time.travel.plugin.integration.AppUpdater
import io.github.xlopec.tea.time.travel.plugin.integration.Environment
import io.github.xlopec.tea.time.travel.plugin.integration.Message
import io.github.xlopec.tea.time.travel.plugin.integration.PluginComponent
import io.github.xlopec.tea.time.travel.plugin.model.DebuggableComponent
import io.github.xlopec.tea.time.travel.plugin.model.NumberWrapper
import io.github.xlopec.tea.time.travel.plugin.model.OriginalSnapshot
import io.github.xlopec.tea.time.travel.plugin.model.Property
import io.github.xlopec.tea.time.travel.plugin.model.Ref
import io.github.xlopec.tea.time.travel.plugin.model.State
import io.github.xlopec.tea.time.travel.plugin.model.Type
import io.github.xlopec.tea.time.travel.plugin.model.Value
import io.github.xlopec.tea.time.travel.plugin.model.isStarted
import io.github.xlopec.tea.time.travel.protocol.ComponentId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import java.net.ServerSocket
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

// Runs a real debuggable app (src/e2eApp) in its own JVM against the real plugin over a websocket.
// Assertions are about user-visible behaviour, so they must survive changes of the underlying protocol
internal class TimeTravelE2ETest {

    private val port = ServerSocket(0).use { it.localPort }
    private val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val serverEvents = MutableSharedFlow<Message>()
    private val pluginInput = MutableSharedFlow<Message>()
    private val pluginState = MutableStateFlow<State?>(null)
    private var app: E2EApp? = null

    @After
    fun tearDown() = runBlocking {
        app?.close()
        if (pluginState.value?.isStarted == true) {
            pluginInput.emit(StopServer)
            withTimeout(TestTimeout) { pluginState.filterNotNull().first { !it.isStarted } }
        }
        pluginScope.cancel()
    }

    @Test
    fun `app attaches and plugin shows its initial state`() = e2e {
        val component = awaitComponent { it.snapshots.size == 1 }

        assertEquals(counter(0), component.state)
    }

    @Test
    fun `app messages appear in plugin as ordered snapshots`() = e2e { app ->
        awaitComponent { it.snapshots.size == 1 }
        app.add(1)
        app.add(2)

        val snapshots = awaitComponent { it.snapshots.size == 3 }.snapshots

        assertEquals(listOf(null, add(1), add(2)), snapshots.map(OriginalSnapshot::message))
        assertEquals(listOf(counter(0), counter(1), counter(3)), snapshots.map(OriginalSnapshot::state))
    }

    @Test
    fun `replaying a message from plugin changes app state`() = e2e { app ->
        awaitComponent { it.snapshots.size == 1 }
        app.add(2)
        val added = awaitComponent { it.snapshots.size == 2 }.snapshots.last()

        pluginInput.emit(ApplyMessage(AppId, added.meta.id))

        app.awaitState(4)
        assertEquals(counter(4), awaitComponent { it.snapshots.size == 3 }.state)
    }

    @Test
    fun `rewinding to a snapshot puts app into that snapshot's state`() = e2e { app ->
        awaitComponent { it.snapshots.size == 1 }
        app.add(1)
        app.add(2)
        val first = awaitComponent { it.snapshots.size == 3 }.snapshots[1]
        app.awaitState(3)

        pluginInput.emit(ApplyState(AppId, first.meta.id))

        app.awaitState(1)
    }

    @Test
    fun `previewing a snapshot shows its state in app`() = e2e { app ->
        awaitComponent { it.snapshots.size == 1 }
        app.add(1)
        app.add(2)
        val first = awaitComponent { it.snapshots.size == 3 }.snapshots[1]
        app.awaitState(3)

        pluginInput.emit(PreviewSnapshot(AppId, first.meta.id))

        app.awaitState(1)
        awaitComponent { it.previewing == first.meta.id }
    }

    @Test
    fun `app input is ignored while previewing and resuming returns app to its live state`() = e2e { app ->
        awaitComponent { it.snapshots.size == 1 }
        app.add(1)
        app.add(2)
        val first = awaitComponent { it.snapshots.size == 3 }.snapshots[1]
        pluginInput.emit(PreviewSnapshot(AppId, first.meta.id))
        awaitComponent { it.previewing == first.meta.id }
        app.add(5)

        pluginInput.emit(ResumeLive(AppId))

        app.awaitState(3)
        awaitComponent { it.previewing == null }
        app.add(10)
        val snapshots = awaitComponent { it.snapshots.size == 4 }.snapshots
        assertEquals(listOf(null, add(1), add(2), add(10)), snapshots.map(OriginalSnapshot::message))
        app.awaitState(13)
    }

    @Test
    fun `replaying a message while previewing resumes and applies it to the live state`() = e2e { app ->
        awaitComponent { it.snapshots.size == 1 }
        app.add(1)
        app.add(2)
        val (first, second) = awaitComponent { it.snapshots.size == 3 }.snapshots.drop(1)
        pluginInput.emit(PreviewSnapshot(AppId, first.meta.id))
        app.awaitState(1)

        pluginInput.emit(ApplyMessage(AppId, second.meta.id))

        app.awaitState(5)
        assertEquals(counter(5), awaitComponent { it.snapshots.size == 4 && it.previewing == null }.state)
    }

    @Test
    fun `restarting from a snapshot drops the snapshots after it and app continues from there`() = e2e { app ->
        awaitComponent { it.snapshots.size == 1 }
        app.add(1)
        app.add(2)
        val first = awaitComponent { it.snapshots.size == 3 }.snapshots[1]
        app.awaitState(3)

        pluginInput.emit(RestartFromSnapshot(AppId, first.meta.id, rerunCommands = false))

        app.awaitState(1)
        assertEquals(listOf(counter(0), counter(1)), awaitComponent { it.snapshots.size == 2 }.snapshots.map(OriginalSnapshot::state))
        app.add(10)
        val snapshots = awaitComponent { it.snapshots.size == 3 }.snapshots
        assertEquals(listOf(null, add(1), add(10)), snapshots.map(OriginalSnapshot::message))
        app.awaitState(11)
    }

    @Test
    fun `app tells its history again when the plugin lost it`() = e2e { app ->
        awaitComponent { it.snapshots.size == 1 }
        app.add(1)
        app.add(2)
        awaitComponent { it.snapshots.size == 3 }
        pluginInput.emit(StopServer)
        pluginState.filterNotNull().first { !it.isStarted }
        pluginInput.emit(RemoveComponent(AppId))
        pluginState.filterNotNull().first { AppId !in it.debugger.components }

        pluginInput.emit(StartServer)

        val snapshots = awaitComponent { it.snapshots.size == 3 }.snapshots
        assertEquals(listOf(null, add(1), add(2)), snapshots.map(OriginalSnapshot::message))
        assertEquals(listOf(counter(0), counter(1), counter(3)), snapshots.map(OriginalSnapshot::state))
        app.add(3)
        assertEquals(counter(6), awaitComponent { it.snapshots.size == 4 }.state)
    }

    private fun e2e(
        block: suspend (E2EApp) -> Unit,
    ) = runBlocking {
        try {
            withTimeout(TestTimeout) {
                startPlugin()
                val app = E2EApp(port).also { app = it }
                app.awaitReady()
                block(app)
            }
        } catch (th: TimeoutCancellationException) {
            throw AssertionError("Timed out, app output:\n${app?.output}\nplugin state:\n${pluginState.value}", th)
        }
    }

    private suspend fun startPlugin() {
        val plugin = PluginComponent(PluginEnvironment(), Initializer(State(Settings(port))))

        pluginScope.launch { plugin(merge(pluginInput, serverEvents)).collect { pluginState.value = it.currentState } }
        // emissions without subscribers are dropped
        pluginInput.subscriptionCount.first { it > 0 }
        pluginInput.emit(StartServer)
        pluginState.filterNotNull().first { it.isStarted }
    }

    private suspend fun awaitComponent(
        predicate: (DebuggableComponent) -> Boolean,
    ): DebuggableComponent =
        pluginState.filterNotNull()
            .first { state -> state.debugger.components[AppId]?.let(predicate) == true }
            .debugger.components.getValue(AppId)

    private fun PluginEnvironment(): Environment = object : Environment,
        AppUpdater by AppUpdater(),
        StorageResolver by SimpleTestStorageResolver(),
        ServerCommandResolver by ServerCommandResolver(serverEvents),
        NotificationResolver by SimpleTestNotificationResolver(),
        AppResolver<Environment> by AppResolver(),
        CoroutineScope by pluginScope {}
}

private const val AppPackage = "io.github.xlopec.tea.time.travel.plugin.e2e.app"
private val AppId = ComponentId("counter")
private val TestTimeout = 30.seconds

private fun Settings(
    port: Int,
) = Settings(
    host = ValidatedHost("localhost"),
    port = ValidatedPort(port.toString()),
    isDetailedOutput = false,
    clearSnapshotsOnAttach = false,
)

private fun counter(
    value: Int,
): Value = Ref(Type.of("$AppPackage.CounterState"), Property("value", number(value)))

private fun add(
    amount: Int,
): Value = Ref(Type.of("$AppPackage.Add"), Property("amount", number(amount)))

private fun number(
    value: Int,
) = NumberWrapper(LazilyParsedNumber(value.toString()))
