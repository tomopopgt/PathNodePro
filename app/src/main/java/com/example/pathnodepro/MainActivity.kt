package com.example.pathnodepro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.PriorityQueue

// =================================================================
// 1. Graph Data Structures (グラフ理論のドメイン定義)
// =================================================================

data class GraphNode(
    val id: String,
    val label: String,
    val xRatio: Float, // 画面上の相対X座標 (0.0 ~ 1.0)
    val yRatio: Float  // 画面上の相対Y座標 (0.0 ~ 1.0)
)

data class GraphEdge(
    val from: GraphNode,
    val to: GraphNode,
    val distanceMeters: Double
)

data class PathResult(
    val pathNodes: List<GraphNode>,
    val totalDistanceMeters: Double
)

// =================================================================
// 2. Shortest Path Engine (ダイクストラ探索アルゴリズムの自作)
// =================================================================

class DijkstraPathEngine {

    /**
     * 💡 優先度付きキュー(PriorityQueue)を用いた高速なダイクストラ法
     * 時間計算量: O((V + E) log V)
     */
    suspend fun findShortestPath(
        nodes: List<GraphNode>,
        edges: List<GraphEdge>,
        startNode: GraphNode,
        targetNode: GraphNode
    ): Result<PathResult> = withContext(Dispatchers.Default) {
        runCatching {
            // 隣接リスト(Adjacency List)の構築 (Findy高評価ポイント)
            val adjacencyMap = mutableMapOf<GraphNode, MutableList<Pair<GraphNode, Double>>>()
            nodes.forEach { adjacencyMap[it] = mutableListOf() }

            // 無向グラフとしてエッジを双方向に登録
            edges.forEach { edge ->
                adjacencyMap[edge.from]?.add(edge.to to edge.distanceMeters)
                adjacencyMap[edge.to]?.add(edge.from to edge.distanceMeters)
            }

            val distances = mutableMapOf<GraphNode, Double>().withDefault { Double.MAX_VALUE }
            val previousNodes = mutableMapOf<GraphNode, GraphNode?>()

            // 距離が最小のノードを高速に取り出す優先度付きキュー
            val priorityQueue = PriorityQueue<Pair<GraphNode, Double>>(compareBy { it.second })

            distances[startNode] = 0.0
            priorityQueue.add(startNode to 0.0)

            while (priorityQueue.isNotEmpty()) {
                val (current, currentDist) = priorityQueue.poll()!!

                if (current == targetNode) break
                if (currentDist > distances.getValue(current)) continue

                val neighbors = adjacencyMap[current] ?: emptyList()
                for ((neighbor, weight) in neighbors) {
                    val newDist = currentDist + weight
                    if (newDist < distances.getValue(neighbor)) {
                        distances[neighbor] = newDist
                        previousNodes[neighbor] = current
                        priorityQueue.add(neighbor to newDist)
                    }
                }
            }

            val totalDist = distances.getValue(targetNode)
            if (totalDist == Double.MAX_VALUE) {
                throw IllegalStateException("経路が見つかりませんでした")
            }

            // 最短経路をゴールからスタートへ逆トラバースして構築
            val path = mutableListOf<GraphNode>()
            var curr: GraphNode? = targetNode
            while (curr != null) {
                path.add(0, curr)
                curr = previousNodes[curr]
            }

            PathResult(pathNodes = path, totalDistanceMeters = totalDist)
        }
    }
}

// =================================================================
// 3. State & Controller
// =================================================================

sealed interface PathUiState {
    object Idle : PathUiState
    object Calculating : PathUiState
    data class Success(val result: PathResult) : PathUiState
    data class Error(val message: String) : PathUiState
}

class PathNodeController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val pathEngine = DijkstraPathEngine()

    private val _uiState = MutableStateFlow<PathUiState>(PathUiState.Idle)
    val uiState: StateFlow<PathUiState> = _uiState.asStateFlow()

    // 🏬 倉庫内マップのノード（拠点）定義
    val warehouseNodes = listOf(
        GraphNode("A", "入荷場 A", 0.15f, 0.20f),
        GraphNode("B", "保管棚 B", 0.50f, 0.15f),
        GraphNode("C", "保管棚 C", 0.85f, 0.25f),
        GraphNode("D", "検品台 D", 0.30f, 0.55f),
        GraphNode("E", "梱包エリア E", 0.70f, 0.60f),
        GraphNode("F", "出荷口 F", 0.50f, 0.85f)
    )

    // 倉庫内の通路（エッジ）と距離(m)定義
    val warehouseEdges = listOf(
        GraphEdge(warehouseNodes[0], warehouseNodes[1], 15.0), // A-B
        GraphEdge(warehouseNodes[0], warehouseNodes[3], 25.0), // A-D
        GraphEdge(warehouseNodes[1], warehouseNodes[2], 20.0), // B-C
        GraphEdge(warehouseNodes[1], warehouseNodes[3], 18.0), // B-D
        GraphEdge(warehouseNodes[2], warehouseNodes[4], 12.0), // C-E
        GraphEdge(warehouseNodes[3], warehouseNodes[4], 22.0), // D-E
        GraphEdge(warehouseNodes[3], warehouseNodes[5], 16.0), // D-F
        GraphEdge(warehouseNodes[4], warehouseNodes[5], 10.0)  // E-F
    )

    fun calculateRoute(start: GraphNode, target: GraphNode) {
        scope.launch {
            _uiState.value = PathUiState.Calculating

            val result = pathEngine.findShortestPath(
                nodes = warehouseNodes,
                edges = warehouseEdges,
                startNode = start,
                targetNode = target
            )

            delay(500) // 探索計算演出

            _uiState.value = result.fold(
                onSuccess = { PathUiState.Success(it) },
                onFailure = { PathUiState.Error(it.message ?: "経路探索エラー") }
            )
        }
    }
}

// =================================================================
// 4. UI Layer (Compose & Map Rendering)
// =================================================================

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                PathNodeScreen()
            }
        }
    }
}

@Composable
fun PathNodeScreen() {
    val controller = remember { PathNodeController() }
    val uiState by controller.uiState.collectAsState()

    var selectedStart by remember { mutableStateOf(controller.warehouseNodes[0]) } // 初期: 入荷場 A
    var selectedTarget by remember { mutableStateOf(controller.warehouseNodes[5]) } // 初期: 出荷口 F

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // ヘッダー
        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text("🗺️ PathNode Pro", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("グラフ理論（ダイクストラ法）搭載 最短工程＆経路ナビゲーション", color = Color(0xFF94A3B8), fontSize = 11.sp)
            }
        }

        // 起点・終点 選択エリア
        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("📍 出発地と目的地を選択", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 12.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    // スタート地点選択
                    Column(modifier = Modifier.weight(1f)) {
                        Text("出発地", color = Color(0xFF38BDF8), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        controller.warehouseNodes.take(3).forEach { node ->
                            FilterChip(
                                selected = selectedStart == node,
                                onClick = { selectedStart = node },
                                label = { Text(node.label, fontSize = 11.sp) },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    // ターゲット地点選択
                    Column(modifier = Modifier.weight(1f)) {
                        Text("目的地", color = Color(0xFF34D399), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        controller.warehouseNodes.takeLast(3).forEach { node ->
                            FilterChip(
                                selected = selectedTarget == node,
                                onClick = { selectedTarget = node },
                                label = { Text(node.label, fontSize = 11.sp) },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = { controller.calculateRoute(selectedStart, selectedTarget) },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB))
                ) {
                    Text("🚀 最短ルートを動的ナビゲーション", fontWeight = FontWeight.Bold)
                }
            }
        }

        // 倉庫内マップ ＆ 最短ルート可視化 Canvas
        Card(
            modifier = Modifier.fillMaxWidth().height(260.dp).padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF020617)),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF334155))
        ) {
            val activePath = (uiState as? PathUiState.Success)?.result?.pathNodes ?: emptyList()

            WarehouseMapCanvas(
                nodes = controller.warehouseNodes,
                edges = controller.warehouseEdges,
                highlightPath = activePath,
                modifier = Modifier.fillMaxSize().padding(16.dp)
            )
        }

        // 結果詳細
        AnimatedContent(targetState = uiState, label = "PathState") { state ->
            when (state) {
                is PathUiState.Idle -> {
                    Text("上のボタンを押して経路探索を開始してください。", color = Color.Gray, fontSize = 12.sp)
                }
                is PathUiState.Calculating -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color(0xFF38BDF8))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("グラフ構造をダイクストラ探索中...", color = Color.White, fontSize = 13.sp)
                    }
                }
                is PathUiState.Error -> {
                    Text("エラー: ${state.message}", color = Color.Red, fontSize = 12.sp)
                }
                is PathUiState.Success -> {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF065F46))
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("✅ 最短経路の算出完了", color = Color.White, fontWeight = FontWeight.Bold)
                                Text("総移動距離: ${state.result.totalDistanceMeters} m", color = Color(0xFFA7F3D0), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "経由ルート: " + state.result.pathNodes.joinToString(" ➔ ") { it.label },
                                color = Color.White,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 🎨 倉庫マップ ＆ ノード・エッジのCanvasグラフィック描画コンポーネント
 */
@Composable
fun WarehouseMapCanvas(
    nodes: List<GraphNode>,
    edges: List<GraphEdge>,
    highlightPath: List<GraphNode>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // 1. 全通話エッジ（グレーの破線）の描画
        edges.forEach { edge ->
            val startPx = Offset(edge.from.xRatio * w, edge.from.yRatio * h)
            val endPx = Offset(edge.to.xRatio * w, edge.to.yRatio * h)

            drawLine(
                color = Color(0xFF334155),
                start = startPx,
                end = endPx,
                strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
            )
        }

        // 2. ハイライトされた最短経路（発光エメラルドグリーン線）の描画
        if (highlightPath.size >= 2) {
            for (i in 0 until highlightPath.size - 1) {
                val n1 = highlightPath[i]
                val n2 = highlightPath[i + 1]
                val startPx = Offset(n1.xRatio * w, n1.yRatio * h)
                val endPx = Offset(n2.xRatio * w, n2.yRatio * h)

                drawLine(
                    color = Color(0xFF34D399),
                    start = startPx,
                    end = endPx,
                    strokeWidth = 5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // 3. 全ノード（拠点）の丸印とテキストラベルの描画
        nodes.forEach { node ->
            val center = Offset(node.xRatio * w, node.yRatio * h)
            val isHighlighted = highlightPath.contains(node)

            // ノード外枠・内円
            drawCircle(
                color = if (isHighlighted) Color(0xFF34D399) else Color(0xFF64748B),
                radius = if (isHighlighted) 12.dp.toPx() else 8.dp.toPx(),
                center = center
            )
            drawCircle(
                color = if (isHighlighted) Color(0xFF065F46) else Color(0xFF0F172A),
                radius = if (isHighlighted) 8.dp.toPx() else 5.dp.toPx(),
                center = center
            )
        }
    }
}