package io.github.xlopec.tea.time.travel.plugin.feature.server

import com.google.gson.JsonElement
import io.github.xlopec.tea.time.travel.protocol.ClientMessage
import io.github.xlopec.tea.time.travel.protocol.ComponentId
import kotlin.uuid.Uuid

data class RemoteCall(
    val callId: Uuid,
    val component: ComponentId,
    val message: ClientMessage<JsonElement>,
)
