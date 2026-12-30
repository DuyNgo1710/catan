package com.offline.catan.engine

import androidx.compose.ui.graphics.Color
import com.offline.catan.model.BuildingType
import com.offline.catan.model.CatanBoardBuilder
import com.offline.catan.model.CatanCosts
import com.offline.catan.model.DevCardType
import com.offline.catan.model.GamePhase
import com.offline.catan.model.GameState
import com.offline.catan.model.PlayerState
import com.offline.catan.model.ResourceType
import com.offline.catan.model.TerrainType
import kotlin.random.Random

object CatanEngine {

    private val SETUP_ORDER_R1 = listOf(0, 1, 2, 3)
    private val SETUP_ORDER_R2 = listOf(3, 2, 1, 0)

    fun newGame(random: Random = Random.Default): GameState {
        val board = CatanBoardBuilder.build(random)
        val desertId = board.hexes.firstOrNull { it.terrain == TerrainType.DESERT }?.id ?: 0
        val players = listOf(
            PlayerState(0, "You", true, Color(0xFF2563EB), Color(0xFFDBEAFE)),
            PlayerState(1, "AI 1", false, Color(0xFFDC2626), Color(0xFFFEE2E2)),
            PlayerState(2, "AI 2", false, Color(0xFF16A34A), Color(0xFFDCFCE7)),
            PlayerState(3, "AI 3", false, Color(0xFFD97706), Color(0xFFFEF3C7))
        )
        val deck = buildList {
            repeat(14) { add(DevCardType.KNIGHT) }
            repeat(5) { add(DevCardType.VICTORY_POINT) }
            repeat(2) { add(DevCardType.ROAD_BUILDING) }
            repeat(2) { add(DevCardType.YEAR_OF_PLENTY) }
            repeat(2) { add(DevCardType.MONOPOLY) }
        }.shuffled(random)

        return GameState(
            board = board,
            players = players,
            robberHexId = desertId,
            devDeck = deck,
            phase = GamePhase.SETUP_SETTLEMENT,
            setupRound = 1,
            currentPlayerId = 0,
            statusText = "Setup: Place your 1st settlement"
        )
    }

    // ------------------------------------------------------------------------
    // VALIDATION HELPERS
    // ------------------------------------------------------------------------

    fun satisfiesDistanceRule(state: GameState, vertexId: Int): Boolean {
        if (state.vertexOwners.containsKey(vertexId)) return false
        val v = state.board.vertices[vertexId]
        return v.adjVertexIds.none { state.vertexOwners.containsKey(it) }
    }

    fun validSetupSettlementVertices(state: GameState): Set<Int> =
        state.board.vertices
            .filter { satisfiesDistanceRule(state, it.id) }
            .map { it.id }
            .toSet()

    fun validSetupRoadEdges(state: GameState): Set<Int> {
        val lastV = state.lastSetupSettlementVertex ?: return emptySet()
        return state.board.vertices[lastV].adjEdgeIds
            .filter { !state.edgeOwners.containsKey(it) }
            .toSet()
    }

    fun isVertexConnectedToPlayerRoad(state: GameState, playerId: Int, vertexId: Int): Boolean {
        val v = state.board.vertices[vertexId]
        return v.adjEdgeIds.any { state.edgeOwners[it] == playerId }
    }

    fun isEdgeConnectedForPlayer(state: GameState, playerId: Int, edgeId: Int): Boolean {
        val e = state.board.edges[edgeId]
        for (vId in listOf(e.v1, e.v2)) {
            val owner = state.vertexOwners[vId]
            if (owner == playerId) return true
            if (owner != null && owner != playerId) continue // blocked by opponent settlement/city
            if (state.board.vertices[vId].adjEdgeIds.any { state.edgeOwners[it] == playerId }) return true
        }
        return false
    }

    fun validBuildRoadEdges(state: GameState, playerId: Int): Set<Int> {
        val p = state.players[playerId]
        if (p.roadsLeft <= 0) return emptySet()
        return state.board.edges
            .filter { !state.edgeOwners.containsKey(it.id) && isEdgeConnectedForPlayer(state, playerId, it.id) }
            .map { it.id }
            .toSet()
    }

    fun validBuildSettlementVertices(state: GameState, playerId: Int): Set<Int> {
        val p = state.players[playerId]
        if (p.settlementsLeft <= 0) return emptySet()
        return state.board.vertices
            .filter { satisfiesDistanceRule(state, it.id) && isVertexConnectedToPlayerRoad(state, playerId, it.id) }
            .map { it.id }
            .toSet()
    }

    fun validUpgradeCityVertices(state: GameState, playerId: Int): Set<Int> {
        val p = state.players[playerId]
        if (p.citiesLeft <= 0) return emptySet()
        return state.vertexOwners
            .filter { (vId, owner) -> owner == playerId && state.vertexBuildings[vId] == BuildingType.SETTLEMENT }
            .keys
    }

    fun validRobberHexes(state: GameState): Set<Int> =
        state.board.hexes
            .filter { it.id != state.robberHexId }
            .map { it.id }
            .toSet()

    fun tradeRate(state: GameState, playerId: Int, resource: ResourceType): Int {
        var best = 4
        state.board.harbors.forEach { harbor ->
            val owns = harbor.vertexIds.any { state.vertexOwners[it] == playerId }
            if (owns) {
                if (harbor.resource == resource) best = minOf(best, 2)
                else if (harbor.resource == null) best = minOf(best, 3)
            }
        }
        return best
    }

    fun canPlayDevCard(state: GameState, playerId: Int, card: DevCardType): Boolean {
        if (state.phase != GamePhase.MAIN_TURN) return false
        if (state.playedDevThisTurn) return false
        if (card == DevCardType.VICTORY_POINT) return false
        val p = state.players[playerId]
        if (card !in p.devCards) return false
        if (card == DevCardType.ROAD_BUILDING && validBuildRoadEdges(state, playerId).isEmpty()) return false
        return true
    }

    // ------------------------------------------------------------------------
    // SETUP PHASE
    // ------------------------------------------------------------------------

    fun placeSetupSettlement(state: GameState, vertexId: Int): GameState {
        if (state.phase != GamePhase.SETUP_SETTLEMENT) return state
        if (vertexId !in validSetupSettlementVertices(state)) return state
        val pId = state.currentPlayerId
        val p = state.players[pId]

        var nextBank = state.bank
        var nextRes = p.resources
        if (state.setupRound == 2) {
            val v = state.board.vertices[vertexId]
            val gained = mutableMapOf<ResourceType, Int>()
            v.adjHexIds.forEach { hId ->
                val res = state.board.hexes[hId].terrain.resource ?: return@forEach
                val avail = nextBank[res] ?: 0
                if (avail > 0) {
                    nextBank = nextBank + (res to (avail - 1))
                    gained[res] = (gained[res] ?: 0) + 1
                }
            }
            if (gained.isNotEmpty()) {
                nextRes = nextRes.toMutableMap().apply {
                    gained.forEach { (r, n) -> this[r] = (this[r] ?: 0) + n }
                }
            }
        }

        val nextPlayers = state.players.toMutableList()
        nextPlayers[pId] = p.copy(settlementsLeft = p.settlementsLeft - 1, resources = nextRes)

        return state.copy(
            players = nextPlayers,
            vertexOwners = state.vertexOwners + (vertexId to pId),
            vertexBuildings = state.vertexBuildings + (vertexId to BuildingType.SETTLEMENT),
            bank = nextBank,
            lastSetupSettlementVertex = vertexId,
            phase = GamePhase.SETUP_ROAD,
            statusText = if (p.isHuman) "Setup: Place a road next to your settlement" else "${p.name} placing road…"
        )
    }

    fun placeSetupRoad(state: GameState, edgeId: Int): GameState {
        if (state.phase != GamePhase.SETUP_ROAD) return state
        if (edgeId !in validSetupRoadEdges(state)) return state
        val pId = state.currentPlayerId
        val p = state.players[pId]
        val nextPlayers = state.players.toMutableList()
        nextPlayers[pId] = p.copy(roadsLeft = p.roadsLeft - 1)

        val order = if (state.setupRound == 1) SETUP_ORDER_R1 else SETUP_ORDER_R2
        val pos = order.indexOf(pId)
        val (nextPhase, nextRound, nextPlayer) = when {
            pos < 3 -> Triple(GamePhase.SETUP_SETTLEMENT, state.setupRound, order[pos + 1])
            state.setupRound == 1 -> Triple(GamePhase.SETUP_SETTLEMENT, 2, SETUP_ORDER_R2.first())
            else -> Triple(GamePhase.WAIT_ROLL, 2, 0)
        }

        val msg = when {
            nextPhase == GamePhase.WAIT_ROLL -> "Your turn — roll the dice!"
            nextPlayers[nextPlayer].isHuman -> "Setup: Place your ${if (nextRound == 1) "1st" else "2nd"} settlement"
            else -> "${nextPlayers[nextPlayer].name} setting up…"
        }

        return state.copy(
            players = nextPlayers,
            edgeOwners = state.edgeOwners + (edgeId to pId),
            lastSetupSettlementVertex = null,
            phase = nextPhase,
            setupRound = nextRound,
            currentPlayerId = nextPlayer,
            statusText = msg
        )
    }

    // ------------------------------------------------------------------------
    // DICE, PRODUCTION, DISCARD & ROBBER
    // ------------------------------------------------------------------------

    fun rollDice(state: GameState, random: Random = Random.Default): GameState {
        if (state.phase != GamePhase.WAIT_ROLL) return state
        val d1 = random.nextInt(1, 7)
        val d2 = random.nextInt(1, 7)
        val total = d1 + d2
        val pName = state.activePlayer.name

        if (total == 7) {
            val queue = (0 until 4)
                .map { (state.currentPlayerId + it) % 4 }
                .filter { state.players[it].totalResources() > 7 }
            return if (queue.isNotEmpty()) {
                val first = queue.first()
                state.copy(
                    lastRoll = d1 to d2,
                    discardQueue = queue,
                    phase = GamePhase.DISCARD,
                    statusText = "Rolled 7! ${state.players[first].name} must discard ${(state.players[first].totalResources() / 2)} cards"
                )
            } else {
                state.copy(
                    lastRoll = d1 to d2,
                    phase = GamePhase.MOVE_ROBBER,
                    statusText = if (state.activePlayer.isHuman) "Rolled 7! Tap a hex to move the robber" else "$pName rolled 7 — moving robber…"
                )
            }
        }

        // Resource production respecting bank supply
        val demandByPlayer = Array(4) { mutableMapOf<ResourceType, Int>() }
        val totalDemand = mutableMapOf<ResourceType, Int>()
        state.board.hexes.forEach { hex ->
            if (hex.number == total && hex.id != state.robberHexId) {
                val res = hex.terrain.resource ?: return@forEach
                hex.vertexIds.forEach { vId ->
                    val owner = state.vertexOwners[vId] ?: return@forEach
                    val amt = if (state.vertexBuildings[vId] == BuildingType.CITY) 2 else 1
                    demandByPlayer[owner][res] = (demandByPlayer[owner][res] ?: 0) + amt
                    totalDemand[res] = (totalDemand[res] ?: 0) + amt
                }
            }
        }

        var nextBank = state.bank.toMutableMap()
        val nextPlayers = state.players.toMutableList()
        var anyProduced = false
        for (res in ResourceType.entries) {
            val need = totalDemand[res] ?: 0
            val avail = nextBank[res] ?: 0
            if (need <= 0 || avail < need) continue // official rule: if bank lacks enough for all, none given
            anyProduced = true
            nextBank[res] = avail - need
            for (pId in 0 until 4) {
                val g = demandByPlayer[pId][res] ?: 0
                if (g > 0) {
                    val cur = nextPlayers[pId]
                    nextPlayers[pId] = cur.copy(resources = cur.resources + (res to (cur.count(res) + g)))
                }
            }
        }

        return state.copy(
            players = nextPlayers,
            bank = nextBank,
            lastRoll = d1 to d2,
            phase = GamePhase.MAIN_TURN,
            statusText = if (anyProduced) "$pName rolled $total — resources dealt" else "$pName rolled $total"
        )
    }

    fun discardCards(state: GameState, playerId: Int, toDiscard: Map<ResourceType, Int>): GameState {
        if (state.phase != GamePhase.DISCARD) return state
        if (state.discardQueue.firstOrNull() != playerId) return state
        val p = state.players[playerId]
        val needed = p.totalResources() / 2
        if (toDiscard.values.sum() != needed) return state
        if (toDiscard.any { (r, n) -> n < 0 || p.count(r) < n }) return state

        val nextRes = p.resources.toMutableMap()
        val nextBank = state.bank.toMutableMap()
        toDiscard.forEach { (r, n) ->
            if (n > 0) {
                nextRes[r] = (nextRes[r] ?: 0) - n
                nextBank[r] = (nextBank[r] ?: 0) + n
            }
        }
        val nextPlayers = state.players.toMutableList()
        nextPlayers[playerId] = p.copy(resources = nextRes)
        val remaining = state.discardQueue.drop(1)

        return if (remaining.isNotEmpty()) {
            val nextD = remaining.first()
            state.copy(
                players = nextPlayers,
                bank = nextBank,
                discardQueue = remaining,
                statusText = "${nextPlayers[nextD].name} must discard ${nextPlayers[nextD].totalResources() / 2} cards"
            )
        } else {
            state.copy(
                players = nextPlayers,
                bank = nextBank,
                discardQueue = emptyList(),
                phase = GamePhase.MOVE_ROBBER,
                statusText = if (state.activePlayer.isHuman) "Tap a hex to move the robber" else "${state.activePlayer.name} moving robber…"
            )
        }
    }

    fun moveRobber(state: GameState, hexId: Int): GameState {
        if (state.phase != GamePhase.MOVE_ROBBER) return state
        if (hexId !in validRobberHexes(state)) return state
        val active = state.currentPlayerId
        val targets = state.board.hexes[hexId].vertexIds
            .mapNotNull { state.vertexOwners[it] }
            .filter { it != active && state.players[it].totalResources() > 0 }
            .distinct()

        return if (targets.isEmpty()) {
            state.copy(
                robberHexId = hexId,
                phase = GamePhase.MAIN_TURN,
                stealCandidates = emptyList(),
                statusText = "${state.activePlayer.name} moved the robber"
            )
        } else {
            state.copy(
                robberHexId = hexId,
                phase = GamePhase.STEAL,
                stealCandidates = targets,
                statusText = if (state.activePlayer.isHuman) "Choose a player to steal 1 card from" else "${state.activePlayer.name} stealing a card…"
            )
        }
    }

    fun stealFrom(state: GameState, targetPlayerId: Int, random: Random = Random.Default): GameState {
        if (state.phase != GamePhase.STEAL) return state
        if (targetPlayerId !in state.stealCandidates) return state
        val victim = state.players[targetPlayerId]
        val thief = state.players[state.currentPlayerId]
        val bag = buildList {
            victim.resources.forEach { (r, n) -> repeat(n) { add(r) } }
        }
        val stolen = bag.randomOrNull(random)
        val nextPlayers = state.players.toMutableList()
        if (stolen != null) {
            nextPlayers[targetPlayerId] = victim.copy(resources = victim.resources + (stolen to (victim.count(stolen) - 1)))
            nextPlayers[state.currentPlayerId] = thief.copy(resources = thief.resources + (stolen to (thief.count(stolen) + 1)))
        }
        val msg = if (stolen != null && thief.isHuman) {
            "Stole ${stolen.emoji} ${stolen.label} from ${victim.name}"
        } else {
            "${thief.name} stole 1 card from ${victim.name}"
        }
        return state.copy(
            players = nextPlayers,
            stealCandidates = emptyList(),
            phase = GamePhase.MAIN_TURN,
            statusText = msg
        )
    }

    // ------------------------------------------------------------------------
    // BUILD, TRADE & DEV CARDS
    // ------------------------------------------------------------------------

    private fun spend(
        state: GameState,
        playerId: Int,
        cost: Map<ResourceType, Int>
    ): Pair<List<PlayerState>, Map<ResourceType, Int>> {
        val p = state.players[playerId]
        val nextRes = p.resources.toMutableMap()
        val nextBank = state.bank.toMutableMap()
        cost.forEach { (r, n) ->
            nextRes[r] = (nextRes[r] ?: 0) - n
            nextBank[r] = (nextBank[r] ?: 0) + n
        }
        val nextPlayers = state.players.toMutableList()
        nextPlayers[playerId] = p.copy(resources = nextRes)
        return nextPlayers to nextBank
    }

    fun buildRoad(state: GameState, edgeId: Int, free: Boolean = false): GameState {
        val pId = state.currentPlayerId
        if (!free && state.phase != GamePhase.MAIN_TURN) return state
        if (free && state.phase != GamePhase.ROAD_BUILDING_CARD) return state
        if (!free && !state.players[pId].has(CatanCosts.ROAD)) return state
        if (edgeId !in validBuildRoadEdges(state, pId)) return state

        val (playersAfterSpend, nextBank) = if (free) state.players to state.bank else spend(state, pId, CatanCosts.ROAD)
        val nextPlayers = playersAfterSpend.toMutableList()
        nextPlayers[pId] = nextPlayers[pId].copy(roadsLeft = nextPlayers[pId].roadsLeft - 1)

        val nextFreeLeft = if (free) (state.freeRoadsLeft - 1).coerceAtLeast(0) else state.freeRoadsLeft
        val base = state.copy(
            players = nextPlayers,
            bank = nextBank,
            edgeOwners = state.edgeOwners + (edgeId to pId),
            freeRoadsLeft = nextFreeLeft,
            phase = if (free && nextFreeLeft > 0) GamePhase.ROAD_BUILDING_CARD else GamePhase.MAIN_TURN,
            statusText = "${state.activePlayer.name} built a road"
        )
        val afterRoad = if (base.phase == GamePhase.ROAD_BUILDING_CARD && validBuildRoadEdges(base, pId).isEmpty()) {
            base.copy(freeRoadsLeft = 0, phase = GamePhase.MAIN_TURN)
        } else base
        return recomputeAwardsAndWin(afterRoad)
    }

    fun buildSettlement(state: GameState, vertexId: Int): GameState {
        val pId = state.currentPlayerId
        if (state.phase != GamePhase.MAIN_TURN) return state
        if (!state.players[pId].has(CatanCosts.SETTLEMENT)) return state
        if (vertexId !in validBuildSettlementVertices(state, pId)) return state

        val (playersAfterSpend, nextBank) = spend(state, pId, CatanCosts.SETTLEMENT)
        val nextPlayers = playersAfterSpend.toMutableList()
        nextPlayers[pId] = nextPlayers[pId].copy(settlementsLeft = nextPlayers[pId].settlementsLeft - 1)

        val next = state.copy(
            players = nextPlayers,
            bank = nextBank,
            vertexOwners = state.vertexOwners + (vertexId to pId),
            vertexBuildings = state.vertexBuildings + (vertexId to BuildingType.SETTLEMENT),
            statusText = "${state.activePlayer.name} built a settlement"
        )
        return recomputeAwardsAndWin(next)
    }

    fun upgradeCity(state: GameState, vertexId: Int): GameState {
        val pId = state.currentPlayerId
        if (state.phase != GamePhase.MAIN_TURN) return state
        if (!state.players[pId].has(CatanCosts.CITY)) return state
        if (vertexId !in validUpgradeCityVertices(state, pId)) return state

        val (playersAfterSpend, nextBank) = spend(state, pId, CatanCosts.CITY)
        val nextPlayers = playersAfterSpend.toMutableList()
        val p = nextPlayers[pId]
        nextPlayers[pId] = p.copy(citiesLeft = p.citiesLeft - 1, settlementsLeft = p.settlementsLeft + 1)

        val next = state.copy(
            players = nextPlayers,
            bank = nextBank,
            vertexBuildings = state.vertexBuildings + (vertexId to BuildingType.CITY),
            statusText = "${state.activePlayer.name} upgraded to a city"
        )
        return recomputeAwardsAndWin(next)
    }

    fun buyDevCard(state: GameState): GameState {
        val pId = state.currentPlayerId
        if (state.phase != GamePhase.MAIN_TURN) return state
        if (state.devDeck.isEmpty()) return state
        if (!state.players[pId].has(CatanCosts.DEV_CARD)) return state

        val card = state.devDeck.first()
        val (playersAfterSpend, nextBank) = spend(state, pId, CatanCosts.DEV_CARD)
        val nextPlayers = playersAfterSpend.toMutableList()
        val p = nextPlayers[pId]
        nextPlayers[pId] = p.copy(newDevCardsThisTurn = p.newDevCardsThisTurn + card)

        val next = state.copy(
            players = nextPlayers,
            bank = nextBank,
            devDeck = state.devDeck.drop(1),
            statusText = if (p.isHuman) "Bought ${card.emoji} ${card.label}" else "${p.name} bought a Dev card"
        )
        return recomputeAwardsAndWin(next)
    }

    fun tradeWithBank(state: GameState, give: ResourceType, receive: ResourceType): GameState {
        val pId = state.currentPlayerId
        if (state.phase != GamePhase.MAIN_TURN || give == receive) return state
        val rate = tradeRate(state, pId, give)
        val p = state.players[pId]
        if (p.count(give) < rate) return state
        if ((state.bank[receive] ?: 0) <= 0) return state

        val nextPlayers = state.players.toMutableList()
        nextPlayers[pId] = p.copy(
            resources = p.resources +
                (give to (p.count(give) - rate)) +
                (receive to (p.count(receive) + 1))
        )
        val nextBank = state.bank +
            (give to ((state.bank[give] ?: 0) + rate)) +
            (receive to ((state.bank[receive] ?: 0) - 1))

        return state.copy(
            players = nextPlayers,
            bank = nextBank,
            statusText = "${p.name} traded $rate ${give.emoji} → 1 ${receive.emoji}"
        )
    }

    fun playKnight(state: GameState): GameState {
        val pId = state.currentPlayerId
        if (!canPlayDevCard(state, pId, DevCardType.KNIGHT)) return state
        val nextPlayers = state.players.toMutableList()
        val p = nextPlayers[pId]
        val list = p.devCards.toMutableList().apply { remove(DevCardType.KNIGHT) }
        nextPlayers[pId] = p.copy(devCards = list, knightsPlayed = p.knightsPlayed + 1)
        val next = state.copy(
            players = nextPlayers,
            playedDevThisTurn = true,
            phase = GamePhase.MOVE_ROBBER,
            statusText = if (p.isHuman) "Knight played — tap a hex to move robber" else "${p.name} played Knight!"
        )
        return recomputeAwardsAndWin(next)
    }

    fun playRoadBuilding(state: GameState): GameState {
        val pId = state.currentPlayerId
        if (!canPlayDevCard(state, pId, DevCardType.ROAD_BUILDING)) return state
        val nextPlayers = state.players.toMutableList()
        val p = nextPlayers[pId]
        val list = p.devCards.toMutableList().apply { remove(DevCardType.ROAD_BUILDING) }
        nextPlayers[pId] = p.copy(devCards = list)
        val freeCount = minOf(2, p.roadsLeft)
        return state.copy(
            players = nextPlayers,
            playedDevThisTurn = true,
            freeRoadsLeft = freeCount,
            phase = GamePhase.ROAD_BUILDING_CARD,
            statusText = if (p.isHuman) "Place $freeCount free road${if (freeCount > 1) "s" else ""}" else "${p.name} played Road Building"
        )
    }

    fun playYearOfPlenty(state: GameState, r1: ResourceType, r2: ResourceType): GameState {
        val pId = state.currentPlayerId
        if (!canPlayDevCard(state, pId, DevCardType.YEAR_OF_PLENTY)) return state
        val nextBank = state.bank.toMutableMap()
        val nextPlayers = state.players.toMutableList()
        val p = nextPlayers[pId]
        val nextRes = p.resources.toMutableMap()
        listOf(r1, r2).forEach { r ->
            if ((nextBank[r] ?: 0) > 0) {
                nextBank[r] = (nextBank[r] ?: 0) - 1
                nextRes[r] = (nextRes[r] ?: 0) + 1
            }
        }
        val list = p.devCards.toMutableList().apply { remove(DevCardType.YEAR_OF_PLENTY) }
        nextPlayers[pId] = p.copy(devCards = list, resources = nextRes)
        return state.copy(
            players = nextPlayers,
            bank = nextBank,
            playedDevThisTurn = true,
            statusText = "${p.name} played Plenty (${r1.emoji}${r2.emoji})"
        )
    }

    fun playMonopoly(state: GameState, resource: ResourceType): GameState {
        val pId = state.currentPlayerId
        if (!canPlayDevCard(state, pId, DevCardType.MONOPOLY)) return state
        val nextPlayers = state.players.toMutableList()
        var gained = 0
        for (i in 0 until 4) {
            if (i == pId) continue
            val opp = nextPlayers[i]
            val amt = opp.count(resource)
            if (amt > 0) {
                gained += amt
                nextPlayers[i] = opp.copy(resources = opp.resources + (resource to 0))
            }
        }
        val p = nextPlayers[pId]
        val list = p.devCards.toMutableList().apply { remove(DevCardType.MONOPOLY) }
        nextPlayers[pId] = p.copy(
            devCards = list,
            resources = p.resources + (resource to (p.count(resource) + gained))
        )
        return state.copy(
            players = nextPlayers,
            playedDevThisTurn = true,
            statusText = "${p.name} Monopoly: +$gained ${resource.emoji}"
        )
    }

    fun endTurn(state: GameState): GameState {
        if (state.phase != GamePhase.MAIN_TURN) return state
        val pId = state.currentPlayerId
        val nextPlayers = state.players.toMutableList()
        val p = nextPlayers[pId]
        nextPlayers[pId] = p.copy(
            devCards = p.devCards + p.newDevCardsThisTurn,
            newDevCardsThisTurn = emptyList()
        )
        val nextId = (pId + 1) % 4
        return state.copy(
            players = nextPlayers,
            currentPlayerId = nextId,
            playedDevThisTurn = false,
            freeRoadsLeft = 0,
            phase = GamePhase.WAIT_ROLL,
            statusText = if (nextPlayers[nextId].isHuman) "Your turn — roll the dice!" else "${nextPlayers[nextId].name}'s turn…"
        )
    }

    // ------------------------------------------------------------------------
    // LONGEST ROAD, LARGEST ARMY & VICTORY
    // ------------------------------------------------------------------------

    fun computeLongestRoad(state: GameState, playerId: Int): Int {
        val myEdges = state.edgeOwners.filterValues { it == playerId }.keys
        if (myEdges.isEmpty()) return 0
        val adj = HashMap<Int, MutableList<Pair<Int, Int>>>()
        myEdges.forEach { eId ->
            val e = state.board.edges[eId]
            adj.getOrPut(e.v1) { mutableListOf() }.add(e.v2 to eId)
            adj.getOrPut(e.v2) { mutableListOf() }.add(e.v1 to eId)
        }
        var best = 0
        fun dfs(node: Int, used: MutableSet<Int>, depth: Int) {
            if (depth > best) best = depth
            val owner = state.vertexOwners[node]
            if (depth > 0 && owner != null && owner != playerId) return // opponent cuts road
            val list = adj[node] ?: return
            for ((nextNode, eId) in list) {
                if (used.add(eId)) {
                    dfs(nextNode, used, depth + 1)
                    used.remove(eId)
                }
            }
        }
        adj.keys.forEach { start -> dfs(start, mutableSetOf(), 0) }
        return best
    }

    private fun recomputeAwardsAndWin(state: GameState): GameState {
        // Longest Road (must be >= 5; ties keep current owner)
        var lrOwner = state.longestRoadOwner
        var lrLen = if (lrOwner != null) computeLongestRoad(state, lrOwner) else 4
        if (lrLen < 5) { lrOwner = null; lrLen = 4 }
        for (pId in 0 until 4) {
            val len = computeLongestRoad(state, pId)
            if (len >= 5 && len > lrLen) {
                lrOwner = pId
                lrLen = len
            }
        }

        // Largest Army (must be >= 3; ties keep current owner)
        var laOwner = state.largestArmyOwner
        var laSize = if (laOwner != null) state.players[laOwner].knightsPlayed else 2
        for (pId in 0 until 4) {
            val k = state.players[pId].knightsPlayed
            if (k >= 3 && k > laSize) {
                laOwner = pId
                laSize = k
            }
        }

        val updated = state.copy(
            longestRoadOwner = lrOwner,
            longestRoadLength = lrLen,
            largestArmyOwner = laOwner,
            largestArmySize = laSize
        )
        val active = updated.currentPlayerId
        return if (updated.totalVp(active) >= 10) {
            updated.copy(
                phase = GamePhase.GAME_OVER,
                winnerId = active,
                statusText = "${updated.players[active].name} wins with ${updated.totalVp(active)} VP!"
            )
        } else updated
    }
}
