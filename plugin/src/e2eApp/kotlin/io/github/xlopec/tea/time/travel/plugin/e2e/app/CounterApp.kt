package io.github.xlopec.tea.time.travel.plugin.e2e.app

import io.github.xlopec.tea.core.Initializer
import io.github.xlopec.tea.core.noCommand
import io.github.xlopec.tea.time.travel.component.Component
import io.github.xlopec.tea.time.travel.gson.GsonSerializer
import io.github.xlopec.tea.time.travel.protocol.ComponentId
import io.ktor.http.Url
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.system.exitProcess

data class CounterState(
    val value: Int,
)

sealed interface CounterMessage

data class Add(
    val amount: Int,
) : CounterMessage

data class CounterCommand(
    val name: String,
)

// Protocol with the e2e test: reads "add <n>" lines from stdin, prints "ready" once it accepts input,
// "input" once a line is handed to the component and "state <n>" for every snapshot. Exits when stdin is closed
fun main(
    args: Array<String>,
): Unit = runBlocking(Dispatchers.Default) {
    val input = MutableSharedFlow<CounterMessage>()
    val app = Component<CounterMessage, CounterState, CounterCommand, _>(
        id = ComponentId("counter"),
        initializer = Initializer(CounterState(0)),
        resolver = { snapshots -> contextOf<CoroutineScope>().launch { snapshots.collect() } },
        updater = { m, s -> CounterState(s.value + (m as Add).amount).noCommand() },
        scope = this,
        url = Url("http://localhost:${args.single()}"),
        jsonSerializer = @Suppress("DEPRECATION") GsonSerializer(),
    )

    launch { app(input).collect { snapshot -> println("state ${snapshot.currentState.value}") } }
    input.subscriptionCount.first { it > 0 }
    println("ready")

    while (true) {
        val line = withContext(Dispatchers.IO) { readlnOrNull() } ?: exitProcess(0)
        input.emit(Add(line.removePrefix("add ").toInt()))
        println("input")
    }
}
