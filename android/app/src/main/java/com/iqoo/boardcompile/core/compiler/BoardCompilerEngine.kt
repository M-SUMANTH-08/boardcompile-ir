package com.iqoo.boardcompile.core.compiler

import android.database.sqlite.SQLiteDatabase
import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.PI
import kotlin.math.min

enum class GraphDomain(val displayLabel: String) {
    BIOLOGY("Biology"),
    BUSINESS("Business"),
    SOFTWARE("Software"),
    DATABASE("Database"),
    MATH("Math"),
    PHYSICS("Physics"),
    ENGINEERING("Engineering"),
    PROCESS("Process"),
    GENERAL("General"),
}

enum class NodeType {
    START,
    PROCESS,
    DECISION,
    DATABASE,
    ERROR,
    END,
    CONCEPT,
}

enum class EdgeCondition {
    TRUE,
    FALSE,
    ALWAYS,
}

enum class DiagnosticSeverity {
    ERROR,
    WARNING,
    INFO,
}

/**
 * Normalized `[0f..1f]` bounding box in captured image space (top-left origin)
 * used for real AR diagnostic overlays.
 */
data class NormalizedBBox(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

data class GraphNode(
    val id: String,
    val label: String,
    val type: NodeType,
    val bbox: NormalizedBBox? = null,
)

data class GraphEdge(
    val from: String,
    val to: String,
    val label: String = "",
    val condition: EdgeCondition = EdgeCondition.ALWAYS,
)

data class GraphDiagnostic(
    val code: String,
    val severity: DiagnosticSeverity,
    val message: String,
    val nodeIds: List<String> = emptyList(),
)

@Immutable
data class ExamPrepSpec(
    val vivaQuestions: List<String> = emptyList(),
    val commonTraps: List<String> = emptyList(),
    val quickRevisionBullets: List<String> = emptyList(),
)

enum class SimulationMode {
    PATHWAY_KNOCKOUT,
    FORMULA_SLIDERS,
    FUNNEL_THROUGHPUT,
    SQL_QUERY,
}

enum class SimulationControlType {
    TOGGLE,
    SLIDER,
}

@Immutable
data class SimulationControl(
    val id: String,
    val label: String,
    val type: SimulationControlType,
    val min: Float? = null,
    val max: Float? = null,
    val step: Float? = null,
    val defaultBool: Boolean = false,
    val defaultNum: Float = 0f,
    val unit: String = "",
    val affectedNodeIds: List<String> = emptyList(),
    val impactSummary: String = "",
)

@Immutable
data class SimulationSpec(
    val mode: SimulationMode,
    val title: String,
    val controls: List<SimulationControl> = emptyList(),
    val sampleQuerySql: String = "",
)

enum class SandboxNodeStatus {
    ACTIVE,
    STALLED,
    BOTTLENECK,
}

@Immutable
data class SandboxControlEval(
    val control: SimulationControl,
    val boolValue: Boolean,
    val numValue: Float,
    val triggered: Boolean,
    val severity: SandboxNodeStatus,
    val affectedNodeIds: List<String>,
    val metricLabel: String,
)

@Immutable
data class SandboxEvaluationResult(
    val nodeStatuses: Map<String, SandboxNodeStatus>,
    val stalledNodeIds: List<String>,
    val bottleneckNodeIds: List<String>,
    val throughputPercent: Int,
    val liveMetrics: List<Pair<String, String>>,
    val alerts: List<String>,
    val controlEvaluations: List<SandboxControlEval>,
)

fun hasWorkflowGraph(ir: GraphIR): Boolean {
    val workflowDomains = setOf(
        GraphDomain.SOFTWARE,
        GraphDomain.DATABASE,
        GraphDomain.BUSINESS,
        GraphDomain.BIOLOGY,
        GraphDomain.PROCESS,
    )
    return workflowDomains.contains(ir.domain) && ir.edges.isNotEmpty() && ir.nodes.size >= 2
}

data class GraphIR(
    val domain: GraphDomain,
    val title: String,
    val version: Int,
    val summary: String,
    val spokenOverrideApplied: String = "",
    val nodes: List<GraphNode>,
    val edges: List<GraphEdge>,
    val diagnostics: List<GraphDiagnostic> = emptyList(),
    val equations: List<String> = emptyList(),
    val takeaways: List<String> = emptyList(),
    val sqlDdl: String = "",
    val sampleQuerySql: String = "",
    val mermaid: String = "",
    val simulation: SimulationSpec? = null,
    val examPrep: ExamPrepSpec? = null,
)

data class SqlTableSchema(
    val name: String,
    val columns: List<String>,
    val rowCount: Int,
)

data class SqlVerificationResult(
    val ok: Boolean,
    val tablesCreated: List<String>,
    val tableDetails: List<SqlTableSchema>,
    val statementsExecuted: Int,
    val executionMs: Double,
    val error: String?,
    val queryColumns: List<String> = emptyList(),
    val queryRows: List<List<String>> = emptyList(),
    val queryError: String? = null,
)

data class RenamedNodeDiff(
    val id: String,
    val fromLabel: String,
    val toLabel: String,
    val fromType: NodeType,
    val toType: NodeType,
)

data class BoardDiffResult(
    val fromVersion: Int,
    val toVersion: Int,
    val addedNodes: List<GraphNode>,
    val removedNodes: List<GraphNode>,
    val renamedNodes: List<RenamedNodeDiff>,
    val unchangedNodes: List<GraphNode>,
    val addedEdges: List<GraphEdge>,
    val removedEdges: List<GraphEdge>,
    val unchangedEdges: List<GraphEdge>,
    val sqlChanged: Boolean,
    val equationsChanged: Boolean,
    val hasChanges: Boolean,
    val summaryLines: List<String>,
)

enum class StepRunStatus {
    IDLE,
    RUNNING,
    COMPLETED,
    HALTED_LOOP,
    ERROR,
}

data class StepTraceItem(
    val step: Int,
    val nodeId: String,
    val nodeLabel: String,
    val note: String,
)

data class StepRunState(
    val currentNodeId: String? = null,
    val visitedNodeIds: List<String> = emptyList(),
    val stepCount: Int = 0,
    val status: StepRunStatus = StepRunStatus.IDLE,
    val branchCondition: Boolean = true,
    val visitCounts: Map<String, Int> = emptyMap(),
    val trace: List<StepTraceItem> = emptyList(),
    val statusMessage: String = "Tap Step Run to walk through graph",
)

object GraphLinter {
    private val structuralDomains = setOf(
        GraphDomain.SOFTWARE,
        GraphDomain.DATABASE,
    )

    private val deterministicCodes = setOf(
        "INFINITE_LOOP",
        "UNREACHABLE_NODE",
        "MISSING_BRANCH",
    )

    private val terminalEscapeTypes = setOf(
        NodeType.END,
        NodeType.DATABASE,
        NodeType.ERROR,
    )

    /**
     * Runs deterministic DFS/BFS static analysis strictly for `SOFTWARE` and `DATABASE`
     * graphs so legitimate biological/business feedback cycles are never falsely flagged.
     */
    fun analyze(ir: GraphIR): List<GraphDiagnostic> {
        if (ir.nodes.isEmpty() || !structuralDomains.contains(ir.domain)) {
            return emptyList()
        }

        val diagnostics = mutableListOf<GraphDiagnostic>()
        val nodeMap = ir.nodes.associateBy { it.id }
        val nodeOrder = ir.nodes.mapIndexed { index, node -> node.id to index }.toMap()

        val outEdges = LinkedHashMap<String, MutableList<GraphEdge>>()
        val inDegree = LinkedHashMap<String, Int>()
        val adj = LinkedHashMap<String, MutableList<String>>()
        val revAdj = LinkedHashMap<String, MutableList<String>>()

        for (node in ir.nodes) {
            outEdges[node.id] = mutableListOf()
            inDegree[node.id] = 0
            adj[node.id] = mutableListOf()
            revAdj[node.id] = mutableListOf()
        }

        for (edge in ir.edges) {
            if (!nodeMap.containsKey(edge.from) || !nodeMap.containsKey(edge.to)) {
                continue
            }
            outEdges[edge.from]?.add(edge)
            inDegree[edge.to] = (inDegree[edge.to] ?: 0) + 1
            adj[edge.from]?.let { list ->
                if (!list.contains(edge.to)) list.add(edge.to)
            }
            revAdj[edge.to]?.let { list ->
                if (!list.contains(edge.from)) list.add(edge.from)
            }
        }

        // 1. Reachability check (handle ER schemas without START nodes cleanly)
        val startNodes = ir.nodes.filter { it.type == NodeType.START }
        val isPureErSchema = ir.domain == GraphDomain.DATABASE && startNodes.isEmpty()

        if (isPureErSchema) {
            if (ir.nodes.size > 1 && ir.edges.isNotEmpty()) {
                for (node in ir.nodes) {
                    val totalDegree = (inDegree[node.id] ?: 0) + (outEdges[node.id]?.size ?: 0)
                    if (totalDegree == 0) {
                        diagnostics.add(
                            GraphDiagnostic(
                                code = "UNREACHABLE_NODE",
                                severity = DiagnosticSeverity.WARNING,
                                message = "Isolated entity \"${node.label}\" has no schema relationships.",
                                nodeIds = listOf(node.id),
                            ),
                        )
                    }
                }
            }
        } else {
            val roots = when {
                startNodes.isNotEmpty() -> startNodes
                else -> ir.nodes.filter { (inDegree[it.id] ?: 0) == 0 }.ifEmpty { listOf(ir.nodes.first()) }
            }
            val reachable = bfsReachable(roots.map { it.id }, adj)
            for (node in ir.nodes) {
                if (!reachable.contains(node.id)) {
                    diagnostics.add(
                        GraphDiagnostic(
                            code = "UNREACHABLE_NODE",
                            severity = DiagnosticSeverity.WARNING,
                            message = "Dead node \"${node.label}\": no directed path reaches it from \"${roots.first().label}\".",
                            nodeIds = listOf(node.id),
                        ),
                    )
                }
            }
        }

        // 2. Decision branch completeness check
        for (node in ir.nodes) {
            if (node.type != NodeType.DECISION) continue
            val outgoing = outEdges[node.id].orEmpty()
            val hasTrue = outgoing.any { resolveCondition(it) == EdgeCondition.TRUE }
            val hasFalse = outgoing.any { resolveCondition(it) == EdgeCondition.FALSE }
            val missing = buildList {
                if (!hasTrue) add("true")
                if (!hasFalse) add("false")
            }
            if (missing.isNotEmpty()) {
                diagnostics.add(
                    GraphDiagnostic(
                        code = "MISSING_BRANCH",
                        severity = DiagnosticSeverity.ERROR,
                        message = "Decision \"${node.label}\" is missing ${missing.joinToString(" & ")} branch(es).",
                        nodeIds = listOf(node.id),
                    ),
                )
            }
        }

        // 3. Tarjan SCC unescaped cycle detection
        val terminalIds = ir.nodes
            .filter { terminalEscapeTypes.contains(it.type) }
            .map { it.id }
        val canEscape = bfsReachable(terminalIds, revAdj)
        val sccs = findStronglyConnectedComponents(ir.nodes, adj)

        for (component in sccs) {
            val isDirectedCycle =
                component.size > 1 ||
                    (component.size == 1 && adj[component.first()].orEmpty().contains(component.first()))

            if (!isDirectedCycle) continue
            val hasEscapePath = component.any { canEscape.contains(it) }
            if (hasEscapePath) continue

            val orderedIds = component.sortedBy { nodeOrder[it] ?: 0 }
            val cycleNodes = orderedIds.mapNotNull { nodeMap[it] }
            val primary = cycleNodes.firstOrNull { it.type == NodeType.DECISION }
                ?: cycleNodes.firstOrNull()
                ?: continue

            val pathNames = cycleNodes.joinToString(" -> ") { it.label }
            diagnostics.add(
                GraphDiagnostic(
                    code = "INFINITE_LOOP",
                    severity = DiagnosticSeverity.ERROR,
                    message = "Infinite loop on \"${primary.label}\" ($pathNames) with no terminal exit.",
                    nodeIds = orderedIds,
                ),
            )
        }

        return diagnostics
    }

    fun mergeDiagnostics(
        visionDiagnostics: List<GraphDiagnostic>,
        linterDiagnostics: List<GraphDiagnostic>,
        ir: GraphIR,
    ): List<GraphDiagnostic> {
        val allowInfiniteLoop = structuralDomains.contains(ir.domain)
        val validNodeIds = ir.nodes.map { it.id }.toSet()
        val merged = LinkedHashMap<String, GraphDiagnostic>()

        fun dedupKey(diag: GraphDiagnostic): String {
            val sortedIds = diag.nodeIds.sorted().joinToString(",")
            return "${diag.code.trim().uppercase()}::$sortedIds"
        }

        for (diag in linterDiagnostics) {
            val clean = diag.copy(nodeIds = diag.nodeIds.filter { validNodeIds.contains(it) })
            merged[dedupKey(clean)] = clean
        }

        for (diag in visionDiagnostics) {
            val normalizedCode = diag.code.trim().uppercase().ifEmpty { "DOMAIN_NOTE" }
            if (!allowInfiniteLoop && normalizedCode == "INFINITE_LOOP") {
                continue
            }
            val clean = diag.copy(
                code = normalizedCode,
                nodeIds = diag.nodeIds.filter { validNodeIds.contains(it) },
            )
            val key = dedupKey(clean)
            if (!merged.containsKey(key)) {
                merged[key] = clean
            }
        }

        return merged.values.toList()
    }

    fun reconcileOnClientEdit(ir: GraphIR): List<GraphDiagnostic> {
        val nonStructural = ir.diagnostics.filter {
            !deterministicCodes.contains(it.code.trim().uppercase())
        }
        val freshLint = analyze(ir)
        return mergeDiagnostics(nonStructural, freshLint, ir)
    }

    private fun bfsReachable(
        startIds: List<String>,
        adjacency: Map<String, List<String>>,
    ): Set<String> {
        val visited = LinkedHashSet<String>()
        val queue = ArrayDeque<String>()

        for (id in startIds) {
            if (visited.add(id)) {
                queue.addLast(id)
            }
        }

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (nextId in adjacency[current].orEmpty()) {
                if (visited.add(nextId)) {
                    queue.addLast(nextId)
                }
            }
        }
        return visited
    }

    private fun resolveCondition(edge: GraphEdge): EdgeCondition {
        if (edge.condition != EdgeCondition.ALWAYS) {
            return edge.condition
        }
        val label = edge.label.trim().lowercase()
        return when (label) {
            "true", "yes", "valid" -> EdgeCondition.TRUE
            "false", "no", "invalid" -> EdgeCondition.FALSE
            else -> EdgeCondition.ALWAYS
        }
    }

    private fun findStronglyConnectedComponents(
        nodes: List<GraphNode>,
        adj: Map<String, List<String>>,
    ): List<List<String>> {
        var indexCounter = 0
        val indices = HashMap<String, Int>()
        val lowlink = HashMap<String, Int>()
        val onStack = HashSet<String>()
        val stack = ArrayDeque<String>()
        val components = mutableListOf<List<String>>()

        fun strongConnect(nodeId: String) {
            val currentIndex = indexCounter++
            indices[nodeId] = currentIndex
            lowlink[nodeId] = currentIndex
            stack.addLast(nodeId)
            onStack.add(nodeId)

            for (nextId in adj[nodeId].orEmpty()) {
                if (!indices.containsKey(nextId)) {
                    strongConnect(nextId)
                    val currentLow = lowlink[nodeId] ?: currentIndex
                    val nextLow = lowlink[nextId] ?: currentIndex
                    lowlink[nodeId] = min(currentLow, nextLow)
                } else if (onStack.contains(nextId)) {
                    val currentLow = lowlink[nodeId] ?: currentIndex
                    val nextIdx = indices[nextId] ?: currentIndex
                    lowlink[nodeId] = min(currentLow, nextIdx)
                }
            }

            if (lowlink[nodeId] == indices[nodeId]) {
                val scc = mutableListOf<String>()
                while (stack.isNotEmpty()) {
                    val member = stack.removeLast()
                    onStack.remove(member)
                    scc.add(member)
                    if (member == nodeId) break
                }
                components.add(scc)
            }
        }

        for (node in nodes) {
            if (!indices.containsKey(node.id)) {
                strongConnect(node.id)
            }
        }
        return components
    }
}

object NativeSqliteVerifier {
    fun verify(
        sqlDdl: String,
        sampleQuerySql: String = "",
    ): SqlVerificationResult {
        val trimmed = sqlDdl.trim()
        if (trimmed.isEmpty()) {
            return SqlVerificationResult(
                ok = false,
                tablesCreated = emptyList(),
                tableDetails = emptyList(),
                statementsExecuted = 0,
                executionMs = 0.0,
                error = "No SQLite DDL statements provided.",
            )
        }

        val startedNs = System.nanoTime()
        var db: SQLiteDatabase? = null
        var statementsExecuted = 0

        return try {
            db = SQLiteDatabase.create(null)
            db.setForeignKeyConstraintsEnabled(true)

            val statements = splitSqlStatements(trimmed)
            if (statements.isEmpty()) {
                return SqlVerificationResult(
                    ok = false,
                    tablesCreated = emptyList(),
                    tableDetails = emptyList(),
                    statementsExecuted = 0,
                    executionMs = 0.0,
                    error = "No executable SQL statements found.",
                )
            }

            for (stmt in statements) {
                db.execSQL(stmt)
                statementsExecuted++
            }

            val queryColumns = mutableListOf<String>()
            val queryRows = mutableListOf<List<String>>()
            var queryError: String? = null

            val trimmedSample = sampleQuerySql.trim()
            if (trimmedSample.isNotEmpty()) {
                try {
                    val sampleStatements = splitSqlStatements(trimmedSample)
                    for (sampleStmt in sampleStatements) {
                        val upper = sampleStmt.trimStart().uppercase()
                        if (upper.startsWith("SELECT") || upper.startsWith("WITH") || upper.startsWith("PRAGMA")) {
                            queryColumns.clear()
                            queryRows.clear()
                            db.rawQuery(sampleStmt, null).use { cursor ->
                                statementsExecuted++
                                val colCount = cursor.columnCount
                                for (c in 0 until colCount) {
                                    queryColumns.add(cursor.getColumnName(c))
                                }
                                var rowsRead = 0
                                while (cursor.moveToNext() && rowsRead < 10) {
                                    val row = buildList {
                                        for (c in 0 until colCount) {
                                            add(cursor.getString(c) ?: "NULL")
                                        }
                                    }
                                    queryRows.add(row)
                                    rowsRead++
                                }
                            }
                        } else {
                            db.execSQL(sampleStmt)
                            statementsExecuted++
                        }
                    }
                } catch (qEx: Exception) {
                    queryError = qEx.message ?: "Sample query execution failed."
                }
            }

            val tablesCreated = mutableListOf<String>()
            db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%' ORDER BY rowid ASC",
                null,
            ).use { cursor ->
                statementsExecuted++
                while (cursor.moveToNext()) {
                    tablesCreated.add(cursor.getString(0))
                }
            }

            val tableDetails = mutableListOf<SqlTableSchema>()
            for (tableName in tablesCreated) {
                val quoted = quoteIdentifier(tableName)
                val columns = mutableListOf<String>()
                db.rawQuery("PRAGMA table_info($quoted)", null).use { cursor ->
                    statementsExecuted++
                    val nameIdx = cursor.getColumnIndex("name").let { if (it >= 0) it else 1 }
                    while (cursor.moveToNext()) {
                        columns.add(cursor.getString(nameIdx))
                    }
                }

                var rowCount = 0
                db.rawQuery("SELECT COUNT(*) FROM $quoted", null).use { cursor ->
                    statementsExecuted++
                    if (cursor.moveToFirst()) {
                        rowCount = cursor.getInt(0)
                    }
                }

                tableDetails.add(
                    SqlTableSchema(
                        name = tableName,
                        columns = columns,
                        rowCount = rowCount,
                    ),
                )
            }

            var integrityOk = false
            db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                statementsExecuted++
                if (cursor.moveToFirst()) {
                    integrityOk = cursor.getString(0).equals("ok", ignoreCase = true)
                }
            }
            if (!integrityOk) {
                throw IllegalStateException("SQLite integrity_check failed.")
            }

            val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000.0)
            SqlVerificationResult(
                ok = true,
                tablesCreated = tablesCreated,
                tableDetails = tableDetails,
                statementsExecuted = statementsExecuted,
                executionMs = ((elapsedMs * 100.0).toInt()) / 100.0,
                error = null,
                queryColumns = queryColumns,
                queryRows = queryRows,
                queryError = queryError,
            )
        } catch (ex: Exception) {
            val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000.0)
            SqlVerificationResult(
                ok = false,
                tablesCreated = emptyList(),
                tableDetails = emptyList(),
                statementsExecuted = statementsExecuted,
                executionMs = ((elapsedMs * 100.0).toInt()) / 100.0,
                error = ex.message ?: "Native SQLite execution failed.",
            )
        } finally {
            db?.close()
        }
    }

    private fun quoteIdentifier(identifier: String): String =
        "\"${identifier.replace("\"", "\"\"")}\""

    private fun splitSqlStatements(sql: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inSingleQuote = false
        var inDoubleQuote = false
        var inLineComment = false
        var inBlockComment = false
        var i = 0

        while (i < sql.length) {
            val ch = sql[i]
            val next = if (i + 1 < sql.length) sql[i + 1] else '\u0000'

            when {
                inLineComment -> {
                    if (ch == '\n') inLineComment = false
                }
                inBlockComment -> {
                    if (ch == '*' && next == '/') {
                        inBlockComment = false
                        i++
                    }
                }
                inSingleQuote -> {
                    current.append(ch)
                    if (ch == '\'' && next == '\'') {
                        current.append(next)
                        i++
                    } else if (ch == '\'') {
                        inSingleQuote = false
                    }
                }
                inDoubleQuote -> {
                    current.append(ch)
                    if (ch == '"' && next == '"') {
                        current.append(next)
                        i++
                    } else if (ch == '"') {
                        inDoubleQuote = false
                    }
                }
                ch == '-' && next == '-' -> {
                    inLineComment = true
                    i++
                }
                ch == '/' && next == '*' -> {
                    inBlockComment = true
                    i++
                }
                ch == '\'' -> {
                    inSingleQuote = true
                    current.append(ch)
                }
                ch == '"' -> {
                    inDoubleQuote = true
                    current.append(ch)
                }
                ch == ';' -> {
                    val trimmedStmt = current.toString().trim()
                    if (trimmedStmt.isNotEmpty()) {
                        result.add(trimmedStmt)
                    }
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
            i++
        }

        val tail = current.toString().trim()
        if (tail.isNotEmpty()) {
            result.add(tail)
        }
        return result
    }
}

object BoardDiffEngine {
    private fun edgeKey(edge: GraphEdge): String =
        "${edge.from}=>${edge.to}::${edge.condition.name}::${edge.label.trim()}"

    private fun edgeSummary(edge: GraphEdge): String {
        val tag = edge.label.trim().takeIf { it.isNotEmpty() }
            ?: if (edge.condition != EdgeCondition.ALWAYS) edge.condition.name.lowercase() else null
        return if (tag != null) "${edge.from} --[$tag]--> ${edge.to}" else "${edge.from} --> ${edge.to}"
    }

    fun diff(v1: GraphIR, v2: GraphIR): BoardDiffResult {
        val v1Nodes = v1.nodes.associateBy { it.id }
        val v2Nodes = v2.nodes.associateBy { it.id }

        val addedNodes = mutableListOf<GraphNode>()
        val removedNodes = mutableListOf<GraphNode>()
        val renamedNodes = mutableListOf<RenamedNodeDiff>()
        val unchangedNodes = mutableListOf<GraphNode>()

        for (node in v2.nodes) {
            val prev = v1Nodes[node.id]
            if (prev == null) {
                addedNodes.add(node)
            } else if (prev.label != node.label || prev.type != node.type) {
                renamedNodes.add(
                    RenamedNodeDiff(
                        id = node.id,
                        fromLabel = prev.label,
                        toLabel = node.label,
                        fromType = prev.type,
                        toType = node.type,
                    ),
                )
            } else {
                unchangedNodes.add(node)
            }
        }

        for (node in v1.nodes) {
            if (!v2Nodes.containsKey(node.id)) {
                removedNodes.add(node)
            }
        }

        val v1EdgeKeys = v1.edges.associateBy { edgeKey(it) }
        val v2EdgeKeys = v2.edges.associateBy { edgeKey(it) }

        val addedEdges = v2.edges.filter { !v1EdgeKeys.containsKey(edgeKey(it)) }
        val unchangedEdges = v2.edges.filter { v1EdgeKeys.containsKey(edgeKey(it)) }
        val removedEdges = v1.edges.filter { !v2EdgeKeys.containsKey(edgeKey(it)) }

        val sqlChanged = v1.sqlDdl.trim() != v2.sqlDdl.trim()
        val equationsChanged = v1.equations != v2.equations

        val summaryLines = buildList {
            if (v1.title != v2.title) {
                add("~ Title updated: \"${v1.title}\" -> \"${v2.title}\"")
            }
            if (v1.domain != v2.domain) {
                add("~ Domain changed: ${v1.domain.name} -> ${v2.domain.name}")
            }
            for (node in addedNodes) {
                add("+ Added node \"${node.label}\" (${node.type.name.lowercase()})")
            }
            for (node in removedNodes) {
                add("− Removed node \"${node.label}\" (${node.type.name.lowercase()})")
            }
            for (renamed in renamedNodes) {
                add("~ Renamed \"${renamed.fromLabel}\" -> \"${renamed.toLabel}\"")
            }
            for (edge in addedEdges) {
                add("+ Added edge ${edgeSummary(edge)}")
            }
            for (edge in removedEdges) {
                add("− Removed edge ${edgeSummary(edge)}")
            }
            if (sqlChanged) {
                add("~ Updated on-device SQLite DDL schema")
            }
            if (equationsChanged) {
                add("~ Updated equations (${v1.equations.size} -> ${v2.equations.size})")
            }
            if (isEmpty()) {
                add("No structural changes between v${v1.version} and v${v2.version}.")
            }
        }

        val hasChanges =
            addedNodes.isNotEmpty() ||
                removedNodes.isNotEmpty() ||
                renamedNodes.isNotEmpty() ||
                addedEdges.isNotEmpty() ||
                removedEdges.isNotEmpty() ||
                sqlChanged ||
                equationsChanged ||
                v1.title != v2.title ||
                v1.domain != v2.domain

        return BoardDiffResult(
            fromVersion = v1.version,
            toVersion = v2.version,
            addedNodes = addedNodes,
            removedNodes = removedNodes,
            renamedNodes = renamedNodes,
            unchangedNodes = unchangedNodes,
            addedEdges = addedEdges,
            removedEdges = removedEdges,
            unchangedEdges = unchangedEdges,
            sqlChanged = sqlChanged,
            equationsChanged = equationsChanged,
            hasChanges = hasChanges,
            summaryLines = summaryLines,
        )
    }
}

object StepRunEngine {
    private const val MAX_STEPS = 24
    private const val MAX_REPEAT_STATE_VISITS = 3

    private fun pickEntryNode(ir: GraphIR): GraphNode? {
        if (ir.nodes.isEmpty()) return null
        ir.nodes.firstOrNull { it.type == NodeType.START }?.let { return it }
        val inDegrees = HashMap<String, Int>()
        ir.nodes.forEach { inDegrees[it.id] = 0 }
        ir.edges.forEach { edge ->
            if (inDegrees.containsKey(edge.from) && inDegrees.containsKey(edge.to)) {
                inDegrees[edge.to] = (inDegrees[edge.to] ?: 0) + 1
            }
        }
        return ir.nodes.firstOrNull { (inDegrees[it.id] ?: 0) == 0 } ?: ir.nodes.first()
    }

    fun createInitial(ir: GraphIR, branchCondition: Boolean = true): StepRunState {
        val start = pickEntryNode(ir) ?: return StepRunState(branchCondition = branchCondition)
        val key = "${start.id}:$branchCondition"
        return StepRunState(
            currentNodeId = start.id,
            visitedNodeIds = listOf(start.id),
            stepCount = 1,
            status = StepRunStatus.RUNNING,
            branchCondition = branchCondition,
            visitCounts = mapOf(key to 1),
            trace = listOf(
                StepTraceItem(
                    step = 1,
                    nodeId = start.id,
                    nodeLabel = start.label,
                    note = "Entered ${start.label}",
                ),
            ),
            statusMessage = "Step 1: at \"${start.label}\"",
        )
    }

    fun advance(ir: GraphIR, state: StepRunState): StepRunState {
        if (state.status != StepRunStatus.RUNNING || state.currentNodeId == null) {
            return state
        }

        val nodeMap = ir.nodes.associateBy { it.id }
        val current = nodeMap[state.currentNodeId]
            ?: return state.copy(
                status = StepRunStatus.ERROR,
                statusMessage = "Missing node ${state.currentNodeId}.",
            )

        if (current.type == NodeType.ERROR) {
            return state.copy(
                status = StepRunStatus.ERROR,
                statusMessage = "Halted at error state \"${current.label}\".",
            )
        }

        val outgoing = ir.edges.filter { it.from == current.id && nodeMap.containsKey(it.to) }
        if ((current.type == NodeType.END || current.type == NodeType.DATABASE) && outgoing.isEmpty()) {
            return state.copy(
                status = StepRunStatus.COMPLETED,
                statusMessage = "Completed at \"${current.label}\" in ${state.stepCount} steps.",
            )
        }

        val targetCondition = if (state.branchCondition) EdgeCondition.TRUE else EdgeCondition.FALSE
        val chosenEdge = when {
            current.type == NodeType.DECISION -> {
                outgoing.firstOrNull { it.condition == targetCondition }
                    ?: outgoing.firstOrNull {
                        val lbl = it.label.trim().lowercase()
                        if (state.branchCondition) lbl in setOf("true", "yes", "valid")
                        else lbl in setOf("false", "no", "invalid")
                    }
                    ?: outgoing.firstOrNull { it.condition == EdgeCondition.ALWAYS }
                    ?: outgoing.firstOrNull()
            }
            !state.branchCondition && outgoing.size > 1 -> outgoing[1]
            else -> outgoing.firstOrNull { it.condition == EdgeCondition.ALWAYS } ?: outgoing.firstOrNull()
        }

        if (chosenEdge == null) {
            return state.copy(
                status = if (current.type == NodeType.DECISION) StepRunStatus.ERROR else StepRunStatus.COMPLETED,
                statusMessage = "Completed walkthrough at \"${current.label}\" (${state.stepCount} steps).",
            )
        }

        val nextNode = nodeMap[chosenEdge.to]
            ?: return state.copy(
                status = StepRunStatus.ERROR,
                statusMessage = "Dangling target ${chosenEdge.to}.",
            )

        val nextStep = state.stepCount + 1
        val edgeTag = chosenEdge.label.takeIf { it.isNotBlank() } ?: chosenEdge.condition.name.lowercase()
        val visitKey = "${nextNode.id}:${state.branchCondition}"
        val nextVisits = (state.visitCounts[visitKey] ?: 0) + 1
        val visited = if (state.visitedNodeIds.contains(nextNode.id)) {
            state.visitedNodeIds
        } else {
            state.visitedNodeIds + nextNode.id
        }

        val updatedTrace = state.trace + StepTraceItem(
            step = nextStep,
            nodeId = nextNode.id,
            nodeLabel = nextNode.label,
            note = "${current.label} --[$edgeTag]--> ${nextNode.label}",
        )

        val isNaturalCycleDomain = ir.domain == GraphDomain.BIOLOGY || ir.domain == GraphDomain.BUSINESS
        if (nextVisits >= MAX_REPEAT_STATE_VISITS || nextStep >= MAX_STEPS) {
            return state.copy(
                currentNodeId = nextNode.id,
                visitedNodeIds = visited,
                stepCount = nextStep,
                status = if (isNaturalCycleDomain) StepRunStatus.COMPLETED else StepRunStatus.HALTED_LOOP,
                visitCounts = state.visitCounts + (visitKey to nextVisits),
                trace = updatedTrace,
                statusMessage = if (isNaturalCycleDomain) {
                    "Cycle pass verified through \"${nextNode.label}\" ($nextStep steps)."
                } else {
                    "Loop guard halted at \"${nextNode.label}\" after $nextStep steps ($nextVisits visits)."
                },
            )
        }

        val nextHasOut = ir.edges.any { it.from == nextNode.id && nodeMap.containsKey(it.to) }
        if ((nextNode.type == NodeType.END || nextNode.type == NodeType.DATABASE) && !nextHasOut) {
            return state.copy(
                currentNodeId = nextNode.id,
                visitedNodeIds = visited,
                stepCount = nextStep,
                status = StepRunStatus.COMPLETED,
                visitCounts = state.visitCounts + (visitKey to nextVisits),
                trace = updatedTrace,
                statusMessage = "Completed cleanly at \"${nextNode.label}\" in $nextStep steps.",
            )
        }

        if (nextNode.type == NodeType.ERROR) {
            return state.copy(
                currentNodeId = nextNode.id,
                visitedNodeIds = visited,
                stepCount = nextStep,
                status = StepRunStatus.ERROR,
                visitCounts = state.visitCounts + (visitKey to nextVisits),
                trace = updatedTrace,
                statusMessage = "Reached Error exit \"${nextNode.label}\" at step $nextStep.",
            )
        }

        return state.copy(
            currentNodeId = nextNode.id,
            visitedNodeIds = visited,
            stepCount = nextStep,
            status = StepRunStatus.RUNNING,
            visitCounts = state.visitCounts + (visitKey to nextVisits),
            trace = updatedTrace,
            statusMessage = "Step $nextStep: ${current.label} -> ${nextNode.label}",
        )
    }
}

object WhatIfSimulator {
    fun evaluate(
        ir: GraphIR,
        boolValues: Map<String, Boolean>,
        numValues: Map<String, Float>,
    ): SandboxEvaluationResult? {
        val sim = ir.simulation ?: return null
        if (sim.controls.isEmpty()) return null

        val nodeMap = ir.nodes.associateBy { it.id }
        val adj = HashMap<String, MutableList<String>>()
        for (node in ir.nodes) {
            adj[node.id] = mutableListOf()
        }
        for (edge in ir.edges) {
            if (nodeMap.containsKey(edge.from) && nodeMap.containsKey(edge.to)) {
                adj[edge.from]?.add(edge.to)
            }
        }

        val stalledSet = LinkedHashSet<String>()
        val bottleneckSet = LinkedHashSet<String>()
        val alerts = mutableListOf<String>()
        val controlEvaluations = mutableListOf<SandboxControlEval>()

        var sliderRatioSum = 0.0
        var sliderCount = 0

        for (control in sim.controls) {
            val validAffected = control.affectedNodeIds.filter { nodeMap.containsKey(it) }
            if (control.type == SimulationControlType.TOGGLE) {
                val enabled = boolValues[control.id] ?: control.defaultBool
                if (enabled) {
                    val seeds = validAffected.ifEmpty { ir.nodes.take(1).map { it.id } }
                    val cascaded = collectDownstreamNodes(seeds, adj)
                    stalledSet.addAll(cascaded)
                    val labels = cascaded.take(4).joinToString(" -> ") { nodeMap[it]?.label ?: it }
                    alerts.add("${control.label} ON: stalled ${cascaded.size} node(s) ($labels). ${control.impactSummary}")
                    controlEvaluations.add(
                        SandboxControlEval(
                            control = control,
                            boolValue = true,
                            numValue = 0f,
                            triggered = true,
                            severity = SandboxNodeStatus.STALLED,
                            affectedNodeIds = cascaded.toList(),
                            metricLabel = "Stalled (${cascaded.size} nodes)",
                        ),
                    )
                } else {
                    controlEvaluations.add(
                        SandboxControlEval(
                            control = control,
                            boolValue = false,
                            numValue = 0f,
                            triggered = false,
                            severity = SandboxNodeStatus.ACTIVE,
                            affectedNodeIds = validAffected,
                            metricLabel = "Active (Nominal)",
                        ),
                    )
                }
                continue
            }

            val minVal = control.min ?: 0f
            val maxVal = (control.max ?: (minVal + 100f)).let { if (it > minVal) it else minVal + 100f }
            val span = (maxVal - minVal).coerceAtLeast(1e-4f)
            val defaultNum = control.defaultNum.coerceIn(minVal, maxVal)
            val currentNum = (numValues[control.id] ?: defaultNum).coerceIn(minVal, maxVal)
            val norm = ((currentNum - minVal) / span).coerceIn(0f, 1f)
            val unitSuffix = if (control.unit.isNotBlank()) " ${control.unit}" else ""
            val stepTol = ((control.step ?: (span * 0.05f)) * 0.5f)
            val moved = kotlin.math.abs(currentNum - defaultNum) > stepTol

            val relFactor = if (defaultNum > 0f) {
                (currentNum / defaultNum).toDouble().coerceIn(0.0, 1.6)
            } else {
                norm.toDouble() * 1.5
            }
            sliderRatioSum += relFactor
            sliderCount++

            val formattedVal = formatCompactFloat(currentNum)
            if (minVal == 0f && defaultNum > 0f && currentNum <= minVal + 1e-4f) {
                val seeds = validAffected.ifEmpty { ir.nodes.take(1).map { it.id } }
                val cascaded = collectDownstreamNodes(seeds, adj)
                stalledSet.addAll(cascaded)
                alerts.add("${control.label} at 0$unitSuffix: stalled. ${control.impactSummary}")
                controlEvaluations.add(
                    SandboxControlEval(
                        control = control,
                        boolValue = false,
                        numValue = currentNum,
                        triggered = true,
                        severity = SandboxNodeStatus.STALLED,
                        affectedNodeIds = cascaded.toList(),
                        metricLabel = "$formattedVal$unitSuffix (Stalled)",
                    ),
                )
            } else if (moved && (norm <= 0.25f || norm >= 0.82f)) {
                for (id in validAffected) {
                    if (!stalledSet.contains(id)) bottleneckSet.add(id)
                }
                val dirLabel = if (norm <= 0.25f) "Low range" else "Peak load"
                alerts.add("${control.label} ($formattedVal$unitSuffix · $dirLabel): ${control.impactSummary}")
                controlEvaluations.add(
                    SandboxControlEval(
                        control = control,
                        boolValue = false,
                        numValue = currentNum,
                        triggered = true,
                        severity = SandboxNodeStatus.BOTTLENECK,
                        affectedNodeIds = validAffected,
                        metricLabel = "$formattedVal$unitSuffix ($dirLabel)",
                    ),
                )
            } else {
                controlEvaluations.add(
                    SandboxControlEval(
                        control = control,
                        boolValue = false,
                        numValue = currentNum,
                        triggered = false,
                        severity = SandboxNodeStatus.ACTIVE,
                        affectedNodeIds = validAffected,
                        metricLabel = "$formattedVal$unitSuffix",
                    ),
                )
            }
        }

        val nodeStatuses = HashMap<String, SandboxNodeStatus>()
        val stalledIds = mutableListOf<String>()
        val bottleneckIds = mutableListOf<String>()
        for (node in ir.nodes) {
            when {
                stalledSet.contains(node.id) -> {
                    nodeStatuses[node.id] = SandboxNodeStatus.STALLED
                    stalledIds.add(node.id)
                }
                bottleneckSet.contains(node.id) -> {
                    nodeStatuses[node.id] = SandboxNodeStatus.BOTTLENECK
                    bottleneckIds.add(node.id)
                }
                else -> nodeStatuses[node.id] = SandboxNodeStatus.ACTIVE
            }
        }

        val totalNodes = ir.nodes.size.coerceAtLeast(1)
        val survival = (totalNodes - stalledIds.size).toDouble() / totalNodes.toDouble()
        val bottleneckPenalty = if (bottleneckIds.isNotEmpty()) 0.82 else 1.0
        val sliderFactor = if (sliderCount > 0) (sliderRatioSum / sliderCount).coerceAtMost(1.5) else 1.0
        val throughputPercent = (survival * bottleneckPenalty * sliderFactor * 100.0)
            .toInt()
            .coerceIn(0, 150)

        val liveMetrics = computeLiveEngineeringMetrics(controlEvaluations, ir, throughputPercent)

        return SandboxEvaluationResult(
            nodeStatuses = nodeStatuses,
            stalledNodeIds = stalledIds,
            bottleneckNodeIds = bottleneckIds,
            throughputPercent = throughputPercent,
            liveMetrics = liveMetrics,
            alerts = alerts,
            controlEvaluations = controlEvaluations,
        )
    }

    private fun collectDownstreamNodes(
        seeds: List<String>,
        adj: Map<String, List<String>>,
    ): Set<String> {
        val visited = LinkedHashSet<String>()
        val queue = ArrayDeque<String>()
        for (id in seeds) {
            if (visited.add(id)) queue.addLast(id)
        }
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (next in adj[cur].orEmpty()) {
                if (visited.add(next)) queue.addLast(next)
            }
        }
        return visited
    }

    private fun computeLiveEngineeringMetrics(
        evals: List<SandboxControlEval>,
        ir: GraphIR,
        throughputPercent: Int,
    ): List<Pair<String, String>> {
        val metrics = mutableListOf<Pair<String, String>>()
        val sliders = evals.filter { it.control.type == SimulationControlType.SLIDER }

        val rCtrl = sliders.firstOrNull { eval ->
            val low = eval.control.label.lowercase()
            val unitLow = eval.control.unit.lowercase()
            low == "r" || low.startsWith("r ") || low.contains("resist") || unitLow.contains("ω") || unitLow.contains("ohm")
        }
        val cCtrl = sliders.firstOrNull { eval ->
            val low = eval.control.label.lowercase()
            val unitLow = eval.control.unit.lowercase()
            low == "c" || low.startsWith("c ") || low.contains("capacit") || unitLow.endsWith("f")
        }

        if (rCtrl != null && cCtrl != null && rCtrl.numValue > 0f && cCtrl.numValue > 0f) {
            val rOhms = scaleResistanceToOhms(rCtrl.numValue.toDouble(), rCtrl.control.unit)
            val cFarads = scaleCapacitanceToFarads(cCtrl.numValue.toDouble(), cCtrl.control.unit)
            if (rOhms > 0.0 && cFarads > 0.0) {
                val tau = rOhms * cFarads
                val fc = 1.0 / (2.0 * PI * tau)
                metrics.add("Cutoff fc" to formatFrequencyHz(fc))
                metrics.add("Time Const τ" to formatTimeSeconds(tau))
            }
        } else {
            val vCtrl = sliders.firstOrNull { eval ->
                val low = eval.control.label.lowercase()
                val unitLow = eval.control.unit.lowercase()
                low == "v" || low.contains("volt") || unitLow == "v"
            }
            if (vCtrl != null && rCtrl != null && rCtrl.numValue > 0f) {
                val rOhms = scaleResistanceToOhms(rCtrl.numValue.toDouble(), rCtrl.control.unit)
                if (rOhms > 0.0) {
                    val currentAmps = vCtrl.numValue.toDouble() / rOhms
                    val powerWatts = vCtrl.numValue.toDouble() * currentAmps
                    metrics.add("Current I" to formatCurrentAmps(currentAmps))
                    metrics.add("Power P" to String.format(Locale.US, "%.2f W", powerWatts))
                }
            }
        }

        val eqText = ir.equations.joinToString(" ")
        if (metrics.isEmpty() && sliders.isNotEmpty() && eqText.isNotBlank()) {
            val primary = sliders.first()
            metrics.add("Sensitivity" to "$throughputPercent% (${formatCompactFloat(primary.numValue)} ${primary.control.unit})".trim())
        } else if (metrics.isEmpty()) {
            metrics.add("Output Health" to "$throughputPercent%")
        }

        return metrics
    }

    private fun scaleResistanceToOhms(value: Double, unit: String): Double {
        val u = unit.lowercase()
        return when {
            u.contains("mω") || u.contains("mohm") || unit.contains("MΩ") -> value * 1_000_000.0
            u.contains("k") -> value * 1_000.0
            else -> value
        }
    }

    private fun scaleCapacitanceToFarads(value: Double, unit: String): Double {
        val u = unit.lowercase()
        return when {
            u.contains("pf") -> value * 1e-12
            u.contains("nf") -> value * 1e-9
            u.contains("uf") || u.contains("µf") || u.contains("μf") -> value * 1e-6
            u.contains("mf") -> value * 1e-3
            else -> value
        }
    }

    private fun formatFrequencyHz(hz: Double): String {
        return when {
            hz >= 1_000_000.0 -> String.format(Locale.US, "%.2f MHz", hz / 1_000_000.0)
            hz >= 1_000.0 -> String.format(Locale.US, "%.2f kHz", hz / 1_000.0)
            else -> String.format(Locale.US, "%.1f Hz", hz)
        }
    }

    private fun formatTimeSeconds(sec: Double): String {
        return when {
            sec < 1e-6 -> String.format(Locale.US, "%.2f ns", sec * 1e9)
            sec < 1e-3 -> String.format(Locale.US, "%.1f µs", sec * 1e6)
            sec < 1.0 -> String.format(Locale.US, "%.2f ms", sec * 1e3)
            else -> String.format(Locale.US, "%.2f s", sec)
        }
    }

    private fun formatCurrentAmps(amps: Double): String {
        return when {
            amps < 1e-3 -> String.format(Locale.US, "%.2f µA", amps * 1e6)
            amps < 1.0 -> String.format(Locale.US, "%.2f mA", amps * 1e3)
            else -> String.format(Locale.US, "%.2f A", amps)
        }
    }

    fun formatCompactFloat(value: Float): String {
        val rounded = kotlin.math.round(value * 100f) / 100f
        return if (rounded % 1f == 0f) {
            rounded.toInt().toString()
        } else {
            String.format(Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
        }
    }
}
