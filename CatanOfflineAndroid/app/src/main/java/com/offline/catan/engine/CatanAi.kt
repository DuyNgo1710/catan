package com.offline.catan.engine

import com.offline.catan.model.BuildingType
import com.offline.catan.model.CatanBoardBuilder
import com.offline.catan.model.CatanCosts
import com.offline.catan.model.DevCardType
import com.offline.catan.model.GamePhase
import com.offline.catan.model.GameState
import com.offline.catan.model.ResourceType
import kotlin.random.Random

/**
 * Neutral, balanced Catan AI.
 * All 3 AI bots use the exact same objective heuristic with zero human targeting,
 * zero rubber-banding, and zero hidden resource advantages.
 */
object CatanAi {

    private fun scoreVertex(state: GameState, vertexId: Int, playerId: Int): Double {
        val v = state.board.vertices[vertexId]
        var pips = 0.0
        val resSet = mutableSetOf<ResourceType>()
        v.adjHexIds.forEach { hId ->
            val h = state.board.hexes[hId]
            val r = h.terrain.resource ?: return@forEach
            pips += CatanBoardBuilder.pipCount(h.number)
            resSet.add(r)
        }
        // Small bonus for resource diversity & useful harbor access
        var bonus = resSet.size * 0.85
        state.board.harbors.forEach { harbor ->
            if (vertexId in harbor.vertexIds) {
                bonus += if (harbor.resource == null) 1.2 else 0.9
            }
        }
        // Mild preference for resources the player doesn't already cover
        val ownedRes = mutableSetOf<ResourceType>()
        state.vertexOwners.forEach { (ov, owner) ->
            if (owner == playerId) {
                state.board.vertices[ov].adjHexIds.forEach { hId ->
                    state.board.hexes[hId].terrain.resource?.let { ownedRes.add(it) }
                }
            }
        }
        resSet.forEach { if (it !in ownedRes) bonus += 0.6 }
        return pips + bonus
    }

    fun pickSetupSettlement(state: GameState, random: Random = Random.Default): Int {
        val valid = CatanEngine.validSetupSettlementVertices(state)
        val pId = state.currentPlayerId
        return valid.maxByOrNull { vId -> scoreVertex(state, vId, pId) + random.nextDouble(0.0, 0.25) }
            ?: valid.first()
    }

    fun pickSetupRoad(state: GameState): Int {
        val valid = CatanEngine.validSetupRoadEdges(state)
        val lastV = state.lastSetupSettlementVertex ?: return valid.first()
        val pId = state.currentPlayerId
        return valid.maxByOrNull { eId ->
            val e = state.board.edges[eId]
            val other = if (e.v1 == lastV) e.v2 else e.v1
            val nextBest = state.board.vertices[other].adjVertexIds
                .filter { CatanEngine.satisfiesDistanceRule(state, it) }
                .maxOfOrNull { scoreVertex(state, it, pId) } ?: 0.0
            nextBest
        } ?: valid.first()
    }

    fun pickDiscard(state: GameState, playerId: Int): Map<ResourceType, Int> {
        val p = state.players[playerId]
        val needed = p.totalResources() / 2
        val counts = p.resources.toMutableMap()
        val discard = mutableMapOf<ResourceType, Int>()
        repeat(needed) {
            // Neutral: discard whichever resource currently has the largest surplus
            val pick = ResourceType.entries.maxByOrNull { counts[it] ?: 0 } ?: ResourceType.WOOD
            counts[pick] = (counts[pick] ?: 1) - 1
            discard[pick] = (discard[pick] ?: 0) + 1
        }
        return discard
    }

    fun pickRobberHex(state: GameState): Int {
        val pId = state.currentPlayerId
        val valid = CatanEngine.validRobberHexes(state)
        return valid.maxByOrNull { hId ->
            val h = state.board.hexes[hId]
            val pips = CatanBoardBuilder.pipCount(h.number)
            var selfPenalty = 0.0
            var oppValue = 0.0
            val seenOpp = mutableSetOf<Int>()
            h.vertexIds.forEach { vId ->
                val owner = state.vertexOwners[vId] ?: return@forEach
                val mult = if (state.vertexBuildings[vId] == BuildingType.CITY) 2.0 else 1.0
                if (owner == pId) {
                    selfPenalty += pips * mult * 2.0
                } else {
                    // Strictly neutral: score all opponents purely by pip impact & visible VP
                    val vpWeight = 1.0 + state.visibleVp(owner) * 0.15
                    oppValue += pips * mult * vpWeight
                    if (seenOpp.add(owner) && state.players[owner].totalResources() > 0) {
                        oppValue += 1.5
                    }
                }
            }
            oppValue - selfPenalty
        } ?: valid.first()
    }

    fun pickStealTarget(state: GameState): Int {
        // Strictly neutral: steal from the candidate with highest visible VP (ties: most cards)
        return state.stealCandidates.maxWithOrNull(
            compareBy({ state.visibleVp(it) }, { state.players[it].totalResources() })
        ) ?: state.stealCandidates.first()
    }

    /** Executes one atomic AI step so the UI can animate turns smoothly. */
    fun takeOneStep(state: GameState, random: Random = Random.Default): GameState {
        val pId = state.currentPlayerId
        return when (state.phase) {
            GamePhase.SETUP_SETTLEMENT -> CatanEngine.placeSetupSettlement(state, pickSetupSettlement(state, random))
            GamePhase.SETUP_ROAD -> CatanEngine.placeSetupRoad(state, pickSetupRoad(state))
            GamePhase.WAIT_ROLL -> CatanEngine.rollDice(state, random)
            GamePhase.DISCARD -> {
                val dId = state.discardQueue.firstOrNull() ?: return state
                CatanEngine.discardCards(state, dId, pickDiscard(state, dId))
            }
            GamePhase.MOVE_ROBBER -> CatanEngine.moveRobber(state, pickRobberHex(state))
            GamePhase.STEAL -> CatanEngine.stealFrom(state, pickStealTarget(state), random)
            GamePhase.ROAD_BUILDING_CARD -> {
                val edges = CatanEngine.validBuildRoadEdges(state, pId)
                if (edges.isEmpty()) CatanEngine.endTurn(state)
                else CatanEngine.buildRoad(state, pickBestExpansionRoad(state, pId, edges), free = true)
            }
            GamePhase.MAIN_TURN -> takeMainTurnStep(state, pId, random)
            GamePhase.GAME_OVER -> state
        }
    }

    private fun pickBestExpansionRoad(state: GameState, pId: Int, edges: Set<Int>): Int =
        edges.maxByOrNull { eId ->
            val e = state.board.edges[eId]
            val s1 = if (CatanEngine.satisfiesDistanceRule(state, e.v1)) scoreVertex(state, e.v1, pId) else 0.0
            val s2 = if (CatanEngine.satisfiesDistanceRule(state, e.v2)) scoreVertex(state, e.v2, pId) else 0.0
            maxOf(s1, s2)
        } ?: edges.first()

    private fun takeMainTurnStep(state: GameState, pId: Int, random: Random): GameState {
        val p = state.players[pId]

        // 1. Upgrade a City if affordable
        if (p.has(CatanCosts.CITY)) {
            val cities = CatanEngine.validUpgradeCityVertices(state, pId)
            if (cities.isNotEmpty()) {
                val best = cities.maxByOrNull { scoreVertex(state, it, pId) }!!
                return CatanEngine.upgradeCity(state, best)
            }
        }

        // 2. Build a Settlement if affordable
        if (p.has(CatanCosts.SETTLEMENT)) {
            val spots = CatanEngine.validBuildSettlementVertices(state, pId)
            if (spots.isNotEmpty()) {
                val best = spots.maxByOrNull { scoreVertex(state, it, pId) }!!
                return CatanEngine.buildSettlement(state, best)
            }
        }

        // 3. Play helpful Dev card (neutral logic)
        if (!state.playedDevThisTurn) {
            when {
                CatanEngine.canPlayDevCard(state, pId, DevCardType.KNIGHT) &&
                    state.board.hexes[state.robberHexId].vertexIds.any { state.vertexOwners[it] == pId } ->
                    return CatanEngine.playKnight(state)
                CatanEngine.canPlayDevCard(state, pId, DevCardType.ROAD_BUILDING) ->
                    return CatanEngine.playRoadBuilding(state)
                CatanEngine.canPlayDevCard(state, pId, DevCardType.YEAR_OF_PLENTY) -> {
                    val missing = ResourceType.entries.sortedBy { p.count(it) }.take(2)
                    return CatanEngine.playYearOfPlenty(state, missing[0], missing.getOrElse(1) { missing[0] })
                }
                CatanEngine.canPlayDevCard(state, pId, DevCardType.MONOPOLY) -> {
                    val target = ResourceType.entries.maxByOrNull { r ->
                        (0 until 4).filter { it != pId }.sumOf { state.players[it].count(r) }
                    } ?: ResourceType.WHEAT
                    val totalOut = (0 until 4).filter { it != pId }.sumOf { state.players[it].count(target) }
                    if (totalOut >= 3) return CatanEngine.playMonopoly(state, target)
                }
            }
        }

        // 4. Smart bank/harbor trade when surplus exists and we lack 1 card for Settlement or City
        val targetCost = when {
            CatanEngine.validUpgradeCityVertices(state, pId).isNotEmpty() && p.count(ResourceType.ORE) >= 2 -> CatanCosts.CITY
            CatanEngine.validBuildSettlementVertices(state, pId).isNotEmpty() -> CatanCosts.SETTLEMENT
            else -> null
        }
        if (targetCost != null) {
            val missing = ResourceType.entries.firstOrNull { r -> p.count(r) < (targetCost[r] ?: 0) && (state.bank[r] ?: 0) > 0 }
            if (missing != null) {
                val donor = ResourceType.entries.firstOrNull { r ->
                    r != missing && p.count(r) - (targetCost[r] ?: 0) >= CatanEngine.tradeRate(state, pId, r)
                }
                if (donor != null) return CatanEngine.tradeWithBank(state, donor, missing)
            }
        }

        // 5. Build a Road if affordable & useful (to stay under 7 cards or expand)
        if (p.has(CatanCosts.ROAD) && CatanEngine.validBuildSettlementVertices(state, pId).isEmpty()) {
            val edges = CatanEngine.validBuildRoadEdges(state, pId)
            if (edges.isNotEmpty() && (p.totalResources() >= 5 || random.nextDouble() < 0.65)) {
                return CatanEngine.buildRoad(state, pickBestExpansionRoad(state, pId, edges))
            }
        }

        // 6. Buy Dev Card if affordable and deck non-empty
        if (p.has(CatanCosts.DEV_CARD) && state.devDeck.isNotEmpty() && (p.totalResources() >= 5 || random.nextDouble() < 0.55)) {
            return CatanEngine.buyDevCard(state)
        }

        // 7. Generic surplus trade if over 7 cards
        if (p.totalResources() > 7) {
            val donor = ResourceType.entries.maxByOrNull { p.count(it) - CatanEngine.tradeRate(state, pId, it) }
            if (donor != null && p.count(donor) >= CatanEngine.tradeRate(state, pId, donor)) {
                val receive = ResourceType.entries.minByOrNull { p.count(it) } ?: ResourceType.ORE
                if (receive != donor && (state.bank[receive] ?: 0) > 0) {
                    return CatanEngine.tradeWithBank(state, donor, receive)
                }
            }
        }

        return CatanEngine.endTurn(state)
    }
}
