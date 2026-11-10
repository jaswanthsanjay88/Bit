package com.bit.ui.bitbot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * BitPlayground.kt: a demo screen. Delete it when you have wired BitController into the real chat.
 * Section 1 plays a fake agent run. Section 2 sets each phase by hand. Section 3 shows every raw expression.
 */

private suspend fun BitController.simulateReply() {
    onUserSend(); delay(900)
    onThinking(); delay(1200)
    onToolStart("web_search"); delay(1800)
    onToolStart("summarize"); delay(1500)
    repeat(26) { onToken(); delay(90) }
    delay(300)
    onDone()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BitPlayground() {
    val bit = rememberBitController()
    val scope = rememberCoroutineScope()
    var expression by remember { mutableStateOf(BitExpression.Neutral) }
    var cycle by remember { mutableStateOf(false) }

    LaunchedEffect(cycle) {
        if (!cycle) return@LaunchedEffect
        var i = 0
        while (true) {
            expression = BitExpression.values()[i % BitExpression.values().size]
            i++
            delay(1500)
        }
    }

    Surface(color = Color(0xFF0F0F12), modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. live agent run
            BitHeaderMascot(bit.phase, bit.level)
            BitStatusRow(bit.phase, bit.level)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scope.launch { bit.simulateReply() } }) { Text("Simulate reply") }
                Button(onClick = { bit.greet() }) { Text("Say hi") }
                Button(onClick = { bit.onError() }) { Text("Error") }
            }

            // 2. every phase
            Text("Phases", color = Color.White)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AgentPhase.values().forEach { p ->
                    FilterChip(selected = bit.phase == p, onClick = { bit.set(p) }, label = { Text(p.name) })
                }
            }

            // 3. every raw expression
            Text("Expressions", color = Color.White)
            BitBot(expression, Modifier.size(180.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = cycle, onCheckedChange = { cycle = it })
                Text("Auto-cycle", color = Color.White)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BitExpression.values().forEach { e ->
                    FilterChip(selected = e == expression, onClick = { cycle = false; expression = e }, label = { Text(e.name) })
                }
            }
        }
    }
}
