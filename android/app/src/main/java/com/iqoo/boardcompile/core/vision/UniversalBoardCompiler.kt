package com.iqoo.boardcompile.core.vision

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.iqoo.boardcompile.core.camera.AutoBoardCropper
import com.iqoo.boardcompile.core.compiler.DiagnosticSeverity
import com.iqoo.boardcompile.core.compiler.EdgeCondition
import com.iqoo.boardcompile.core.compiler.ExamPrepSpec
import com.iqoo.boardcompile.core.compiler.GraphDiagnostic
import com.iqoo.boardcompile.core.compiler.GraphDomain
import com.iqoo.boardcompile.core.compiler.GraphEdge
import com.iqoo.boardcompile.core.compiler.GraphIR
import com.iqoo.boardcompile.core.compiler.GraphLinter
import com.iqoo.boardcompile.core.compiler.GraphNode
import com.iqoo.boardcompile.core.compiler.NodeType
import com.iqoo.boardcompile.core.compiler.NormalizedBBox
import com.iqoo.boardcompile.core.compiler.SimulationControl
import com.iqoo.boardcompile.core.compiler.SimulationControlType
import com.iqoo.boardcompile.core.compiler.SimulationMode
import com.iqoo.boardcompile.core.compiler.SimulationSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class CompilerEngineMode {
    LIVE_VISION,
    OFFLINE_ML_KIT,
    CLOUD_FAILOVER_ML_KIT,
}

data class BoardCompileResult(
    val ir: GraphIR,
    val engineMode: CompilerEngineMode,
    val latencyMs: Long,
    val cloudBytesTransferred: Long,
    val engineBadge: String,
    val opticsOrMlKitMs: Long = latencyMs,
    val graphIrMs: Long = 1L,
    val linterMs: Double = 0.0,
    val failoverReason: String? = null,
)

private class CloudCompilerException(
    val statusCode: Int,
    message: String,
) : IllegalStateException(message)

object UniversalBoardCompiler {
    const val DEFAULT_API_BASE_URL = "https://boardcompile-ir.vercel.app"
    private const val PREFS_NAME = "boardcompile_prefs"
    private const val KEY_API_BASE_URL = "api_base_url"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 12_000
    const val OFFLINE_MATH_NOTICE =
        "Offline ML Kit extracts plain text only — disable Airplane Mode for full symbolic math, circuit parsing, and live sliders."

    fun getApiBaseUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_API_BASE_URL, DEFAULT_API_BASE_URL).orEmpty().trim()
        return normalizeBaseUrl(raw.ifEmpty { DEFAULT_API_BASE_URL })
    }

    fun setApiBaseUrl(context: Context, url: String): String {
        val normalized = normalizeBaseUrl(url.trim().ifEmpty { DEFAULT_API_BASE_URL })
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_API_BASE_URL, normalized)
            .apply()
        return normalized
    }

    private fun normalizeBaseUrl(url: String): String {
        val trimmed = url.trim().trimEnd('/')
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    suspend fun compileImageOnline(
        apiBaseUrl: String,
        base64Jpeg: String,
        spokenOverride: String,
        previousIr: GraphIR? = null,
    ): BoardCompileResult = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("imageBase64", base64Jpeg)
            put("mimeType", "image/jpeg")
            if (spokenOverride.isNotBlank()) {
                put("spokenOverride", spokenOverride.trim())
            }
            if (previousIr != null) {
                put("previousIr", serializeIr(previousIr))
            }
        }
        postCompilePayload(apiBaseUrl, payload)
    }

    suspend fun applyEditOnline(
        apiBaseUrl: String,
        previousIr: GraphIR,
        spokenOverride: String,
    ): BoardCompileResult = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("previousIr", serializeIr(previousIr))
            put("spokenOverride", spokenOverride.trim())
        }
        postCompilePayload(apiBaseUrl, payload)
    }

    /**
     * Self-healing circuit breaker: attempts online `/api/compile` with 5s connect / 12s read
     * timeouts and fails over silently inside `catch` to on-device ML Kit on any HTTP >= 400,
     * timeout, malformed JSON, or network error, returning `Local ML Kit Fallback`.
     */
    suspend fun compileWithCircuitBreaker(
        apiBaseUrl: String,
        bitmap: Bitmap,
        base64Jpeg: String,
        spokenOverride: String,
        previousIr: GraphIR? = null,
    ): BoardCompileResult {
        return try {
            compileImageOnline(
                apiBaseUrl = apiBaseUrl,
                base64Jpeg = base64Jpeg,
                spokenOverride = spokenOverride,
                previousIr = previousIr,
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            val fallback = compileImageOfflineMlKit(
                bitmap = bitmap,
                spokenOverride = spokenOverride,
            )
            val reason = when (t) {
                is CloudCompilerException -> "HTTP ${t.statusCode}"
                is SocketTimeoutException -> "12s timeout"
                else -> t.message?.take(48) ?: "Network error"
            }
            fallback.copy(
                engineMode = CompilerEngineMode.CLOUD_FAILOVER_ML_KIT,
                engineBadge = "Local ML Kit Fallback",
                failoverReason = reason,
            )
        }
    }

    suspend fun applyEditWithCircuitBreaker(
        apiBaseUrl: String,
        previousIr: GraphIR,
        spokenOverride: String,
    ): BoardCompileResult {
        return try {
            applyEditOnline(
                apiBaseUrl = apiBaseUrl,
                previousIr = previousIr,
                spokenOverride = spokenOverride,
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            val fallback = applyEditOfflineMlKit(
                previousIr = previousIr,
                spokenOverride = spokenOverride,
            )
            fallback.copy(
                engineMode = CompilerEngineMode.CLOUD_FAILOVER_ML_KIT,
                engineBadge = "Local ML Kit Fallback",
                failoverReason = if (t is CloudCompilerException) "HTTP ${t.statusCode}" else "Network retry",
            )
        }
    }

    private fun JSONObject.safeOptString(key: String, fallback: String = ""): String =
        if (!has(key) || isNull(key)) fallback else optString(key, fallback)

    private fun JSONObject.safeOptDouble(key: String, fallback: Double): Double {
        if (!has(key) || isNull(key)) return fallback
        val v = optDouble(key, fallback)
        return if (v.isNaN() || v.isInfinite()) fallback else v
    }

    private fun JSONObject.safeOptInt(key: String, fallback: Int): Int =
        if (!has(key) || isNull(key)) fallback else optInt(key, fallback)

    private fun postCompilePayload(
        apiBaseUrl: String,
        payload: JSONObject,
    ): BoardCompileResult {
        val endpoint = "${normalizeBaseUrl(apiBaseUrl)}/api/compile"
        val requestBytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
        val startedNs = System.nanoTime()

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doInput = true
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }

        try {
            conn.outputStream.use { out ->
                out.write(requestBytes)
                out.flush()
            }

            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val responseBytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            val responseText = String(responseBytes, StandardCharsets.UTF_8)
            val networkElapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)

            if (status !in 200..299) {
                val parsedError = try {
                    JSONObject(responseText).optString("error").takeIf { it.isNotBlank() }
                } catch (_: Exception) {
                    null
                }
                throw CloudCompilerException(
                    statusCode = status,
                    message = parsedError ?: "Server error HTTP $status: ${responseText.take(200)}",
                )
            }

            val parseStartNs = System.nanoTime()
            val parsedIr = parseIrJson(JSONObject(responseText))
            val parseMs = ((System.nanoTime() - parseStartNs) / 1_000_000L).coerceAtLeast(1L)

            val lintStartNs = System.nanoTime()
            val linterFindings = GraphLinter.analyze(parsedIr)
            val mergedDiagnostics = GraphLinter.mergeDiagnostics(
                visionDiagnostics = parsedIr.diagnostics,
                linterDiagnostics = linterFindings,
                ir = parsedIr,
            )
            val lintMs = ((System.nanoTime() - lintStartNs) / 1_000_000.0).coerceAtLeast(0.1)

            val finalIr = parsedIr.copy(diagnostics = mergedDiagnostics)
            val totalElapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)

            return BoardCompileResult(
                ir = finalIr,
                engineMode = CompilerEngineMode.LIVE_VISION,
                latencyMs = totalElapsedMs,
                cloudBytesTransferred = requestBytes.size.toLong() + responseBytes.size.toLong(),
                engineBadge = "Live Vision · ${totalElapsedMs} ms",
                opticsOrMlKitMs = networkElapsedMs,
                graphIrMs = parseMs,
                linterMs = lintMs,
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun compileImageOfflineMlKit(
        bitmap: Bitmap,
        spokenOverride: String,
    ): BoardCompileResult {
        val safeBitmap = AutoBoardCropper.ensureSoftwareBitmap(bitmap)
        val startedNs = System.nanoTime()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

        val visionText = try {
            val inputImage = InputImage.fromBitmap(safeBitmap, 0)
            awaitTask(recognizer.process(inputImage))
        } finally {
            try {
                recognizer.close()
            } catch (_: Exception) {
            }
        }
        val ocrElapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)

        return withContext(Dispatchers.Default) {
            val irBuildStartNs = System.nanoTime()
            val (draftIr, lintMs) = buildIrFromMlKitWithTiming(
                visionText = visionText,
                imgW = safeBitmap.width,
                imgH = safeBitmap.height,
                spokenOverride = spokenOverride,
            )
            val irBuildMs = ((System.nanoTime() - irBuildStartNs) / 1_000_000L).coerceAtLeast(1L)
            val totalElapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
            BoardCompileResult(
                ir = draftIr,
                engineMode = CompilerEngineMode.OFFLINE_ML_KIT,
                latencyMs = totalElapsedMs,
                cloudBytesTransferred = 0L,
                engineBadge = "Offline ML Kit · 0 Bytes",
                opticsOrMlKitMs = ocrElapsedMs,
                graphIrMs = irBuildMs,
                linterMs = lintMs,
            )
        }
    }

    fun applyEditOfflineMlKit(
        previousIr: GraphIR,
        spokenOverride: String,
    ): BoardCompileResult {
        val startedNs = System.nanoTime()
        val trimmed = spokenOverride.trim()
        val lower = trimmed.lowercase()

        var updatedNodes = previousIr.nodes.toMutableList()
        var updatedEdges = previousIr.edges.toMutableList()

        // Deterministic offline edit support: "rename X to Y", "remove X", "add X"
        val renameMatch = Regex("""rename\s+(.+?)\s+to\s+(.+)""", RegexOption.IGNORE_CASE).find(trimmed)
        val removeMatch = Regex("""(?:remove|delete)\s+(.+)""", RegexOption.IGNORE_CASE).find(trimmed)
        val addMatch = Regex("""add\s+(.+)""", RegexOption.IGNORE_CASE).find(trimmed)

        when {
            renameMatch != null -> {
                val targetName = renameMatch.groupValues[1].trim().lowercase()
                val newName = renameMatch.groupValues[2].trim()
                updatedNodes = updatedNodes.map { node ->
                    if (node.label.lowercase().contains(targetName)) {
                        node.copy(label = newName)
                    } else {
                        node
                    }
                }.toMutableList()
            }
            removeMatch != null -> {
                val targetName = removeMatch.groupValues[1].trim().lowercase()
                val removedIds = updatedNodes
                    .filter { it.label.lowercase().contains(targetName) }
                    .map { it.id }
                    .toSet()
                updatedNodes.removeAll { removedIds.contains(it.id) }
                updatedEdges.removeAll { removedIds.contains(it.from) || removedIds.contains(it.to) }
            }
            addMatch != null -> {
                val newLabel = addMatch.groupValues[1].trim()
                val newId = "N${updatedNodes.size + 1}"
                val newType = inferNodeType(newLabel, previousIr.domain)
                val lastNode = updatedNodes.lastOrNull()
                val nextY = ((lastNode?.bbox?.let { it.y + it.height + 0.06f }) ?: 0.2f).coerceAtMost(0.84f)
                val newNode = GraphNode(
                    id = newId,
                    label = newLabel,
                    type = newType,
                    bbox = NormalizedBBox(0.25f, nextY, 0.50f, 0.10f),
                )
                updatedNodes.add(newNode)
                if (lastNode != null) {
                    updatedEdges.add(GraphEdge(from = lastNode.id, to = newId, label = "next"))
                }
            }
            else -> {
                // Append spoken note as a takeaway when no structural command keyword matches
            }
        }

        val nextTakeaways = if (renameMatch == null && removeMatch == null && addMatch == null && lower.isNotBlank()) {
            previousIr.takeaways + "Offline note: $trimmed"
        } else {
            previousIr.takeaways
        }

        val draft = previousIr.copy(
            version = previousIr.version + 1,
            spokenOverrideApplied = trimmed,
            nodes = updatedNodes,
            edges = updatedEdges,
            takeaways = nextTakeaways,
        )
        val reconciled = GraphLinter.reconcileOnClientEdit(draft)
        val finalIr = draft.copy(
            diagnostics = reconciled,
            mermaid = buildMermaid(draft),
        )
        val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)

        return BoardCompileResult(
            ir = finalIr,
            engineMode = CompilerEngineMode.OFFLINE_ML_KIT,
            latencyMs = elapsedMs,
            cloudBytesTransferred = 0L,
            engineBadge = "Offline ML Kit · 0 Bytes",
        )
    }

    private data class OcrLineBox(
        val text: String,
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float,
    ) {
        val height: Float get() = (maxY - minY).coerceAtLeast(0.015f)
        val width: Float get() = (maxX - minX).coerceAtLeast(0.02f)
        val centerX: Float get() = (minX + maxX) * 0.5f
    }

    private data class ClusteredOcrBlock(
        val lines: MutableList<String>,
        var minX: Float,
        var minY: Float,
        var maxX: Float,
        var maxY: Float,
        var avgLineHeight: Float,
    ) {
        val centerX: Float get() = (minX + maxX) * 0.5f
        val centerY: Float get() = (minY + maxY) * 0.5f
        val width: Float get() = (maxX - minX).coerceAtLeast(0.03f)
        val joinedText: String
            get() = lines.joinToString(" ").replace(Regex("""\s+"""), " ").trim()

        fun toBBox(): NormalizedBBox = NormalizedBBox(
            x = minX.coerceIn(0f, 0.96f),
            y = minY.coerceIn(0f, 0.96f),
            width = (maxX - minX).coerceIn(0.04f, 1f - minX.coerceIn(0f, 0.96f)),
            height = (maxY - minY).coerceIn(0.03f, 1f - minY.coerceIn(0f, 0.96f)),
        )
    }

    private fun clusterOcrLines(
        visionText: Text,
        imgW: Int,
        imgH: Int,
    ): List<ClusteredOcrBlock> {
        val wF = imgW.coerceAtLeast(1).toFloat()
        val hF = imgH.coerceAtLeast(1).toFloat()
        val lineBoxes = mutableListOf<OcrLineBox>()

        for (block in visionText.textBlocks) {
            if (block.lines.isNotEmpty()) {
                for (line in block.lines) {
                    val clean = line.text.replace(Regex("""\s+"""), " ").trim()
                    val box = line.boundingBox ?: block.boundingBox ?: continue
                    if (clean.isNotEmpty()) {
                        lineBoxes.add(
                            OcrLineBox(
                                text = clean,
                                minX = (box.left / wF).coerceIn(0f, 0.98f),
                                minY = (box.top / hF).coerceIn(0f, 0.98f),
                                maxX = (box.right / wF).coerceIn(0.02f, 1f),
                                maxY = (box.bottom / hF).coerceIn(0.02f, 1f),
                            ),
                        )
                    }
                }
            } else {
                val clean = block.text.replace(Regex("""\s+"""), " ").trim()
                val box = block.boundingBox ?: continue
                if (clean.isNotEmpty()) {
                    lineBoxes.add(
                        OcrLineBox(
                            text = clean,
                            minX = (box.left / wF).coerceIn(0f, 0.98f),
                            minY = (box.top / hF).coerceIn(0f, 0.98f),
                            maxX = (box.right / wF).coerceIn(0.02f, 1f),
                            maxY = (box.bottom / hF).coerceIn(0.02f, 1f),
                        ),
                    )
                }
            }
        }

        if (lineBoxes.isEmpty()) return emptyList()

        val sortedLines = lineBoxes.sortedWith(compareBy<OcrLineBox> { it.minY }.thenBy { it.minX })
        val clusters = mutableListOf<ClusteredOcrBlock>()

        for (line in sortedLines) {
            var bestTarget: ClusteredOcrBlock? = null
            var bestScore = Float.MAX_VALUE

            for (cluster in clusters) {
                val verticalGap = line.minY - cluster.maxY
                val maxAllowedVGap = max(cluster.avgLineHeight, line.height) * 1.45f
                if (verticalGap > maxAllowedVGap || line.maxY < cluster.minY - maxAllowedVGap) {
                    continue
                }

                // Do not merge side-by-side sibling boxes into one vertical block unless they clearly overlap horizontally
                val overlapX = (min(cluster.maxX, line.maxX) - max(cluster.minX, line.minX)).coerceAtLeast(0f)
                val minWidth = min(cluster.width, line.width)
                val hasOverlap = overlapX >= minWidth * 0.25f
                val horizGap = max(0f, max(cluster.minX - line.maxX, line.minX - cluster.maxX))
                val alignedCenters = abs(cluster.centerX - line.centerX) <= max(cluster.width, line.width) * 0.55f

                if (hasOverlap || (alignedCenters && horizGap <= 0.04f)) {
                    val distanceScore = verticalGap.coerceAtLeast(0f) + abs(cluster.centerX - line.centerX) * 0.5f
                    if (distanceScore < bestScore) {
                        bestScore = distanceScore
                        bestTarget = cluster
                    }
                }
            }

            if (bestTarget != null) {
                bestTarget.lines.add(line.text)
                bestTarget.minX = min(bestTarget.minX, line.minX)
                bestTarget.minY = min(bestTarget.minY, line.minY)
                bestTarget.maxX = max(bestTarget.maxX, line.maxX)
                bestTarget.maxY = max(bestTarget.maxY, line.maxY)
                bestTarget.avgLineHeight = (bestTarget.avgLineHeight + line.height) * 0.5f
            } else {
                clusters.add(
                    ClusteredOcrBlock(
                        lines = mutableListOf(line.text),
                        minX = line.minX,
                        minY = line.minY,
                        maxX = line.maxX,
                        maxY = line.maxY,
                        avgLineHeight = line.height,
                    ),
                )
            }
        }

        return clusters
    }

    private fun buildIrFromMlKitWithTiming(
        visionText: Text,
        imgW: Int,
        imgH: Int,
        spokenOverride: String,
    ): Pair<GraphIR, Double> {
        val clusteredBlocks = clusterOcrLines(visionText, imgW, imgH)

        val preCombinedText = clusteredBlocks.joinToString("\n") { it.lines.joinToString("\n") }
        clusteredBlocks.forEach { cluster ->
            for (i in cluster.lines.indices) {
                cluster.lines[i] = sanitizeEngineeringOcrLine(cluster.lines[i], preCombinedText)
            }
        }

        val combinedText = buildString {
            append(clusteredBlocks.joinToString("\n") { it.lines.joinToString("\n") })
            if (spokenOverride.isNotBlank()) {
                append('\n')
                append(spokenOverride)
            }
        }

        if (clusteredBlocks.isEmpty()) {
            val emptyIr = GraphIR(
                domain = inferDomain(combinedText),
                title = "No Text Recognized Offline",
                version = 1,
                summary = "On-device ML Kit OCR found no readable text blocks in the captured frame.",
                spokenOverrideApplied = spokenOverride.trim(),
                nodes = emptyList(),
                edges = emptyList(),
                diagnostics = listOf(
                    GraphDiagnostic(
                        code = "EMPTY_OCR",
                        severity = DiagnosticSeverity.WARNING,
                        message = "No text detected by offline ML Kit OCR. Move closer, enable Torch, or switch to Online Vision.",
                        nodeIds = emptyList(),
                    ),
                ),
                equations = emptyList(),
                takeaways = listOf("Captured ${imgW}x${imgH} offline frame processed with 0 cloud bytes."),
                sqlDdl = "",
                mermaid = "flowchart TD\n  n_empty([\"No Text Detected\"])",
            )
            return emptyIr to 0.1
        }

        // Topological rank clustering: infer dominant axis (Left-to-Right vs Top-to-Bottom)
        val minCx = clusteredBlocks.minOf { it.centerX }
        val maxCx = clusteredBlocks.maxOf { it.centerX }
        val minCy = clusteredBlocks.minOf { it.centerY }
        val maxCy = clusteredBlocks.maxOf { it.centerY }
        val spanX = maxCx - minCx
        val spanY = maxCy - minCy
        val horizontalFlow = spanX > spanY * 1.15f && clusteredBlocks.size >= 3

        val sortedForRanks = if (horizontalFlow) {
            clusteredBlocks.sortedWith(compareBy<ClusteredOcrBlock> { it.centerX }.thenBy { it.centerY })
        } else {
            clusteredBlocks.sortedWith(compareBy<ClusteredOcrBlock> { it.centerY }.thenBy { it.centerX })
        }

        val rankTolerance = if (horizontalFlow) 0.14f else 0.10f
        val rankedClusters = mutableListOf<MutableList<ClusteredOcrBlock>>()
        var rankAnchor = 0f
        for (block in sortedForRanks) {
            val primaryCoord = if (horizontalFlow) block.centerX else block.centerY
            if (rankedClusters.isEmpty() || abs(primaryCoord - rankAnchor) > rankTolerance) {
                rankedClusters.add(mutableListOf(block))
                rankAnchor = primaryCoord
            } else {
                rankedClusters.last().add(block)
            }
        }

        // Order within each rank along secondary axis for strictly non-crossing edges
        val orderedRanks = rankedClusters.map { rank ->
            if (horizontalFlow) {
                rank.sortedBy { it.centerY }
            } else {
                rank.sortedBy { it.centerX }
            }
        }
        val flatOrderedClusters = orderedRanks.flatten()

        val parsedSchemas = extractOfflineSchemas(flatOrderedClusters)
        var domain = inferDomain(combinedText)
        if (parsedSchemas.isNotEmpty() && domain == GraphDomain.GENERAL) {
            domain = GraphDomain.DATABASE
        }

        val equations = flatOrderedClusters
            .flatMap { it.lines }
            .filter { line ->
                line.contains("=") ||
                    line.contains("->") ||
                    line.contains("=>") ||
                    line.contains("∑") ||
                    line.contains("∫") ||
                    Regex("""\b\d*[A-Z][a-z]?\d*\s*\+\s*\d*[A-Z]""").containsMatchIn(line)
            }
            .distinct()

        val equationHeavy = isEquationHeavyOffline(combinedText, domain, parsedSchemas, equations)
        if (!equationHeavy &&
            domain == GraphDomain.GENERAL &&
            orderedRanks.size >= 2 &&
            flatOrderedClusters.size >= 2
        ) {
            domain = GraphDomain.PROCESS
        }

        val clusterToNodeId = HashMap<ClusteredOcrBlock, String>()
        val nodes = flatOrderedClusters.mapIndexed { idx, cluster ->
            val rawLabel = formatClusterNodeLabel(cluster)
            val trimmedLabel = if (rawLabel.length > 52) "${rawLabel.take(49)}..." else rawLabel
            val nodeId = "N${idx + 1}"
            clusterToNodeId[cluster] = nodeId
            val detectedType = if (extractTableDefFromCluster(cluster) != null) {
                NodeType.DATABASE
            } else {
                inferNodeType(cluster.joinedText, domain)
            }
            GraphNode(
                id = nodeId,
                label = trimmedLabel,
                type = detectedType,
                bbox = cluster.toBBox(),
            )
        }
        val nodeById = nodes.associateBy { it.id }

        // Never manufacture fake flowchart arrows between equations on math/physics sheets offline
        val edges = mutableListOf<GraphEdge>()
        if (!equationHeavy) {
            val edgeKeys = HashSet<String>()
            for (r in 0 until orderedRanks.size - 1) {
                val currRank = orderedRanks[r]
                val nextRank = orderedRanks[r + 1]
                val m = currRank.size
                val k = nextRank.size
                if (m == 0 || k == 0) continue

                for (i in currRank.indices) {
                    val fromCluster = currRank[i]
                    val fromId = clusterToNodeId[fromCluster] ?: continue
                    val fromNode = nodeById[fromId] ?: continue

                    if (m == 1 && k > 1) {
                        nextRank.forEachIndexed { j, toCluster ->
                            val toId = clusterToNodeId[toCluster] ?: return@forEachIndexed
                            val (cond, lbl) = when {
                                fromNode.type == NodeType.DECISION && j == 0 -> EdgeCondition.TRUE to "yes"
                                fromNode.type == NodeType.DECISION && j == 1 -> EdgeCondition.FALSE to "no"
                                else -> EdgeCondition.ALWAYS to ""
                            }
                            if (edgeKeys.add("$fromId->$toId")) {
                                edges.add(GraphEdge(from = fromId, to = toId, label = lbl, condition = cond))
                            }
                        }
                    } else {
                        val targetIdx = ((i.toFloat() / m.toFloat()) * k.toFloat()).toInt().coerceIn(0, k - 1)
                        val toId = clusterToNodeId[nextRank[targetIdx]] ?: continue
                        val (cond, lbl) = if (fromNode.type == NodeType.DECISION) {
                            EdgeCondition.TRUE to "yes"
                        } else {
                            EdgeCondition.ALWAYS to ""
                        }
                        if (edgeKeys.add("$fromId->$toId")) {
                            edges.add(GraphEdge(from = fromId, to = toId, label = lbl, condition = cond))
                        }
                    }
                }

                for (j in nextRank.indices) {
                    val toId = clusterToNodeId[nextRank[j]] ?: continue
                    val hasIncoming = edges.any { it.to == toId }
                    if (!hasIncoming) {
                        val srcIdx = ((j.toFloat() / k.toFloat()) * m.toFloat()).toInt().coerceIn(0, m - 1)
                        val fromId = clusterToNodeId[currRank[srcIdx]] ?: continue
                        val fromNode = nodeById[fromId]
                        val (cond, lbl) = if (fromNode?.type == NodeType.DECISION) {
                            EdgeCondition.FALSE to "alt"
                        } else {
                            EdgeCondition.ALWAYS to ""
                        }
                        if (edgeKeys.add("$fromId->$toId")) {
                            edges.add(GraphEdge(from = fromId, to = toId, label = lbl, condition = cond))
                        }
                    }
                }
            }
        }

        val (sqlDdl, sampleQuerySql) = if (equationHeavy) {
            "" to ""
        } else {
            buildOfflineSqliteSchemaAndQuery(
                parsedSchemas = parsedSchemas,
                nodes = nodes,
                domain = domain,
                combinedText = combinedText,
            )
        }

        val title = flatOrderedClusters.first().lines.first().take(44)
            .ifBlank { "${domain.displayLabel} Board (Offline)" }

        val draft = GraphIR(
            domain = domain,
            title = title,
            version = 1,
            summary = if (equationHeavy) {
                "Offline ML Kit extracted ${equations.size} equation line(s) from ${clusteredBlocks.size} sheet region(s) with 0 cloud bytes."
            } else {
                buildString {
                    append("Offline ML Kit clustered ${clusteredBlocks.size} diagram region(s) across ${orderedRanks.size} rank(s)")
                    if (parsedSchemas.isNotEmpty()) {
                        append(" and extracted ${parsedSchemas.size} SQL table schema(s)")
                    }
                    append(" with 0 cloud bytes.")
                }
            },
            spokenOverrideApplied = spokenOverride.trim(),
            nodes = nodes,
            edges = edges,
            diagnostics = if (equationHeavy) {
                listOf(
                    GraphDiagnostic(
                        code = "OFFLINE_MATH_PLAIN_TEXT",
                        severity = DiagnosticSeverity.INFO,
                        message = OFFLINE_MATH_NOTICE,
                        nodeIds = emptyList(),
                    ),
                )
            } else {
                emptyList()
            },
            equations = equations,
            takeaways = buildList {
                if (equationHeavy) {
                    add(OFFLINE_MATH_NOTICE)
                }
                add("Clustered ${nodes.size} whiteboard region(s) via on-device ML Kit OCR (0 cloud bytes).")
                if (parsedSchemas.isNotEmpty()) {
                    add("Generated ${parsedSchemas.size} multi-column CREATE TABLE schema(s) + live SELECT check.")
                }
                if (equations.isNotEmpty()) {
                    add("Captured ${equations.size} formula/reaction expression(s).")
                }
            },
            sqlDdl = sqlDdl,
            sampleQuerySql = sampleQuerySql,
            mermaid = "",
        )

        val lintStartNs = System.nanoTime()
        val linterDiagnostics = GraphLinter.analyze(draft)
        val mergedDiagnostics = GraphLinter.mergeDiagnostics(draft.diagnostics, linterDiagnostics, draft)
        val lintMs = ((System.nanoTime() - lintStartNs) / 1_000_000.0).coerceAtLeast(0.1)

        val baseIr = draft.copy(
            diagnostics = mergedDiagnostics,
            mermaid = if (equationHeavy) "" else buildMermaid(draft),
        )

        val finalIr = if (spokenOverride.isNotBlank()) {
            applyEditOfflineMlKit(baseIr, spokenOverride).ir.copy(version = 1)
        } else {
            baseIr
        }
        return finalIr to lintMs
    }

    private fun sanitizeEngineeringOcrLine(rawLine: String, fullContext: String): String {
        var cleaned = rawLine.trim()
        val lowerCtx = fullContext.lowercase()
        val isCircuitOrFreqContext =
            lowerCtx.contains("c=") ||
                lowerCtx.contains("c =") ||
                lowerCtx.contains("hz") ||
                lowerCtx.contains("vout") ||
                lowerCtx.contains("vin") ||
                lowerCtx.contains("xc") ||
                lowerCtx.contains("xe=") ||
                lowerCtx.contains("fc") ||
                lowerCtx.contains("fe=") ||
                lowerCtx.contains("db") ||
                lowerCtx.contains("rc ") ||
                lowerCtx.contains("cutoff")

        cleaned = cleaned.replace(Regex("""\b([Xx])[eE]\s*="""), "$1c=")
        cleaned = cleaned.replace(Regex("""\b([Ff])[eE]\s*="""), "$1c=")

        if (isCircuitOrFreqContext) {
            cleaned = cleaned.replace(Regex("""(\d+(?:\.\d+)?)\s*k[Nn]\b"""), "$1 kΩ")
            cleaned = cleaned.replace(Regex("""\bk[Nn]\b"""), "kΩ")
        }
        return cleaned
    }

    private fun isEquationHeavyOffline(
        combinedText: String,
        domain: GraphDomain,
        parsedSchemas: List<ParsedOfflineTable>,
        equations: List<String>,
    ): Boolean {
        if (parsedSchemas.isNotEmpty()) return false
        if (domain == GraphDomain.MATH || domain == GraphDomain.PHYSICS || domain == GraphDomain.ENGINEERING) {
            return true
        }
        val lower = combinedText.lowercase()
        val hasFormulaTokens = combinedText.contains("=") ||
            lower.contains("hz") ||
            lower.contains("db") ||
            lower.contains("vout") ||
            lower.contains("sqrt") ||
            combinedText.contains("kΩ") ||
            lower.contains("xc=") ||
            lower.contains("fc=")
        val hasWorkflowTokens = lower.contains("if ") ||
            lower.contains("?") ||
            lower.contains("start") ||
            lower.contains("retry") ||
            lower.contains("approve") ||
            lower.contains("step 1")
        return hasFormulaTokens && equations.isNotEmpty() && !hasWorkflowTokens
    }

    private fun formatClusterNodeLabel(cluster: ClusteredOcrBlock): String {
        val firstLine = cluster.lines.firstOrNull().orEmpty()
        val tableMatch = Regex("""^([A-Za-z_][A-Za-z0-9_\s]{0,28})\((.+)\)$""").find(cluster.joinedText)
        if (tableMatch != null) {
            return tableMatch.groupValues[1].trim()
        }
        if (cluster.lines.size > 1 && firstLine.endsWith(":")) {
            return firstLine.trimEnd(':').trim()
        }
        return cluster.joinedText
    }

    private fun inferDomain(text: String): GraphDomain {
        val lower = text.lowercase()
        val scores = mutableMapOf(
            GraphDomain.BIOLOGY to 0,
            GraphDomain.DATABASE to 0,
            GraphDomain.ENGINEERING to 0,
            GraphDomain.PHYSICS to 0,
            GraphDomain.MATH to 0,
            GraphDomain.BUSINESS to 0,
            GraphDomain.SOFTWARE to 0,
        )

        listOf(
            "atp", "adp", "nadph", "rubp", "g3p", "calvin", "krebs", "glycolysis",
            "photosynthesis", "mitochondria", "chloroplast", "enzyme", "glucose",
            "cell", "dna", "rna", "protein", "osmosis", "mitosis", "co2", "h2o",
        ).forEach { if (lower.contains(it)) scores[GraphDomain.BIOLOGY] = scores[GraphDomain.BIOLOGY]!! + 2 }

        listOf(
            "create table", "primary key", "foreign key", "references", "schema",
            "sqlite", "sql", "varchar", "database", "erd", "entity", "join", "index",
        ).forEach { if (lower.contains(it)) scores[GraphDomain.DATABASE] = scores[GraphDomain.DATABASE]!! + 2 }

        listOf(
            "vout", "vin", "kω", "xc", "fc", "hz", "db", "rc ", "cutoff",
            "low pass", "high pass", "ohm", "capacitor", "resistor", "circuit", "impedance",
        ).forEach { if (lower.contains(it)) scores[GraphDomain.ENGINEERING] = scores[GraphDomain.ENGINEERING]!! + 3 }

        listOf(
            "newton", "velocity", "acceleration", "momentum", "joule", "watt", "force",
            "kinematic", "thermodynamic", "entropy", "wavelength", "frequency", "gravity",
        ).forEach { if (lower.contains(it)) scores[GraphDomain.PHYSICS] = scores[GraphDomain.PHYSICS]!! + 2 }

        listOf(
            "=", "∫", "∑", "lim", "dx", "dy", "sin", "cos", "tan", "theta",
            "log", "sqrt", "f(x)", "matrix", "integral", "derivative", "theorem",
        ).forEach { if (lower.contains(it)) scores[GraphDomain.MATH] = scores[GraphDomain.MATH]!! + 2 }

        listOf(
            "revenue", "kpi", "funnel", "crm", "roi", "customer", "sales", "lead",
            "churn", "onboarding", "sla", "budget", "conversion", "marketing", "stakeholder",
        ).forEach { if (lower.contains(it)) scores[GraphDomain.BUSINESS] = scores[GraphDomain.BUSINESS]!! + 2 }

        listOf(
            "auth", "api", "http", "endpoint", "cache", "retry", "server", "client",
            "token", "jwt", "worker", "queue", "function", "microservice", "loop", "deploy",
        ).forEach { if (lower.contains(it)) scores[GraphDomain.SOFTWARE] = scores[GraphDomain.SOFTWARE]!! + 2 }

        val best = scores.maxByOrNull { it.value }
        return if (best != null && best.value > 0) best.key else GraphDomain.GENERAL
    }

    private fun inferNodeType(label: String, domain: GraphDomain): NodeType {
        val lower = label.trim().lowercase()
        return when {
            lower.endsWith("?") || lower.startsWith("if ") || lower.contains("check") ||
                lower.contains("valid") || lower.contains("verify") -> NodeType.DECISION
            lower.contains("error") || lower.contains("fail") || lower.contains("exception") ||
                lower.contains("reject") || lower.contains("abort") -> NodeType.ERROR
            lower.contains("db") || lower.contains("database") || lower.contains("table") ||
                lower.contains("sql") || lower.contains("schema") || lower.contains("store") -> NodeType.DATABASE
            lower.startsWith("start") || lower.startsWith("begin") || lower == "input" -> NodeType.START
            lower.startsWith("end") || lower.startsWith("done") || lower.startsWith("finish") ||
                lower.startsWith("output") || lower.startsWith("return") -> NodeType.END
            domain == GraphDomain.BIOLOGY ||
                domain == GraphDomain.MATH ||
                domain == GraphDomain.PHYSICS ||
                domain == GraphDomain.ENGINEERING -> NodeType.CONCEPT
            else -> NodeType.PROCESS
        }
    }

    private data class ParsedOfflineTable(
        val tableName: String,
        val columns: List<Pair<String, String>>,
    )

    private fun extractOfflineSchemas(clusters: List<ClusteredOcrBlock>): List<ParsedOfflineTable> {
        val tables = mutableListOf<ParsedOfflineTable>()
        val used = HashSet<String>()
        for (cluster in clusters) {
            val parsed = extractTableDefFromCluster(cluster) ?: continue
            var name = parsed.tableName
            var idx = 2
            while (!used.add(name)) {
                name = "${parsed.tableName}_${idx++}"
            }
            tables.add(parsed.copy(tableName = name))
        }
        return tables
    }

    private fun extractTableDefFromCluster(cluster: ClusteredOcrBlock): ParsedOfflineTable? {
        val joined = cluster.joinedText

        // Form 1: TableName(col1, col2, col3)
        val parenMatch = Regex("""^([A-Za-z_][A-Za-z0-9_\s]{0,28})\(([^()]{2,200})\)$""").find(joined)
        if (parenMatch != null) {
            val rawTable = parenMatch.groupValues[1].trim()
            val rawCols = parenMatch.groupValues[2].split(',', ';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (rawCols.isNotEmpty() && !rawTable.lowercase().startsWith("step")) {
                return buildParsedTable(rawTable, rawCols)
            }
        }

        // Form 2: "TableName: col1, col2, col3" (single line)
        val colonInline = Regex("""^([A-Za-z_][A-Za-z0-9_\s]{0,28}):\s*(.+)$""").find(joined)
        if (colonInline != null && colonInline.groupValues[2].contains(",")) {
            val rawTable = colonInline.groupValues[1].trim()
            val rawCols = colonInline.groupValues[2].split(',', ';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (rawCols.size >= 2) {
                return buildParsedTable(rawTable, rawCols)
            }
        }

        // Form 3: Multi-line entity box ("Users" or "Users:" followed by 2+ attribute lines)
        if (cluster.lines.size >= 3) {
            val header = cluster.lines.first().trim().trimEnd(':').trim()
            val tailCols = cluster.lines.drop(1)
                .flatMap { it.split(',', ';') }
                .map { it.trim().trimStart('-', '*', '•').trim() }
                .filter { it.isNotEmpty() && it.length <= 36 && !it.contains("->") }
            val headerLooksEntity = header.split(Regex("""\s+""")).size <= 3 && !header.endsWith("?")
            val tailLooksColumns = tailCols.size >= 2 && tailCols.any {
                val low = it.lowercase()
                low == "id" || low.endsWith("_id") || low.contains("email") ||
                    low.contains("name") || low.contains("date") || low.contains("key") ||
                    low.contains("int") || low.contains("text")
            }
            if (headerLooksEntity && tailLooksColumns) {
                return buildParsedTable(header, tailCols)
            }
        }

        return null
    }

    private fun buildParsedTable(rawTableName: String, rawCols: List<String>): ParsedOfflineTable {
        val cleanTable = cleanSqlIdent(rawTableName, fallback = "entity_table")
        val seenCols = HashSet<String>()
        val columns = rawCols.mapIndexedNotNull { idx, rawToken ->
            val cleanedToken = rawToken.trim().trimStart('-', '*', '•').trim()
            if (cleanedToken.isEmpty()) return@mapIndexedNotNull null
            val parts = cleanedToken.split(Regex("""\s+"""))
            val rawColName = parts.first().trimEnd(':', ',')
            var colName = cleanSqlIdent(rawColName, fallback = "col_${idx + 1}")
            var suffix = 2
            while (!seenCols.add(colName)) {
                colName = "${colName}_${suffix++}"
            }
            val hint = cleanedToken.lowercase()
            val sqlType = when {
                (colName == "id" || (idx == 0 && (colName.endsWith("_id") || hint.contains("pk") || hint.contains("primary")))) ->
                    "INTEGER PRIMARY KEY AUTOINCREMENT"
                colName.endsWith("_id") || hint.contains("int") || colName.contains("count") ||
                    colName.contains("qty") || colName.contains("age") ->
                    "INTEGER NOT NULL DEFAULT 0"
                colName.contains("price") || colName.contains("amount") ||
                    colName.contains("total") || colName.contains("rate") || hint.contains("real") || hint.contains("float") ->
                    "REAL NOT NULL DEFAULT 0.0"
                else -> "TEXT NOT NULL DEFAULT ''"
            }
            colName to sqlType
        }
        val finalColumns = if (columns.none { it.second.contains("PRIMARY KEY") }) {
            listOf("id" to "INTEGER PRIMARY KEY AUTOINCREMENT") + columns
        } else {
            columns
        }
        return ParsedOfflineTable(tableName = cleanTable, columns = finalColumns)
    }

    private fun cleanSqlIdent(raw: String, fallback: String): String {
        val cleaned = raw.lowercase()
            .replace(Regex("""[^a-z0-9_]+"""), "_")
            .trim('_')
            .take(36)
        if (cleaned.isEmpty()) return fallback
        return if (cleaned.first().isDigit()) "t_$cleaned" else cleaned
    }

    private fun looksLikeTableSchema(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("create table") ||
            lower.contains("primary key") ||
            lower.contains("foreign key") ||
            Regex("""[A-Za-z_][A-Za-z0-9_]*\([^()]{2,}\)""").containsMatchIn(text) ||
            (lower.contains("table") && (lower.contains("id") || lower.contains("schema")))
    }

    private fun buildOfflineSqliteSchemaAndQuery(
        parsedSchemas: List<ParsedOfflineTable>,
        nodes: List<GraphNode>,
        domain: GraphDomain,
        combinedText: String,
    ): Pair<String, String> {
        val tables: List<ParsedOfflineTable> = when {
            parsedSchemas.isNotEmpty() -> parsedSchemas
            domain == GraphDomain.DATABASE || looksLikeTableSchema(combinedText) -> {
                val dbNodes = nodes.filter { it.type == NodeType.DATABASE }
                val candidates = if (dbNodes.isNotEmpty()) dbNodes else nodes.take(3)
                val usedNames = HashSet<String>()
                candidates.map { node ->
                    var name = cleanSqlIdent(node.label, fallback = "entity")
                    var idx = 2
                    while (!usedNames.add(name)) {
                        name = "${name}_${idx++}"
                    }
                    ParsedOfflineTable(
                        tableName = name,
                        columns = listOf(
                            "id" to "INTEGER PRIMARY KEY AUTOINCREMENT",
                            "label" to "TEXT NOT NULL",
                            "created_at" to "TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP",
                        ),
                    )
                }
            }
            else -> return "" to ""
        }

        val ddl = tables.joinToString("\n\n") { table ->
            val colDefs = table.columns.joinToString(",\n  ") { (name, type) -> "$name $type" }
            "CREATE TABLE IF NOT EXISTS ${table.tableName} (\n  $colDefs\n);"
        }

        val sampleTable = tables.first()
        val insertCols = sampleTable.columns.filterNot { it.second.contains("AUTOINCREMENT") }
        val sampleQuery = if (insertCols.isNotEmpty()) {
            val colNames = insertCols.joinToString(", ") { it.first }
            val values = insertCols.joinToString(", ") { (colName, colType) ->
                when {
                    colType.startsWith("INTEGER") -> "1"
                    colType.startsWith("REAL") -> "10.5"
                    colName.contains("email") -> "'demo@boardcompile.local'"
                    colName.contains("created") || colName.contains("date") -> "CURRENT_TIMESTAMP"
                    else -> "'${sampleTable.tableName}_sample'"
                }
            }
            "INSERT INTO ${sampleTable.tableName} ($colNames) VALUES ($values);\nSELECT * FROM ${sampleTable.tableName} LIMIT 5;"
        } else {
            "SELECT * FROM ${sampleTable.tableName} LIMIT 5;"
        }

        return ddl to sampleQuery
    }

    private fun buildMermaid(ir: GraphIR): String {
        if (ir.nodes.isEmpty()) return "flowchart TD\n  n_root([\"${ir.title.replace("\"", "'")}\"])"
        val sb = StringBuilder("flowchart TD\n")
        for (node in ir.nodes) {
            val safeLabel = node.label.replace("\"", "'").replace("\n", " ")
            val shape = when (node.type) {
                NodeType.START, NodeType.END -> "${node.id}([\"$safeLabel\"])"
                NodeType.DECISION -> "${node.id}{\"$safeLabel\"}"
                NodeType.DATABASE -> "${node.id}[(\"$safeLabel\")]"
                NodeType.ERROR -> "${node.id}[[\"$safeLabel\"]]"
                NodeType.CONCEPT -> "${node.id}(\"$safeLabel\")"
                NodeType.PROCESS -> "${node.id}[\"$safeLabel\"]"
            }
            sb.append("  ").append(shape).append('\n')
        }
        for (edge in ir.edges) {
            val lbl = edge.label.trim().replace("\"", "'")
            if (lbl.isNotEmpty()) {
                sb.append("  ${edge.from} -->|\"$lbl\"| ${edge.to}\n")
            } else {
                sb.append("  ${edge.from} --> ${edge.to}\n")
            }
        }
        return sb.toString().trimEnd()
    }

    private fun serializeIr(ir: GraphIR): JSONObject {
        return JSONObject().apply {
            put("domain", ir.domain.name)
            put("title", ir.title)
            put("version", ir.version)
            put("summary", ir.summary)
            put("spokenOverrideApplied", ir.spokenOverrideApplied)
            put(
                "nodes",
                JSONArray().apply {
                    ir.nodes.forEach { node ->
                        put(
                            JSONObject().apply {
                                put("id", node.id)
                                put("label", node.label)
                                put("type", node.type.name)
                                node.bbox?.let { box ->
                                    put(
                                        "bbox",
                                        JSONArray().apply {
                                            put(box.x.toDouble())
                                            put(box.y.toDouble())
                                            put(box.width.toDouble())
                                            put(box.height.toDouble())
                                        },
                                    )
                                }
                            },
                        )
                    }
                },
            )
            put(
                "edges",
                JSONArray().apply {
                    ir.edges.forEach { edge ->
                        put(
                            JSONObject().apply {
                                put("from", edge.from)
                                put("to", edge.to)
                                put("label", edge.label)
                                put("condition", edge.condition.name.lowercase())
                            },
                        )
                    }
                },
            )
            put(
                "diagnostics",
                JSONArray().apply {
                    ir.diagnostics.forEach { diag ->
                        put(
                            JSONObject().apply {
                                put("code", diag.code)
                                put("severity", diag.severity.name)
                                put("message", diag.message)
                                put(
                                    "nodeIds",
                                    JSONArray().apply { diag.nodeIds.forEach { put(it) } },
                                )
                            },
                        )
                    }
                },
            )
            put("equations", JSONArray().apply { ir.equations.forEach { put(it) } })
            put("takeaways", JSONArray().apply { ir.takeaways.forEach { put(it) } })
            put("sqlDdl", ir.sqlDdl)
            put("sampleQuerySql", ir.sampleQuerySql)
            put("mermaid", ir.mermaid)
            ir.simulation?.let { sim ->
                put(
                    "simulation",
                    JSONObject().apply {
                        put("mode", sim.mode.name)
                        put("title", sim.title)
                        put("sampleQuerySql", sim.sampleQuerySql)
                        put(
                            "controls",
                            JSONArray().apply {
                                sim.controls.forEach { ctrl ->
                                    put(
                                        JSONObject().apply {
                                            put("id", ctrl.id)
                                            put("label", ctrl.label)
                                            put("type", if (ctrl.type == SimulationControlType.SLIDER) "slider" else "toggle")
                                            if (ctrl.type == SimulationControlType.SLIDER) {
                                                put("min", (ctrl.min ?: 0f).toDouble())
                                                put("max", (ctrl.max ?: 100f).toDouble())
                                                put("step", (ctrl.step ?: 1f).toDouble())
                                                put("defaultValue", ctrl.defaultNum.toDouble())
                                                if (ctrl.unit.isNotBlank()) put("unit", ctrl.unit)
                                            } else {
                                                put("defaultValue", ctrl.defaultBool)
                                            }
                                            put("affectedNodeIds", JSONArray().apply { ctrl.affectedNodeIds.forEach { put(it) } })
                                            put("impactSummary", ctrl.impactSummary)
                                        },
                                    )
                                }
                            },
                        )
                    },
                )
            }
            ir.examPrep?.let { prep ->
                put(
                    "examPrep",
                    JSONObject().apply {
                        put("vivaQuestions", JSONArray().apply { prep.vivaQuestions.forEach { put(it) } })
                        put("commonTraps", JSONArray().apply { prep.commonTraps.forEach { put(it) } })
                        put("quickRevisionBullets", JSONArray().apply { prep.quickRevisionBullets.forEach { put(it) } })
                    },
                )
            }
        }
    }

    private fun parseIrJson(json: JSONObject): GraphIR {
        val domainStr = json.safeOptString("domain", "GENERAL").trim().uppercase()
        val domain = GraphDomain.entries.firstOrNull { it.name == domainStr } ?: GraphDomain.GENERAL

        val nodesArr = json.optJSONArray("nodes") ?: JSONArray()
        val nodes = buildList {
            for (i in 0 until nodesArr.length()) {
                val item = nodesArr.optJSONObject(i) ?: continue
                val id = item.safeOptString("id").trim()
                val label = item.safeOptString("label").trim()
                if (id.isEmpty() || label.isEmpty()) continue
                val typeStr = item.safeOptString("type", "PROCESS").trim().uppercase()
                val type = NodeType.entries.firstOrNull { it.name == typeStr } ?: NodeType.PROCESS
                val bboxArr = item.optJSONArray("bbox")
                val bbox = if (bboxArr != null && bboxArr.length() == 4) {
                    val raw0 = bboxArr.optDouble(0, 0.1).takeIf { !it.isNaN() && !it.isInfinite() } ?: 0.1
                    val raw1 = bboxArr.optDouble(1, 0.1).takeIf { !it.isNaN() && !it.isInfinite() } ?: 0.1
                    val raw2 = bboxArr.optDouble(2, 0.2).takeIf { !it.isNaN() && !it.isInfinite() } ?: 0.2
                    val raw3 = bboxArr.optDouble(3, 0.1).takeIf { !it.isNaN() && !it.isInfinite() } ?: 0.1
                    val x = raw0.toFloat().coerceIn(0f, 0.98f)
                    val y = raw1.toFloat().coerceIn(0f, 0.98f)
                    val w = raw2.toFloat().coerceIn(0.02f, 1f - x)
                    val h = raw3.toFloat().coerceIn(0.02f, 1f - y)
                    NormalizedBBox(x, y, w, h)
                } else {
                    null
                }
                add(GraphNode(id = id, label = label, type = type, bbox = bbox))
            }
        }

        val edgesArr = json.optJSONArray("edges") ?: JSONArray()
        val edges = buildList {
            for (i in 0 until edgesArr.length()) {
                val item = edgesArr.optJSONObject(i) ?: continue
                val from = item.safeOptString("from").trim()
                val to = item.safeOptString("to").trim()
                if (from.isEmpty() || to.isEmpty()) continue
                val label = item.safeOptString("label", "")
                val condStr = item.safeOptString("condition", "always").trim().uppercase()
                val cond = EdgeCondition.entries.firstOrNull { it.name == condStr } ?: EdgeCondition.ALWAYS
                add(GraphEdge(from = from, to = to, label = label, condition = cond))
            }
        }

        val diagArr = json.optJSONArray("diagnostics") ?: JSONArray()
        val diagnostics = buildList {
            for (i in 0 until diagArr.length()) {
                val item = diagArr.optJSONObject(i) ?: continue
                val code = item.safeOptString("code", "INFO").trim().ifBlank { "INFO" }
                val msg = item.safeOptString("message").trim()
                if (msg.isEmpty()) continue
                val sevStr = item.safeOptString("severity", "INFO").trim().uppercase()
                val sev = DiagnosticSeverity.entries.firstOrNull { it.name == sevStr } ?: DiagnosticSeverity.INFO
                val nodeIds = jsonArrayToStrings(item.optJSONArray("nodeIds"))
                add(GraphDiagnostic(code = code, severity = sev, message = msg, nodeIds = nodeIds))
            }
        }

        val equations = jsonArrayToStrings(json.optJSONArray("equations"))
        val takeaways = jsonArrayToStrings(json.optJSONArray("takeaways"))

        val examPrepObj = json.optJSONObject("examPrep")
        val examPrep = examPrepObj?.let { prep ->
            ExamPrepSpec(
                vivaQuestions = jsonArrayToStrings(prep.optJSONArray("vivaQuestions")),
                commonTraps = jsonArrayToStrings(prep.optJSONArray("commonTraps")),
                quickRevisionBullets = jsonArrayToStrings(prep.optJSONArray("quickRevisionBullets")),
            )
        }

        val simObj = if (json.isNull("simulation")) null else json.optJSONObject("simulation")
        val simulation = simObj?.let { parseSimulationJson(it) }
        val sampleQuerySql = json.safeOptString("sampleQuerySql", "").ifBlank {
            simulation?.sampleQuerySql.orEmpty()
        }

        return GraphIR(
            domain = domain,
            title = json.safeOptString("title", "Compiled Whiteboard").ifBlank { "Compiled Whiteboard" },
            version = json.safeOptInt("version", 1).coerceAtLeast(1),
            summary = json.safeOptString("summary", ""),
            spokenOverrideApplied = json.safeOptString("spokenOverrideApplied", ""),
            nodes = nodes,
            edges = edges,
            diagnostics = diagnostics,
            equations = equations,
            takeaways = takeaways,
            sqlDdl = json.safeOptString("sqlDdl", ""),
            sampleQuerySql = sampleQuerySql,
            mermaid = json.safeOptString("mermaid", ""),
            simulation = simulation,
            examPrep = examPrep,
        )
    }

    private fun parseSimulationJson(sim: JSONObject): SimulationSpec? {
        val modeStr = sim.safeOptString("mode", "PATHWAY_KNOCKOUT").trim().uppercase()
        val mode = SimulationMode.entries.firstOrNull { it.name == modeStr }
            ?: SimulationMode.PATHWAY_KNOCKOUT
        val title = sim.safeOptString("title", "Live What-If Sandbox").ifBlank { "Live What-If Sandbox" }
        val sampleQuerySql = sim.safeOptString("sampleQuerySql", "").trim()
        val ctrlArr = sim.optJSONArray("controls") ?: JSONArray()

        val controls = buildList {
            for (i in 0 until ctrlArr.length()) {
                val item = ctrlArr.optJSONObject(i) ?: continue
                val id = item.safeOptString("id", "ctrl_${i + 1}").ifBlank { "ctrl_${i + 1}" }
                val label = item.safeOptString("label", "").trim()
                if (label.isEmpty()) continue

                val typeStr = item.safeOptString("type", "toggle").trim().lowercase()
                val type = if (typeStr == "slider") SimulationControlType.SLIDER else SimulationControlType.TOGGLE
                val affected = jsonArrayToStrings(item.optJSONArray("affectedNodeIds"))
                val impactSummary = item.safeOptString("impactSummary", "").trim()

                if (type == SimulationControlType.TOGGLE) {
                    val rawDefault = if (item.isNull("defaultValue")) null else item.opt("defaultValue")
                    val defaultBool = when (rawDefault) {
                        is Boolean -> rawDefault
                        else -> item.optBoolean("defaultBool", false)
                    }
                    add(
                        SimulationControl(
                            id = id,
                            label = label,
                            type = SimulationControlType.TOGGLE,
                            defaultBool = defaultBool,
                            affectedNodeIds = affected,
                            impactSummary = impactSummary,
                        ),
                    )
                } else {
                    val minVal = item.safeOptDouble("min", 0.0).toFloat()
                    val rawMax = item.safeOptDouble("max", (minVal + 100f).toDouble()).toFloat()
                    val maxVal = if (rawMax > minVal) rawMax else minVal + 100f
                    val stepVal = item.safeOptDouble("step", ((maxVal - minVal) / 20f).toDouble())
                        .toFloat()
                        .takeIf { it > 0f } ?: ((maxVal - minVal) / 20f).coerceAtLeast(0.01f)
                    val rawDefault = if (item.isNull("defaultValue")) null else item.opt("defaultValue")
                    val defaultNum = when (rawDefault) {
                        is Number -> rawDefault.toFloat().let { if (it.isNaN() || it.isInfinite()) minVal else it }
                        else -> item.safeOptDouble("defaultNum", ((minVal + maxVal) * 0.5f).toDouble()).toFloat()
                    }.coerceIn(minVal, maxVal)
                    val unit = item.safeOptString("unit", "").trim()

                    add(
                        SimulationControl(
                            id = id,
                            label = label,
                            type = SimulationControlType.SLIDER,
                            min = minVal,
                            max = maxVal,
                            step = stepVal,
                            defaultNum = defaultNum,
                            unit = unit,
                            affectedNodeIds = affected,
                            impactSummary = impactSummary,
                        ),
                    )
                }
            }
        }

        if (controls.isEmpty() && sampleQuerySql.isEmpty()) return null
        return SimulationSpec(
            mode = mode,
            title = title,
            controls = controls,
            sampleQuerySql = sampleQuerySql,
        )
    }

    private fun jsonArrayToStrings(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                if (arr.isNull(i)) continue
                arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { add(it) }
            }
        }
    }

    private suspend fun <T> awaitTask(task: com.google.android.gms.tasks.Task<T>): T =
        suspendCancellableCoroutine { cont ->
            task.addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            task.addOnFailureListener { ex ->
                if (cont.isActive) cont.resumeWithException(ex)
            }
            task.addOnCanceledListener {
                cont.cancel()
            }
        }
}
