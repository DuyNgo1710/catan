package com.offline.catan

import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offline.catan.engine.CatanAi
import com.offline.catan.engine.CatanEngine
import com.offline.catan.model.BuildingType
import com.offline.catan.model.BuildMode
import com.offline.catan.model.CatanBoardBuilder
import com.offline.catan.model.CatanCosts
import com.offline.catan.model.DevCardType
import com.offline.catan.model.GamePhase
import com.offline.catan.model.GameState
import com.offline.catan.model.ResourceType
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                CatanApp()
            }
        }
    }
}

@Composable
private fun CatanApp() {
    var state by remember { mutableStateOf(CatanEngine.newGame()) }
    var buildMode by remember { mutableStateOf(BuildMode.NONE) }
    var showTradeDialog by remember { mutableStateOf(false) }
    var showDevDialog by remember { mutableStateOf(false) }
    var showPlentyDialog by remember { mutableStateOf(false) }
    var showMonopolyDialog by remember { mutableStateOf(false) }

    // Automated neutral AI loop (handles AI turns + AI discards smoothly)
    val isAiActing = state.phase != GamePhase.GAME_OVER && when (state.phase) {
        GamePhase.DISCARD -> (state.discardQueue.firstOrNull() ?: 0) != 0
        else -> !state.activePlayer.isHuman
    }

    LaunchedEffect(state) {
        if (isAiActing) {
            delay(360L)
            state = CatanAi.takeOneStep(state)
        }
    }

    // Clear build mode when leaving main turn
    LaunchedEffect(state.phase, state.currentPlayerId) {
        if (state.phase != GamePhase.MAIN_TURN || !state.activePlayer.isHuman) {
            buildMode = BuildMode.NONE
        }
    }

    val validVertices: Set<Int> = remember(state, buildMode) {
        when {
            !state.activePlayer.isHuman -> emptySet()
            state.phase == GamePhase.SETUP_SETTLEMENT -> CatanEngine.validSetupSettlementVertices(state)
            state.phase == GamePhase.MAIN_TURN && buildMode == BuildMode.SETTLEMENT -> CatanEngine.validBuildSettlementVertices(state, 0)
            state.phase == GamePhase.MAIN_TURN && buildMode == BuildMode.CITY -> CatanEngine.validUpgradeCityVertices(state, 0)
            else -> emptySet()
        }
    }

    val validEdges: Set<Int> = remember(state, buildMode) {
        when {
            !state.activePlayer.isHuman -> emptySet()
            state.phase == GamePhase.SETUP_ROAD -> CatanEngine.validSetupRoadEdges(state)
            state.phase == GamePhase.ROAD_BUILDING_CARD -> CatanEngine.validBuildRoadEdges(state, 0)
            state.phase == GamePhase.MAIN_TURN && buildMode == BuildMode.ROAD -> CatanEngine.validBuildRoadEdges(state, 0)
            else -> emptySet()
        }
    }

    val validHexes: Set<Int> = remember(state) {
        if (state.activePlayer.isHuman && state.phase == GamePhase.MOVE_ROBBER) {
            CatanEngine.validRobberHexes(state)
        } else emptySet()
    }

    val human = state.humanPlayer
    val humanActive = state.activePlayer.isHuman

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFD8EEF8))
            .systemBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 1. Lean Top Scoreboard (4 players + New Game)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            state.players.forEach { p ->
                val isTurn = state.currentPlayerId == p.id && state.phase != GamePhase.GAME_OVER
                val vpShown = if (p.isHuman) state.totalVp(p.id) else state.visibleVp(p.id)
                val hasLr = state.longestRoadOwner == p.id
                val hasLa = state.largestArmyOwner == p.id
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color = if (isTurn) Color.White else p.softColor.copy(alpha = 0.85f),
                    border = BorderStroke(if (isTurn) 2.5.dp else 1.dp, if (isTurn) p.color else p.color.copy(alpha = 0.35f)),
                    shadowElevation = if (isTurn) 3.dp else 0.dp
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(p.color))
                            Text(p.name, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0F172A), maxLines = 1)
                        }
                        Text(
                            text = buildString {
                                append("${vpShown}VP · ${p.totalResources()}c")
                                if (hasLr) append(" 🛤")
                                if (hasLa) append(" ⚔")
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF334155),
                            maxLines = 1,
                            overflow = TextOverflow.Clip
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.9f))
                    .border(1.dp, Color(0xFF94A3B8), CircleShape)
                    .clickable {
                        buildMode = BuildMode.NONE
                        state = CatanEngine.newGame()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("↻", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0F172A))
            }
        }

        // 2. Interactive 19-Hex Catan Board Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFFC5E6F5))
                .border(1.5.dp, Color(0xFF93C5FD), RoundedCornerShape(20.dp))
        ) {
            CatanBoardCanvas(
                state = state,
                validVertices = validVertices,
                validEdges = validEdges,
                validHexes = validHexes,
                onTapVertex = { vId ->
                    state = when {
                        state.phase == GamePhase.SETUP_SETTLEMENT -> CatanEngine.placeSetupSettlement(state, vId)
                        state.phase == GamePhase.MAIN_TURN && buildMode == BuildMode.SETTLEMENT -> {
                            buildMode = BuildMode.NONE
                            CatanEngine.buildSettlement(state, vId)
                        }
                        state.phase == GamePhase.MAIN_TURN && buildMode == BuildMode.CITY -> {
                            buildMode = BuildMode.NONE
                            CatanEngine.upgradeCity(state, vId)
                        }
                        else -> state
                    }
                },
                onTapEdge = { eId ->
                    state = when {
                        state.phase == GamePhase.SETUP_ROAD -> CatanEngine.placeSetupRoad(state, eId)
                        state.phase == GamePhase.ROAD_BUILDING_CARD -> CatanEngine.buildRoad(state, eId, free = true)
                        state.phase == GamePhase.MAIN_TURN && buildMode == BuildMode.ROAD -> {
                            buildMode = BuildMode.NONE
                            CatanEngine.buildRoad(state, eId)
                        }
                        else -> state
                    }
                },
                onTapHex = { hId ->
                    if (state.phase == GamePhase.MOVE_ROBBER && state.activePlayer.isHuman) {
                        state = CatanEngine.moveRobber(state, hId)
                    }
                }
            )
        }

        // 3. Lean Status Bar + Last Dice Badge
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = Color.White.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, Color(0xFFCBD5E1))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = state.statusText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF0F172A),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                state.lastRoll?.let { (d1, d2) ->
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (d1 + d2 == 7) Color(0xFFFEE2E2) else Color(0xFFEFF6FF),
                        border = BorderStroke(1.dp, if (d1 + d2 == 7) Color(0xFFEF4444) else Color(0xFF93C5FD))
                    ) {
                        Text(
                            text = "🎲 $d1+$d2=${d1 + d2}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (d1 + d2 == 7) Color(0xFFB91C1C) else Color(0xFF1D4ED8),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        // 4. Lean Resource Tray (Human)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFFF8FAFC),
            border = BorderStroke(1.dp, Color(0xFFCBD5E1))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ResourceType.entries.forEach { r ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(r.emoji, fontSize = 14.sp)
                        Text(
                            text = "${human.count(r)}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (human.count(r) > 0) Color(0xFF0F172A) else Color(0xFF94A3B8)
                        )
                    }
                }
                val devCount = human.devCards.size + human.newDevCardsThisTurn.size
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("🃏", fontSize = 14.sp)
                    Text("$devCount", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF6D28D9))
                }
            }
        }

        // 5. Lean Action Bar
        Row(
            modifier = Modifier.fillMaxWidth().height(44.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                humanActive && state.phase == GamePhase.WAIT_ROLL -> {
                    Button(
                        onClick = { state = CatanEngine.rollDice(state) },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB))
                    ) { Text("🎲 Roll Dice", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp) }
                    if (human.devCards.any { CatanEngine.canPlayDevCard(state, 0, it) }) {
                        FilledTonalButton(
                            onClick = { showDevDialog = true },
                            modifier = Modifier.height(42.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("🃏 Dev", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                    }
                }
                humanActive && state.phase == GamePhase.MAIN_TURN -> {
                    val canRoad = human.has(CatanCosts.ROAD) && CatanEngine.validBuildRoadEdges(state, 0).isNotEmpty()
                    val canSettle = human.has(CatanCosts.SETTLEMENT) && CatanEngine.validBuildSettlementVertices(state, 0).isNotEmpty()
                    val canCity = human.has(CatanCosts.CITY) && CatanEngine.validUpgradeCityVertices(state, 0).isNotEmpty()
                    ActionChip("Road", buildMode == BuildMode.ROAD, canRoad, Modifier.weight(1f)) {
                        buildMode = if (buildMode == BuildMode.ROAD) BuildMode.NONE else BuildMode.ROAD
                    }
                    ActionChip("Settle", buildMode == BuildMode.SETTLEMENT, canSettle, Modifier.weight(1f)) {
                        buildMode = if (buildMode == BuildMode.SETTLEMENT) BuildMode.NONE else BuildMode.SETTLEMENT
                    }
                    ActionChip("City", buildMode == BuildMode.CITY, canCity, Modifier.weight(0.9f)) {
                        buildMode = if (buildMode == BuildMode.CITY) BuildMode.NONE else BuildMode.CITY
                    }
                    ActionChip("Trade", false, human.totalResources() >= 2, Modifier.weight(1f)) {
                        buildMode = BuildMode.NONE
                        showTradeDialog = true
                    }
                    ActionChip("Dev", false, true, Modifier.weight(0.85f)) {
                        buildMode = BuildMode.NONE
                        showDevDialog = true
                    }
                    Button(
                        onClick = { buildMode = BuildMode.NONE; state = CatanEngine.endTurn(state) },
                        modifier = Modifier.weight(0.95f).height(40.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A))
                    ) { Text("End", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold) }
                }
                else -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth().height(40.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White.copy(alpha = 0.72f)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = when {
                                    state.phase == GamePhase.SETUP_SETTLEMENT && humanActive -> "Tap a glowing dot to place a settlement"
                                    state.phase == GamePhase.SETUP_ROAD && humanActive -> "Tap a glowing edge to place a road"
                                    state.phase == GamePhase.ROAD_BUILDING_CARD && humanActive -> "Tap ${state.freeRoadsLeft} glowing edge${if (state.freeRoadsLeft > 1) "s" else ""}"
                                    state.phase == GamePhase.MOVE_ROBBER && humanActive -> "Tap any other hex to move the robber"
                                    state.phase == GamePhase.GAME_OVER -> "Game finished — tap ↻ for a new match"
                                    else -> "Waiting for ${state.activePlayer.name}…"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF334155)
                            )
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------------
    // CONTEXTUAL DIALOGS (Discard / Steal / Trade / Dev / Plenty / Monopoly / Win)
    // ------------------------------------------------------------------------

    if (state.phase == GamePhase.DISCARD && state.discardQueue.firstOrNull() == 0) {
        val needed = human.totalResources() / 2
        var picked by remember(state.discardQueue, state.lastRoll, state.currentPlayerId) { mutableStateOf(ResourceType.entries.associateWith { 0 }) }
        val sum = picked.values.sum()
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Discard $needed Cards", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Rolled 7 — select $needed to return ($sum/$needed):", fontSize = 13.sp)
                    ResourceType.entries.forEach { r ->
                        val max = human.count(r)
                        val cur = picked[r] ?: 0
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${r.emoji} ${r.label} ($max)", fontWeight = FontWeight.Bold)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { if (cur > 0) picked = picked + (r to (cur - 1)) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier.height(32.dp)
                                ) { Text("-") }
                                Text("$cur", fontWeight = FontWeight.ExtraBold)
                                OutlinedButton(
                                    onClick = { if (cur < max && sum < needed) picked = picked + (r to (cur + 1)) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier.height(32.dp)
                                ) { Text("+") }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = sum == needed,
                    onClick = { state = CatanEngine.discardCards(state, 0, picked) }
                ) { Text("Discard") }
            }
        )
    }

    if (state.phase == GamePhase.STEAL && humanActive) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Steal 1 Card", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.stealCandidates.forEach { cid ->
                        val opp = state.players[cid]
                        Button(
                            onClick = { state = CatanEngine.stealFrom(state, cid) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = opp.color)
                        ) {
                            Text("${opp.name} (${opp.totalResources()} cards)", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    if (showTradeDialog) {
        var give by remember { mutableStateOf(ResourceType.WOOD) }
        var receive by remember { mutableStateOf(ResourceType.ORE) }
        val rate = CatanEngine.tradeRate(state, 0, give)
        val canTrade = give != receive && human.count(give) >= rate && (state.bank[receive] ?: 0) > 0
        AlertDialog(
            onDismissRequest = { showTradeDialog = false },
            title = { Text("Bank / Harbor Trade", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Give ($rate:1):", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ResourceType.entries.forEach { r ->
                            val sel = give == r
                            Surface(
                                modifier = Modifier.weight(1f).clickable { give = r },
                                shape = RoundedCornerShape(10.dp),
                                color = if (sel) Color(0xFFDBEAFE) else Color(0xFFF1F5F9),
                                border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) Color(0xFF2563EB) else Color(0xFFCBD5E1))
                            ) {
                                Column(modifier = Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(r.emoji, fontSize = 16.sp)
                                    Text("${human.count(r)}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Text("Receive (1):", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ResourceType.entries.forEach { r ->
                            val sel = receive == r
                            Surface(
                                modifier = Modifier.weight(1f).clickable { receive = r },
                                shape = RoundedCornerShape(10.dp),
                                color = if (sel) Color(0xFFDCFCE7) else Color(0xFFF1F5F9),
                                border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) Color(0xFF16A34A) else Color(0xFFCBD5E1))
                            ) {
                                Column(modifier = Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(r.emoji, fontSize = 16.sp)
                                    Text("${state.bank[r] ?: 0}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = canTrade,
                    onClick = {
                        state = CatanEngine.tradeWithBank(state, give, receive)
                        showTradeDialog = false
                    }
                ) { Text("Trade $rate→1") }
            },
            dismissButton = {
                TextButton(onClick = { showTradeDialog = false }) { Text("Close") }
            }
        )
    }

    if (showDevDialog) {
        val canBuy = state.phase == GamePhase.MAIN_TURN && human.has(CatanCosts.DEV_CARD) && state.devDeck.isNotEmpty()
        AlertDialog(
            onDismissRequest = { showDevDialog = false },
            title = { Text("Development Cards (${state.devDeck.size} left)", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = canBuy,
                        onClick = {
                            state = CatanEngine.buyDevCard(state)
                            showDevDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Buy Card (🐑 🌾 🪨)") }

                    val grouped = (human.devCards + human.newDevCardsThisTurn).groupingBy { it }.eachCount()
                    if (grouped.isEmpty()) {
                        Text("No dev cards yet.", fontSize = 12.sp, color = Color(0xFF64748B))
                    } else {
                        grouped.forEach { (card, cnt) ->
                            val playable = CatanEngine.canPlayDevCard(state, 0, card)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${card.emoji} ${card.label} ×$cnt", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(card.shortHint, fontSize = 11.sp, color = Color(0xFF64748B))
                                }
                                if (card != DevCardType.VICTORY_POINT) {
                                    FilledTonalButton(
                                        enabled = playable,
                                        onClick = {
                                            showDevDialog = false
                                            when (card) {
                                                DevCardType.KNIGHT -> state = CatanEngine.playKnight(state)
                                                DevCardType.ROAD_BUILDING -> state = CatanEngine.playRoadBuilding(state)
                                                DevCardType.YEAR_OF_PLENTY -> showPlentyDialog = true
                                                DevCardType.MONOPOLY -> showMonopolyDialog = true
                                                DevCardType.VICTORY_POINT -> {}
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                    ) { Text("Play", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDevDialog = false }) { Text("Close") }
            }
        )
    }

    if (showPlentyDialog) {
        var r1 by remember { mutableStateOf(ResourceType.WOOD) }
        var r2 by remember { mutableStateOf(ResourceType.BRICK) }
        AlertDialog(
            onDismissRequest = { showPlentyDialog = false },
            title = { Text("Year of Plenty (Pick 2)", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ResourceType.entries.forEach { r ->
                            Surface(
                                modifier = Modifier.weight(1f).clickable { r1 = r },
                                shape = RoundedCornerShape(10.dp),
                                color = if (r1 == r) Color(0xFFDBEAFE) else Color(0xFFF1F5F9)
                            ) { Box(Modifier.padding(8.dp), Alignment.Center) { Text(r.emoji, fontSize = 18.sp) } }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ResourceType.entries.forEach { r ->
                            Surface(
                                modifier = Modifier.weight(1f).clickable { r2 = r },
                                shape = RoundedCornerShape(10.dp),
                                color = if (r2 == r) Color(0xFFDCFCE7) else Color(0xFFF1F5F9)
                            ) { Box(Modifier.padding(8.dp), Alignment.Center) { Text(r.emoji, fontSize = 18.sp) } }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    state = CatanEngine.playYearOfPlenty(state, r1, r2)
                    showPlentyDialog = false
                }) { Text("Take ${r1.emoji}${r2.emoji}") }
            }
        )
    }

    if (showMonopolyDialog) {
        AlertDialog(
            onDismissRequest = { showMonopolyDialog = false },
            title = { Text("Monopoly — Pick Resource", fontWeight = FontWeight.ExtraBold) },
            text = {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ResourceType.entries.forEach { r ->
                        Surface(
                            modifier = Modifier.weight(1f).clickable {
                                state = CatanEngine.playMonopoly(state, r)
                                showMonopolyDialog = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = r.lightColor,
                            border = BorderStroke(1.dp, r.color)
                        ) { Box(Modifier.padding(vertical = 10.dp), Alignment.Center) { Text(r.emoji, fontSize = 20.sp) } }
                    }
                }
            },
            confirmButton = {}
        )
    }

    if (state.phase == GamePhase.GAME_OVER && state.winnerId != null) {
        val winner = state.players[state.winnerId!!]
        AlertDialog(
            onDismissRequest = {},
            title = { Text("🏆 ${winner.name} Wins!", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    state.players.sortedByDescending { state.totalVp(it.id) }.forEach { p ->
                        Text("${p.name}: ${state.totalVp(p.id)} VP", fontWeight = if (p.id == winner.id) FontWeight.ExtraBold else FontWeight.Normal)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    buildMode = BuildMode.NONE
                    state = CatanEngine.newGame()
                }) { Text("New Game") }
            }
        )
    }
}

@Composable
private fun ActionChip(
    label: String,
    active: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(40.dp)
            .clickable(enabled = enabled) { onClick() },
        shape = RoundedCornerShape(11.dp),
        color = when {
            active -> Color(0xFF2563EB)
            enabled -> Color.White
            else -> Color(0xFFE2E8F0)
        },
        border = BorderStroke(
            if (active) 2.dp else 1.dp,
            when {
                active -> Color(0xFF1D4ED8)
                enabled -> Color(0xFF94A3B8)
                else -> Color(0xFFCBD5E1)
            }
        )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                color = when {
                    active -> Color.White
                    enabled -> Color(0xFF0F172A)
                    else -> Color(0xFF94A3B8)
                },
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CatanBoardCanvas(
    state: GameState,
    validVertices: Set<Int>,
    validEdges: Set<Int>,
    validHexes: Set<Int>,
    onTapVertex: (Int) -> Unit,
    onTapEdge: (Int) -> Unit,
    onTapHex: (Int) -> Unit
) {
    var boxSize by remember { mutableStateOf(IntSize(1, 1)) }

    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }

    val minDim = minOf(boxSize.width, boxSize.height).toFloat().coerceAtLeast(1f)
    val hexR = minDim / 11.4f
    val originX = boxSize.width / 2f
    val originY = boxSize.height / 2f

    fun toPx(x: Float, y: Float): Offset = Offset(originX + x * hexR, originY + y * hexR)

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            .pointerInput(validVertices, validEdges, validHexes, boxSize) {
                detectTapGestures { tap ->
                    // 1. Vertex hit test (priority when placing settlement/city)
                    if (validVertices.isNotEmpty()) {
                        val hitV = validVertices
                            .map { it to hypot(tap.x - toPx(state.board.vertices[it].x, state.board.vertices[it].y).x, tap.y - toPx(state.board.vertices[it].x, state.board.vertices[it].y).y) }
                            .minByOrNull { it.second }
                        if (hitV != null && hitV.second <= hexR * 0.55f) {
                            onTapVertex(hitV.first)
                            return@detectTapGestures
                        }
                    }
                    // 2. Edge hit test
                    if (validEdges.isNotEmpty()) {
                        val hitE = validEdges
                            .map { eId ->
                                val e = state.board.edges[eId]
                                val p1 = toPx(state.board.vertices[e.v1].x, state.board.vertices[e.v1].y)
                                val p2 = toPx(state.board.vertices[e.v2].x, state.board.vertices[e.v2].y)
                                val mx = (p1.x + p2.x) / 2f
                                val my = (p1.y + p2.y) / 2f
                                eId to hypot(tap.x - mx, tap.y - my)
                            }
                            .minByOrNull { it.second }
                        if (hitE != null && hitE.second <= hexR * 0.52f) {
                            onTapEdge(hitE.first)
                            return@detectTapGestures
                        }
                    }
                    // 3. Hex hit test (robber)
                    if (validHexes.isNotEmpty()) {
                        val hitH = validHexes
                            .map { hId ->
                                val c = toPx(state.board.hexes[hId].cx, state.board.hexes[hId].cy)
                                hId to hypot(tap.x - c.x, tap.y - c.y)
                            }
                            .minByOrNull { it.second }
                        if (hitH != null && hitH.second <= hexR * 0.92f) {
                            onTapHex(hitH.first)
                        }
                    }
                }
            }
    ) {
        // Draw Harbors behind coastal vertices
        state.board.harbors.forEach { harbor ->
            val outPos = toPx(harbor.outX, harbor.outY)
            harbor.vertexIds.forEach { vId ->
                val vp = toPx(state.board.vertices[vId].x, state.board.vertices[vId].y)
                drawLine(Color(0xFF92400E).copy(alpha = 0.55f), vp, outPos, strokeWidth = 4f, cap = StrokeCap.Round)
            }
            drawCircle(Color(0xFFFFFBEB), radius = hexR * 0.34f, center = outPos)
            drawCircle(Color(0xFFB45309), radius = hexR * 0.34f, center = outPos, style = Stroke(width = 2.5f))
            drawIntoCanvas { canvas ->
                textPaint.color = android.graphics.Color.parseColor("#78350F")
                textPaint.textSize = hexR * 0.24f
                canvas.nativeCanvas.drawText(
                    harbor.label,
                    outPos.x,
                    outPos.y + textPaint.textSize * 0.35f,
                    textPaint
                )
            }
        }

        // Draw 19 Hex Tiles
        state.board.hexes.forEach { hex ->
            val center = toPx(hex.cx, hex.cy)
            val path = Path().apply {
                for (i in 0 until 6) {
                    val ang = ((60 * i - 30) * PI / 180.0)
                    val px = center.x + (cos(ang) * hexR).toFloat()
                    val py = center.y + (sin(ang) * hexR).toFloat()
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            drawPath(path, color = hex.terrain.fill)
            drawPath(path, color = Color(0xFFFEF3C7), style = Stroke(width = 4f))

            if (hex.id in validHexes) {
                drawPath(path, color = Color(0xFFEF4444).copy(alpha = 0.32f))
                drawPath(path, color = Color(0xFFDC2626), style = Stroke(width = 5f))
            }

            val isRobber = hex.id == state.robberHexId
            if (isRobber) {
                drawCircle(Color(0xFF0F172A), radius = hexR * 0.36f, center = center)
                drawCircle(Color(0xFFFDE047), radius = hexR * 0.36f, center = center, style = Stroke(width = 3f))
                drawIntoCanvas { canvas ->
                    textPaint.color = android.graphics.Color.WHITE
                    textPaint.textSize = hexR * 0.38f
                    canvas.nativeCanvas.drawText("⚔", center.x, center.y + textPaint.textSize * 0.34f, textPaint)
                }
            } else {
                // Biome emoji subtly above center
                drawIntoCanvas { canvas ->
                    textPaint.textSize = hexR * 0.36f
                    canvas.nativeCanvas.drawText(hex.terrain.emoji, center.x, center.y - hexR * 0.28f, textPaint)
                }
                // Number token circle + pip dots
                hex.number?.let { num ->
                    val hot = num == 6 || num == 8
                    val tokCenter = Offset(center.x, center.y + hexR * 0.16f)
                    drawCircle(Color(0xFFFFFBEB), radius = hexR * 0.32f, center = tokCenter)
                    drawCircle(if (hot) Color(0xFFDC2626) else Color(0xFF78716C), radius = hexR * 0.32f, center = tokCenter, style = Stroke(width = 2f))
                    drawIntoCanvas { canvas ->
                        textPaint.color = if (hot) android.graphics.Color.parseColor("#DC2626") else android.graphics.Color.parseColor("#0F172A")
                        textPaint.textSize = hexR * 0.34f
                        canvas.nativeCanvas.drawText("$num", tokCenter.x, tokCenter.y + textPaint.textSize * 0.22f, textPaint)
                    }
                    val pips = CatanBoardBuilder.pipCount(num)
                    val dotSpacing = hexR * 0.085f
                    val startX = tokCenter.x - (pips - 1) * dotSpacing / 2f
                    repeat(pips) { i ->
                        drawCircle(
                            color = if (hot) Color(0xFFDC2626) else Color(0xFF44403C),
                            radius = hexR * 0.026f,
                            center = Offset(startX + i * dotSpacing, tokCenter.y + hexR * 0.18f)
                        )
                    }
                }
            }
        }

        // Highlight valid buildable edges
        validEdges.forEach { eId ->
            val e = state.board.edges[eId]
            val p1 = toPx(state.board.vertices[e.v1].x, state.board.vertices[e.v1].y)
            val p2 = toPx(state.board.vertices[e.v2].x, state.board.vertices[e.v2].y)
            drawLine(Color(0xFFFDE047).copy(alpha = 0.85f), p1, p2, strokeWidth = hexR * 0.24f, cap = StrokeCap.Round)
            drawLine(Color(0xFF2563EB), p1, p2, strokeWidth = hexR * 0.10f, cap = StrokeCap.Round)
        }

        // Draw placed Roads
        state.edgeOwners.forEach { (eId, ownerId) ->
            val e = state.board.edges[eId]
            val p1 = toPx(state.board.vertices[e.v1].x, state.board.vertices[e.v1].y)
            val p2 = toPx(state.board.vertices[e.v2].x, state.board.vertices[e.v2].y)
            drawLine(Color.White, p1, p2, strokeWidth = hexR * 0.22f, cap = StrokeCap.Round)
            drawLine(state.players[ownerId].color, p1, p2, strokeWidth = hexR * 0.14f, cap = StrokeCap.Round)
        }

        // Highlight valid vertex spots
        validVertices.forEach { vId ->
            val p = toPx(state.board.vertices[vId].x, state.board.vertices[vId].y)
            drawCircle(Color(0xFFFDE047).copy(alpha = 0.90f), radius = hexR * 0.24f, center = p)
            drawCircle(Color(0xFF2563EB), radius = hexR * 0.14f, center = p)
        }

        // Draw placed Settlements & Cities
        state.vertexOwners.forEach { (vId, ownerId) ->
            val p = toPx(state.board.vertices[vId].x, state.board.vertices[vId].y)
            val col = state.players[ownerId].color
            when (state.vertexBuildings[vId] ?: BuildingType.NONE) {
                BuildingType.SETTLEMENT -> {
                    val r = hexR * 0.20f
                    val house = Path().apply {
                        moveTo(p.x, p.y - r * 1.1f)
                        lineTo(p.x + r, p.y - r * 0.2f)
                        lineTo(p.x + r * 0.85f, p.y + r * 0.85f)
                        lineTo(p.x - r * 0.85f, p.y + r * 0.85f)
                        lineTo(p.x - r, p.y - r * 0.2f)
                        close()
                    }
                    drawPath(house, color = col)
                    drawPath(house, color = Color.White, style = Stroke(width = 3f))
                }
                BuildingType.CITY -> {
                    val r = hexR * 0.27f
                    val city = Path().apply {
                        moveTo(p.x - r, p.y + r * 0.85f)
                        lineTo(p.x - r, p.y - r * 0.35f)
                        lineTo(p.x - r * 0.35f, p.y - r * 1.1f)
                        lineTo(p.x + r * 0.2f, p.y - r * 0.35f)
                        lineTo(p.x + r * 0.2f, p.y - r * 0.1f)
                        lineTo(p.x + r, p.y - r * 0.1f)
                        lineTo(p.x + r, p.y + r * 0.85f)
                        close()
                    }
                    drawPath(city, color = col)
                    drawPath(city, color = Color(0xFFFDE047), style = Stroke(width = 3.5f))
                }
                BuildingType.NONE -> {}
            }
        }
    }
}
