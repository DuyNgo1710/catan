package com.offline.catan.model

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class ResourceType(
    val label: String,
    val emoji: String,
    val color: Color,
    val lightColor: Color
) {
    WOOD("Wood", "🌲", Color(0xFF2D6A4F), Color(0xFFD8F3DC)),
    BRICK("Brick", "🧱", Color(0xFFB4533C), Color(0xFFFDE2D8)),
    SHEEP("Sheep", "🐑", Color(0xFF7CB342), Color(0xFFEAF7D8)),
    WHEAT("Wheat", "🌾", Color(0xFFD4A017), Color(0xFFFEF3C7)),
    ORE("Ore", "🪨", Color(0xFF64748B), Color(0xFFE2E8F0))
}

enum class TerrainType(
    val label: String,
    val emoji: String,
    val resource: ResourceType?,
    val fill: Color
) {
    FOREST("Forest", "🌲", ResourceType.WOOD, Color(0xFF40916C)),
    HILLS("Hills", "🧱", ResourceType.BRICK, Color(0xFFC96A4B)),
    PASTURE("Pasture", "🐑", ResourceType.SHEEP, Color(0xFF9CCC65)),
    FIELDS("Fields", "🌾", ResourceType.WHEAT, Color(0xFFF1C453)),
    MOUNTAINS("Mountains", "🪨", ResourceType.ORE, Color(0xFF94A3B8)),
    DESERT("Desert", "🏜️", null, Color(0xFFE6D3A7))
}

enum class DevCardType(val label: String, val emoji: String, val shortHint: String) {
    KNIGHT("Knight", "⚔️", "Move robber & steal 1"),
    VICTORY_POINT("VP Card", "⭐", "+1 hidden Victory Point"),
    ROAD_BUILDING("Road Build", "🛤️", "Place 2 free roads"),
    YEAR_OF_PLENTY("Plenty", "🎁", "Take 2 free resources"),
    MONOPOLY("Monopoly", "👑", "Claim 1 resource from all")
}

enum class BuildingType { NONE, SETTLEMENT, CITY }

enum class GamePhase {
    SETUP_SETTLEMENT,
    SETUP_ROAD,
    WAIT_ROLL,
    DISCARD,
    MOVE_ROBBER,
    STEAL,
    MAIN_TURN,
    ROAD_BUILDING_CARD,
    GAME_OVER
}

enum class BuildMode { NONE, ROAD, SETTLEMENT, CITY }

data class Harbor(
    val id: Int,
    val resource: ResourceType?, // null = 3:1 generic
    val vertexIds: List<Int>,
    val outX: Float,
    val outY: Float
) {
    val label: String get() = if (resource == null) "3:1" else "2:1 ${resource.emoji}"
}

data class HexTile(
    val id: Int,
    val q: Int,
    val r: Int,
    val cx: Float,
    val cy: Float,
    val terrain: TerrainType,
    val number: Int?, // null for Desert
    val vertexIds: List<Int>
)

data class VertexNode(
    val id: Int,
    val x: Float,
    val y: Float,
    val adjHexIds: List<Int>,
    val adjVertexIds: List<Int>,
    val adjEdgeIds: List<Int>
)

data class EdgeNode(
    val id: Int,
    val v1: Int,
    val v2: Int
)

data class BoardTopology(
    val hexes: List<HexTile>,
    val vertices: List<VertexNode>,
    val edges: List<EdgeNode>,
    val harbors: List<Harbor>
)

data class PlayerState(
    val id: Int,
    val name: String,
    val isHuman: Boolean,
    val color: Color,
    val softColor: Color,
    val resources: Map<ResourceType, Int> = ResourceType.entries.associateWith { 0 },
    val devCards: List<DevCardType> = emptyList(),
    val newDevCardsThisTurn: List<DevCardType> = emptyList(),
    val knightsPlayed: Int = 0,
    val settlementsLeft: Int = 5,
    val citiesLeft: Int = 4,
    val roadsLeft: Int = 15
) {
    fun totalResources(): Int = resources.values.sum()
    fun count(r: ResourceType): Int = resources[r] ?: 0
    fun has(cost: Map<ResourceType, Int>): Boolean = cost.all { (r, n) -> count(r) >= n }
}

data class GameState(
    val board: BoardTopology,
    val players: List<PlayerState>,
    val vertexOwners: Map<Int, Int> = emptyMap(),
    val vertexBuildings: Map<Int, BuildingType> = emptyMap(),
    val edgeOwners: Map<Int, Int> = emptyMap(),
    val robberHexId: Int,
    val bank: Map<ResourceType, Int> = ResourceType.entries.associateWith { 19 },
    val devDeck: List<DevCardType>,
    val phase: GamePhase = GamePhase.SETUP_SETTLEMENT,
    val setupRound: Int = 1, // 1 or 2
    val lastSetupSettlementVertex: Int? = null,
    val currentPlayerId: Int = 0,
    val lastRoll: Pair<Int, Int>? = null,
    val discardQueue: List<Int> = emptyList(),
    val stealCandidates: List<Int> = emptyList(),
    val freeRoadsLeft: Int = 0,
    val playedDevThisTurn: Boolean = false,
    val longestRoadOwner: Int? = null,
    val longestRoadLength: Int = 4,
    val largestArmyOwner: Int? = null,
    val largestArmySize: Int = 2,
    val winnerId: Int? = null,
    val statusText: String = "Place your 1st settlement"
) {
    val activePlayer: PlayerState get() = players[currentPlayerId]
    val humanPlayer: PlayerState get() = players[0]

    fun visibleVp(playerId: Int): Int {
        var vp = 0
        vertexOwners.forEach { (vId, owner) ->
            if (owner == playerId) {
                vp += when (vertexBuildings[vId] ?: BuildingType.NONE) {
                    BuildingType.SETTLEMENT -> 1
                    BuildingType.CITY -> 2
                    BuildingType.NONE -> 0
                }
            }
        }
        if (longestRoadOwner == playerId) vp += 2
        if (largestArmyOwner == playerId) vp += 2
        return vp
    }

    fun totalVp(playerId: Int): Int {
        val hidden = players[playerId].devCards.count { it == DevCardType.VICTORY_POINT } +
            players[playerId].newDevCardsThisTurn.count { it == DevCardType.VICTORY_POINT }
        return visibleVp(playerId) + hidden
    }
}

object CatanCosts {
    val ROAD = mapOf(ResourceType.WOOD to 1, ResourceType.BRICK to 1)
    val SETTLEMENT = mapOf(
        ResourceType.WOOD to 1,
        ResourceType.BRICK to 1,
        ResourceType.SHEEP to 1,
        ResourceType.WHEAT to 1
    )
    val CITY = mapOf(ResourceType.WHEAT to 2, ResourceType.ORE to 3)
    val DEV_CARD = mapOf(ResourceType.SHEEP to 1, ResourceType.WHEAT to 1, ResourceType.ORE to 1)
}

object CatanBoardBuilder {
    private val SQRT3 = sqrt(3.0).toFloat()

    // Standard axial coordinates for 19-hex Catan island (radius 2)
    private val AXIAL_COORDS: List<Pair<Int, Int>> = buildList {
        for (r in -2..2) {
            val qMin = maxOf(-2, -r - 2)
            val qMax = minOf(2, -r + 2)
            for (q in qMin..qMax) add(q to r)
        }
    }

    private val TERRAIN_POOL = listOf(
        TerrainType.FOREST, TerrainType.FOREST, TerrainType.FOREST, TerrainType.FOREST,
        TerrainType.PASTURE, TerrainType.PASTURE, TerrainType.PASTURE, TerrainType.PASTURE,
        TerrainType.FIELDS, TerrainType.FIELDS, TerrainType.FIELDS, TerrainType.FIELDS,
        TerrainType.HILLS, TerrainType.HILLS, TerrainType.HILLS,
        TerrainType.MOUNTAINS, TerrainType.MOUNTAINS, TerrainType.MOUNTAINS,
        TerrainType.DESERT
    )

    private val NUMBER_POOL = listOf(
        2, 3, 3, 4, 4, 5, 5, 6, 6, 8, 8, 9, 9, 10, 10, 11, 11, 12
    )

    private val HARBOR_POOL: List<ResourceType?> = listOf(
        null, null, null, null,
        ResourceType.WOOD, ResourceType.BRICK,
        ResourceType.SHEEP, ResourceType.WHEAT, ResourceType.ORE
    )

    fun build(random: kotlin.random.Random = kotlin.random.Random.Default): BoardTopology {
        val terrains = TERRAIN_POOL.shuffled(random)
        val nonDesertIndices = terrains.indices.filter { terrains[it] != TerrainType.DESERT }
        var numbers = NUMBER_POOL.shuffled(random)
        // Official Catan balance rule: never place two red tokens (6 or 8) adjacent
        for (attempt in 0 until 500) {
            val cand = NUMBER_POOL.shuffled(random)
            val redCoords = nonDesertIndices
                .filterIndexed { i, _ -> cand[i] == 6 || cand[i] == 8 }
                .map { AXIAL_COORDS[it] }
            var adjRed = false
            for (i in redCoords.indices) {
                for (j in i + 1 until redCoords.size) {
                    val dq = redCoords[i].first - redCoords[j].first
                    val dr = redCoords[i].second - redCoords[j].second
                    if (maxOf(kotlin.math.abs(dq), kotlin.math.abs(dr), kotlin.math.abs(dq + dr)) == 1) {
                        adjRed = true
                        break
                    }
                }
                if (adjRed) break
            }
            if (!adjRed) {
                numbers = cand
                break
            }
        }
        val numberQueue = numbers.toMutableList()

        // Normalized pointy-top hex coordinates with radius = 1f
        val vertexKeyToId = LinkedHashMap<Pair<Int, Int>, Int>()
        val vertexPositions = ArrayList<Pair<Float, Float>>()
        val hexVerts = ArrayList<List<Int>>()
        val hexCenters = ArrayList<Pair<Float, Float>>()

        fun getOrCreateVertex(x: Float, y: Float): Int {
            val key = (x * 1000f).roundToInt() to (y * 1000f).roundToInt()
            vertexKeyToId[key]?.let { return it }
            val id = vertexPositions.size
            vertexKeyToId[key] = id
            vertexPositions.add(x to y)
            return id
        }

        AXIAL_COORDS.forEach { (q, r) ->
            val cx = SQRT3 * (q + r / 2f)
            val cy = 1.5f * r
            hexCenters.add(cx to cy)
            val vIds = (0 until 6).map { i ->
                val angle = ((60 * i - 30) * PI / 180.0)
                getOrCreateVertex(cx + cos(angle).toFloat(), cy + sin(angle).toFloat())
            }
            hexVerts.add(vIds)
        }

        val edgeKeyToId = LinkedHashMap<Pair<Int, Int>, Int>()
        val edgeHexCount = HashMap<Int, Int>()
        val edges = ArrayList<EdgeNode>()
        val vertexAdjHexes = Array(vertexPositions.size) { mutableListOf<Int>() }
        val vertexAdjVerts = Array(vertexPositions.size) { mutableSetOf<Int>() }
        val vertexAdjEdges = Array(vertexPositions.size) { mutableSetOf<Int>() }

        hexVerts.forEachIndexed { hId, vIds ->
            vIds.forEach { v -> vertexAdjHexes[v].add(hId) }
            for (i in 0 until 6) {
                val a = vIds[i]
                val b = vIds[(i + 1) % 6]
                val key = if (a < b) a to b else b to a
                val eId = edgeKeyToId.getOrPut(key) {
                    val id = edges.size
                    edges.add(EdgeNode(id, key.first, key.second))
                    id
                }
                edgeHexCount[eId] = (edgeHexCount[eId] ?: 0) + 1
                vertexAdjVerts[a].add(b)
                vertexAdjVerts[b].add(a)
                vertexAdjEdges[a].add(eId)
                vertexAdjEdges[b].add(eId)
            }
        }

        val hexes = AXIAL_COORDS.mapIndexed { hId, (q, r) ->
            val t = terrains[hId]
            val num = if (t == TerrainType.DESERT) null else numberQueue.removeAt(0)
            HexTile(
                id = hId,
                q = q,
                r = r,
                cx = hexCenters[hId].first,
                cy = hexCenters[hId].second,
                terrain = t,
                number = num,
                vertexIds = hexVerts[hId]
            )
        }

        val vertices = vertexPositions.mapIndexed { vId, (x, y) ->
            VertexNode(
                id = vId,
                x = x,
                y = y,
                adjHexIds = vertexAdjHexes[vId].toList(),
                adjVertexIds = vertexAdjVerts[vId].toList(),
                adjEdgeIds = vertexAdjEdges[vId].toList()
            )
        }

        // Select 9 evenly spaced coastal edges around the perimeter sorted by polar angle
        val coastalEdges = edges.filter { edgeHexCount[it.id] == 1 }
            .sortedBy { e ->
                val mx = (vertices[e.v1].x + vertices[e.v2].x) / 2f
                val my = (vertices[e.v1].y + vertices[e.v2].y) / 2f
                kotlin.math.atan2(my.toDouble(), mx.toDouble())
            }
        val harborResources = HARBOR_POOL.shuffled(random)
        val harbors = (0 until 9).map { idx ->
            val edgeIdx = (idx * coastalEdges.size) / 9
            val e = coastalEdges[edgeIdx]
            val mx = (vertices[e.v1].x + vertices[e.v2].x) / 2f
            val my = (vertices[e.v1].y + vertices[e.v2].y) / 2f
            val len = sqrt((mx * mx + my * my).toDouble()).toFloat().coerceAtLeast(0.01f)
            Harbor(
                id = idx,
                resource = harborResources[idx],
                vertexIds = listOf(e.v1, e.v2),
                outX = mx + (mx / len) * 0.56f,
                outY = my + (my / len) * 0.56f
            )
        }

        return BoardTopology(hexes, vertices, edges, harbors)
    }

    fun pipCount(number: Int?): Int = when (number) {
        2, 12 -> 1
        3, 11 -> 2
        4, 10 -> 3
        5, 9 -> 4
        6, 8 -> 5
        else -> 0
    }
}
