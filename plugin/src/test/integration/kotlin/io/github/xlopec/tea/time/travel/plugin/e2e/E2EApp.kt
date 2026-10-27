package io.github.xlopec.tea.time.travel.plugin.e2e

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.update

// Runs src/e2eApp CounterApp in a separate JVM, see its main for the stdin/stdout protocol
internal class E2EApp(
    port: Int,
) : AutoCloseable {

    private val process = ProcessBuilder(
        File(System.getProperty("java.home"), "bin/java").path,
        "-cp",
        requireNotNull(System.getProperty("e2e.app.classpath")) { "e2e.app.classpath isn't set, run tests via Gradle" },
        "io.github.xlopec.tea.time.travel.plugin.e2e.app.CounterAppKt",
        port.toString(),
    ).redirectErrorStream(true).start()

    private val stdin = process.outputStream.bufferedWriter()
    private val ready = MutableStateFlow(false)
    private val state = MutableStateFlow<Int?>(null)
    private val inputs = MutableStateFlow(0)
    private val log = StringBuffer()

    init {
        thread(isDaemon = true, name = "e2e-app-output") {
            process.inputStream.bufferedReader().forEachLine { line ->
                log.appendLine(line)
                when {
                    line == "ready" -> ready.value = true
                    line == "input" -> inputs.update { it + 1 }
                    line.startsWith("state ") -> state.value = line.removePrefix("state ").toInt()
                }
            }
        }
    }

    // the whole app output, helps to understand failures
    val output: String
        get() = log.toString()

    suspend fun awaitReady() {
        ready.first { it }
    }

    suspend fun awaitState(
        value: Int,
    ) {
        state.first { it == value }
    }

    // returns once the app handed the message to its component
    suspend fun add(
        amount: Int,
    ) {
        val handed = inputs.value

        stdin.write("add $amount\n")
        stdin.flush()
        inputs.first { it > handed }
    }

    override fun close() {
        process.destroy()
        process.waitFor(5, TimeUnit.SECONDS)
    }
}
