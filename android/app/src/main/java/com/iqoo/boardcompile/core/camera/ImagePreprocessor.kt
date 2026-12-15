package com.iqoo.boardcompile.core.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.exifinterface.media.ExifInterface
import com.iqoo.boardcompile.core.compiler.NormalizedBBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt

data class PreprocessedBoardImage(
    val originalBitmap: Bitmap,
    val originalBase64Jpeg: String,
    val originalWidth: Int,
    val originalHeight: Int,
    val croppedBitmap: Bitmap,
    val croppedBase64Jpeg: String,
    val croppedWidth: Int,
    val croppedHeight: Int,
    val cropRegion: NormalizedBBox,
    val trimmedPercent: Int,
    val autoCropMs: Long,
) {
    val bitmap: Bitmap get() = croppedBitmap
    val base64Jpeg: String get() = croppedBase64Jpeg
    val width: Int get() = croppedWidth
    val height: Int get() = croppedHeight
}

object ImagePreprocessor {
    const val GUIDE_HORIZONTAL_INSET = 0.07f
    const val GUIDE_VERTICAL_INSET = 0.09f
    private const val MAX_EDGE_PX = 1024
    private const val DECODE_SAMPLE_TARGET_PX = 1280
    private const val JPEG_QUALITY = 72

    /**
     * Captures a frame via CameraX and decodes it to a software `ARGB_8888` Bitmap
     * (`<= 1280px`) on `Dispatchers.IO` so the UI displays the real snapped photo immediately.
     */
    suspend fun decodeCameraCaptureBitmap(
        imageCapture: ImageCapture,
        executor: Executor,
    ): Bitmap {
        val (rawBytes, rotationDegrees) = suspendCancellableCoroutine { cont ->
            imageCapture.takePicture(
                executor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        try {
                            val buffer = image.planes.firstOrNull()?.buffer
                            if (buffer == null) {
                                if (cont.isActive) {
                                    cont.resumeWithException(
                                        IllegalStateException("CameraX returned an empty image buffer."),
                                    )
                                }
                                return
                            }
                            val bytes = ByteArray(buffer.remaining())
                            buffer.get(bytes)
                            val rotation = image.imageInfo.rotationDegrees
                            if (cont.isActive) {
                                cont.resume(bytes to rotation)
                            }
                        } catch (ex: Exception) {
                            if (cont.isActive) {
                                cont.resumeWithException(ex)
                            }
                        } finally {
                            image.close()
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) {
                            cont.resumeWithException(exception)
                        }
                    }
                },
            )
        }

        val decoded = withContext(Dispatchers.IO) {
            decodeSampledBitmap(rawBytes)
        }
        return withContext(Dispatchers.Default) {
            val rotated = rotateBitmap(decoded, rotationDegrees)
            if (rotated !== decoded) decoded.recycle()
            AutoBoardCropper.ensureSoftwareBitmap(rotated)
        }
    }

    /**
     * Decodes a gallery URI strictly via two-pass `BitmapFactory` (`inPreferredConfig = ARGB_8888`,
     * `inSampleSize` power-of-two `<= 1280px`) on `Dispatchers.IO` — never `ImageDecoder` hardware bitmaps.
     */
    suspend fun decodeGalleryUriBitmap(
        context: Context,
        uri: Uri,
    ): Bitmap {
        val rawBytes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("Unable to open selected image.")
        }
        if (rawBytes.isEmpty()) {
            throw IllegalStateException("Selected image file is empty.")
        }

        val orientation = withContext(Dispatchers.IO) {
            try {
                ExifInterface(ByteArrayInputStream(rawBytes)).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
        }

        val decoded = withContext(Dispatchers.IO) {
            decodeSampledBitmap(rawBytes)
        }
        return withContext(Dispatchers.Default) {
            val oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded) decoded.recycle()
            AutoBoardCropper.ensureSoftwareBitmap(oriented)
        }
    }

    /**
     * Runs `AutoBoardCropper`, resizes upload bitmaps to max `1024px` longest edge,
     * and compresses Base64 JPEG payloads at `72%` quality (~100 KB).
     */
    suspend fun prepareFromDecodedBitmap(decodedBitmap: Bitmap): PreprocessedBoardImage =
        withContext(Dispatchers.Default) {
            finalizeWithAutoCrop(decodedBitmap)
        }

    suspend fun captureAndPreprocess(
        imageCapture: ImageCapture,
        executor: Executor,
    ): PreprocessedBoardImage {
        val bitmap = decodeCameraCaptureBitmap(imageCapture, executor)
        return prepareFromDecodedBitmap(bitmap)
    }

    suspend fun preprocessGalleryUri(
        context: Context,
        uri: Uri,
    ): PreprocessedBoardImage {
        val bitmap = decodeGalleryUriBitmap(context, uri)
        return prepareFromDecodedBitmap(bitmap)
    }

    private fun decodeSampledBitmap(bytes: ByteArray): Bitmap {
        val boundsOpts = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)

        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) {
            throw IllegalStateException("Unable to decode image dimensions.")
        }

        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > DECODE_SAMPLE_TARGET_PX) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            ?: throw IllegalStateException("Failed to decode board bitmap.")
        return AutoBoardCropper.ensureSoftwareBitmap(decoded)
    }

    private fun rotateBitmap(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        val normalized = ((rotationDegrees % 360) + 360) % 360
        if (normalized == 0) return bitmap
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private suspend fun finalizeWithAutoCrop(source: Bitmap): PreprocessedBoardImage {
        val cropResult = AutoBoardCropper.autoCrop(source)
        val originalForUpload = scaleDownIfNeeded(cropResult.originalBitmap)
        val croppedForUpload = if (cropResult.croppedBitmap === cropResult.originalBitmap) {
            originalForUpload
        } else {
            scaleDownIfNeeded(cropResult.croppedBitmap)
        }

        val originalBase64 = encodeJpegBase64(originalForUpload)
        val croppedBase64 = if (croppedForUpload === originalForUpload) {
            originalBase64
        } else {
            encodeJpegBase64(croppedForUpload)
        }

        return PreprocessedBoardImage(
            originalBitmap = originalForUpload,
            originalBase64Jpeg = originalBase64,
            originalWidth = originalForUpload.width,
            originalHeight = originalForUpload.height,
            croppedBitmap = croppedForUpload,
            croppedBase64Jpeg = croppedBase64,
            croppedWidth = croppedForUpload.width,
            croppedHeight = croppedForUpload.height,
            cropRegion = cropResult.cropRegion,
            trimmedPercent = cropResult.trimmedPercent,
            autoCropMs = cropResult.autoCropMs,
        )
    }

    private fun scaleDownIfNeeded(source: Bitmap): Bitmap {
        val maxDim = max(source.width, source.height)
        if (maxDim <= MAX_EDGE_PX) return source
        val factor = MAX_EDGE_PX.toFloat() / maxDim.toFloat()
        val targetW = (source.width * factor).roundToInt().coerceAtLeast(1)
        val targetH = (source.height * factor).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    private fun encodeJpegBase64(bitmap: Bitmap): String {
        val stream = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) {
            throw IllegalStateException("Failed to encode preprocessed board JPEG.")
        }
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }
}
