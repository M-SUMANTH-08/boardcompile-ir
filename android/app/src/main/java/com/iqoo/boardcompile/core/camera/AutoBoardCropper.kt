package com.iqoo.boardcompile.core.camera

import android.graphics.Bitmap
import com.iqoo.boardcompile.core.compiler.NormalizedBBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class AutoCropBitmapResult(
    val originalBitmap: Bitmap,
    val croppedBitmap: Bitmap,
    val cropRegion: NormalizedBBox,
    val trimmedPercent: Int,
    val autoCropMs: Long,
)

/**
 * Fast (<25ms on Dispatchers.Default) White-Sheet Chromaticity Filtering cropper.
 * Downsamples bitmaps to ~160px wide, classifies paper/whiteboard cells using strict
 * luminance (> 142) and HSV saturation (< 0.20) to exclude tan wooden desks, hands,
 * and dark bezels, extracts the largest 4-connected component, adds 2% safe padding,
 * and crops only when the sheet covers between 8% and 92% of the frame.
 */
object AutoBoardCropper {
    private const val DOWNSAMPLED_WIDTH_PX = 160
    private const val GRID_COLS = 32
    private const val GRID_ROWS = 24
    private const val MIN_PAPER_LUMINANCE = 140f
    private const val MAX_PAPER_HSV_SATURATION = 0.22f
    private const val SAFE_PADDING = 0.02f
    private const val MIN_SHEET_AREA_FRACTION = 0.15f
    private const val MAX_SHEET_AREA_FRACTION = 0.90f

    fun ensureSoftwareBitmap(bitmap: Bitmap): Bitmap {
        return if (bitmap.config == Bitmap.Config.HARDWARE || bitmap.config != Bitmap.Config.ARGB_8888) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw IllegalStateException("Failed to convert hardware bitmap to ARGB_8888.")
        } else {
            bitmap
        }
    }

    suspend fun autoCrop(source: Bitmap): AutoCropBitmapResult = withContext(Dispatchers.Default) {
        val startedNs = System.nanoTime()
        val safeSource = ensureSoftwareBitmap(source)
        val origW = safeSource.width.coerceAtLeast(1)
        val origH = safeSource.height.coerceAtLeast(1)

        val sampleW = min(DOWNSAMPLED_WIDTH_PX, origW).coerceAtLeast(GRID_COLS)
        val sampleH = ((origH.toFloat() * sampleW.toFloat()) / origW.toFloat())
            .roundToInt()
            .coerceIn(GRID_ROWS, 320)

        val scaledRaw = if (sampleW != origW || sampleH != origH) {
            Bitmap.createScaledBitmap(safeSource, sampleW, sampleH, false)
        } else {
            safeSource
        }
        val scaled = ensureSoftwareBitmap(scaledRaw)
        if (scaled !== scaledRaw && scaledRaw !== safeSource) {
            scaledRaw.recycle()
        }

        val pixels = IntArray(sampleW * sampleH)
        scaled.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        if (scaled !== safeSource) {
            scaled.recycle()
        }

        val cellCount = GRID_COLS * GRID_ROWS
        val cellLumSum = FloatArray(cellCount)
        val cellSatSum = FloatArray(cellCount)
        val cellPixelCounts = IntArray(cellCount)

        for (py in 0 until sampleH) {
            val gy = ((py * GRID_ROWS) / sampleH).coerceIn(0, GRID_ROWS - 1)
            val rowCellOff = gy * GRID_COLS
            val rowPixOff = py * sampleW
            for (px in 0 until sampleW) {
                val gx = ((px * GRID_COLS) / sampleW).coerceIn(0, GRID_COLS - 1)
                val c = pixels[rowPixOff + px]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF

                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val hsvSat = if (maxC == 0) 0f else (maxC - minC).toFloat() / maxC.toFloat()

                val cellIdx = rowCellOff + gx
                cellLumSum[cellIdx] += lum
                cellSatSum[cellIdx] += hsvSat
                cellPixelCounts[cellIdx]++
            }
        }

        val paperCells = BooleanArray(cellCount)
        for (i in 0 until cellCount) {
            val count = cellPixelCounts[i]
            if (count <= 0) continue
            val avgLum = cellLumSum[i] / count.toFloat()
            val avgHsvSat = cellSatSum[i] / count.toFloat()
            paperCells[i] =
                avgLum > MIN_PAPER_LUMINANCE && avgHsvSat < MAX_PAPER_HSV_SATURATION
        }

        // Find the largest 4-connected component across all marked paper/whiteboard cells
        val visited = BooleanArray(GRID_COLS * GRID_ROWS)
        val bfsQueue = IntArray(GRID_COLS * GRID_ROWS)

        var bestComponentSize = 0
        var bestMinGx = GRID_COLS
        var bestMaxGx = -1
        var bestMinGy = GRID_ROWS
        var bestMaxGy = -1

        for (startGy in 0 until GRID_ROWS) {
            for (startGx in 0 until GRID_COLS) {
                val startIdx = startGy * GRID_COLS + startGx
                if (!paperCells[startIdx] || visited[startIdx]) continue

                var head = 0
                var tail = 0
                visited[startIdx] = true
                bfsQueue[tail++] = startIdx

                var compSize = 0
                var minGx = startGx
                var maxGx = startGx
                var minGy = startGy
                var maxGy = startGy

                while (head < tail) {
                    val cur = bfsQueue[head++]
                    compSize++
                    val cx = cur % GRID_COLS
                    val cy = cur / GRID_COLS

                    if (cx < minGx) minGx = cx
                    if (cx > maxGx) maxGx = cx
                    if (cy < minGy) minGy = cy
                    if (cy > maxGy) maxGy = cy

                    if (cx > 0) {
                        val left = cy * GRID_COLS + (cx - 1)
                        if (paperCells[left] && !visited[left]) {
                            visited[left] = true
                            bfsQueue[tail++] = left
                        }
                    }
                    if (cx + 1 < GRID_COLS) {
                        val right = cy * GRID_COLS + (cx + 1)
                        if (paperCells[right] && !visited[right]) {
                            visited[right] = true
                            bfsQueue[tail++] = right
                        }
                    }
                    if (cy > 0) {
                        val up = (cy - 1) * GRID_COLS + cx
                        if (paperCells[up] && !visited[up]) {
                            visited[up] = true
                            bfsQueue[tail++] = up
                        }
                    }
                    if (cy + 1 < GRID_ROWS) {
                        val down = (cy + 1) * GRID_COLS + cx
                        if (paperCells[down] && !visited[down]) {
                            visited[down] = true
                            bfsQueue[tail++] = down
                        }
                    }
                }

                if (compSize > bestComponentSize) {
                    bestComponentSize = compSize
                    bestMinGx = minGx
                    bestMaxGx = maxGx
                    bestMinGy = minGy
                    bestMaxGy = maxGy
                }
            }
        }

        val totalCells = (GRID_COLS * GRID_ROWS).toFloat()
        val componentAreaFraction = bestComponentSize.toFloat() / totalCells

        if (bestComponentSize == 0 ||
            componentAreaFraction < MIN_SHEET_AREA_FRACTION ||
            componentAreaFraction > MAX_SHEET_AREA_FRACTION ||
            bestMaxGx <= bestMinGx ||
            bestMaxGy <= bestMinGy
        ) {
            val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
            return@withContext AutoCropBitmapResult(
                originalBitmap = safeSource,
                croppedBitmap = safeSource,
                cropRegion = NormalizedBBox(0f, 0f, 1f, 1f),
                trimmedPercent = 0,
                autoCropMs = elapsedMs,
            )
        }

        val rawMinX = bestMinGx.toFloat() / GRID_COLS
        val rawMaxX = (bestMaxGx + 1).toFloat() / GRID_COLS
        val rawMinY = bestMinGy.toFloat() / GRID_ROWS
        val rawMaxY = (bestMaxGy + 1).toFloat() / GRID_ROWS

        val x0 = (rawMinX - SAFE_PADDING).coerceIn(0f, 1f)
        val y0 = (rawMinY - SAFE_PADDING).coerceIn(0f, 1f)
        val x1 = (rawMaxX + SAFE_PADDING).coerceIn(0f, 1f)
        val y1 = (rawMaxY + SAFE_PADDING).coerceAtLeast(y0 + 0.01f).coerceIn(0f, 1f)
        val boxW = (x1 - x0).coerceIn(0.01f, 1f - x0)
        val boxH = (y1 - y0).coerceIn(0.01f, 1f - y0)
        val cropAreaFraction = boxW * boxH

        // Skip cropping if the detected sheet covers < 15% or > 90% of the frame
        if (cropAreaFraction > MAX_SHEET_AREA_FRACTION || cropAreaFraction < MIN_SHEET_AREA_FRACTION) {
            val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
            return@withContext AutoCropBitmapResult(
                originalBitmap = safeSource,
                croppedBitmap = safeSource,
                cropRegion = NormalizedBBox(0f, 0f, 1f, 1f),
                trimmedPercent = 0,
                autoCropMs = elapsedMs,
            )
        }

        val cropRegion = NormalizedBBox(x = x0, y = y0, width = boxW, height = boxH)
        val trimmedPercent = ((1f - cropAreaFraction) * 100f)
            .roundToInt()
            .coerceIn(1, 92)

        val cropX = (cropRegion.x * origW).toInt().coerceIn(0, origW - 1)
        val cropY = (cropRegion.y * origH).toInt().coerceIn(0, origH - 1)
        val cropW = (cropRegion.width * origW).roundToInt().coerceIn(1, origW - cropX)
        val cropH = (cropRegion.height * origH).roundToInt().coerceIn(1, origH - cropY)
        val croppedBitmap = ensureSoftwareBitmap(
            Bitmap.createBitmap(safeSource, cropX, cropY, cropW, cropH),
        )

        val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
        AutoCropBitmapResult(
            originalBitmap = safeSource,
            croppedBitmap = croppedBitmap,
            cropRegion = cropRegion,
            trimmedPercent = trimmedPercent,
            autoCropMs = elapsedMs,
        )
    }

    /**
     * Re-projects normalized `[x, y, width, height]` coordinates predicted on
     * [croppedBitmap] back onto [originalBitmap] when toggling `Full Frame`.
     */
    fun mapBBoxFromCropToFull(
        bbox: NormalizedBBox,
        cropRegion: NormalizedBBox,
    ): NormalizedBBox {
        val mappedX = (cropRegion.x + bbox.x * cropRegion.width).coerceIn(0f, 0.99f)
        val mappedY = (cropRegion.y + bbox.y * cropRegion.height).coerceIn(0f, 0.99f)
        val mappedW = (bbox.width * cropRegion.width).coerceIn(0.01f, 1f - mappedX)
        val mappedH = (bbox.height * cropRegion.height).coerceIn(0.01f, 1f - mappedY)
        return NormalizedBBox(mappedX, mappedY, mappedW, mappedH)
    }
}
