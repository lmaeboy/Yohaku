package com.example.yomu.domain.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import com.example.yomu.domain.model.PanelCoordinate
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

class AITextDetector {
    private val recognizer = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())

    suspend fun detectText(
        originalBitmap: Bitmap,
        @Suppress("UNUSED_PARAMETER") confidenceThreshold: Float = 0.25f
    ): List<PanelCoordinate> = withContext(Dispatchers.Default) {
        try {
            val preparedBitmap = prepareBitmap(originalBitmap)
            val imageWidth = preparedBitmap.width.toFloat().coerceAtLeast(1f)
            val imageHeight = preparedBitmap.height.toFloat().coerceAtLeast(1f)
            val recognitionPasses = mutableListOf<Text>()
            recognize(preparedBitmap)?.let(recognitionPasses::add)

            // Stylized or low-contrast lettering often produces either no blocks or only one
            // fragment. A contrast pass supplies complementary hints in those sparse cases.
            val firstPass = recognitionPasses.firstOrNull()
            if (firstPass == null || firstPass.textBlocks.size < 2 || firstPass.text.length < 12) {
                val contrastBitmap = increaseContrast(preparedBitmap)
                recognize(contrastBitmap)?.let(recognitionPasses::add)
                contrastBitmap.recycle()
            }

            if (preparedBitmap !== originalBitmap) preparedBitmap.recycle()
            if (recognitionPasses.isEmpty()) return@withContext emptyList()
            val rawRegions = recognitionPasses.flatMap { it.textBlocks }.mapNotNull { block ->
                val box = block.boundingBox ?: block.lines
                    .mapNotNull { it.boundingBox }
                    .takeIf { it.isNotEmpty() }
                    ?.let { boxes ->
                        android.graphics.Rect(
                            boxes.minOf { it.left },
                            boxes.minOf { it.top },
                            boxes.maxOf { it.right },
                            boxes.maxOf { it.bottom }
                        )
                    }
                    ?: return@mapNotNull null

                val rect = RectF(
                    (box.left / imageWidth).coerceIn(0f, 1f),
                    (box.top / imageHeight).coerceIn(0f, 1f),
                    (box.right / imageWidth).coerceIn(0f, 1f),
                    (box.bottom / imageHeight).coerceIn(0f, 1f)
                )
                val area = rect.width() * rect.height()
                // Ignore extremely small noise
                if (rect.width() < 0.001f || rect.height() < 0.001f) return@mapNotNull null
                
                // Ignore massive text blocks (like spine text or giant background sound effects)
                if (area >= 0.08f || rect.width() > 0.4f || rect.height() > 0.4f) {
                    null
                } else {
                    PanelCoordinate(rect = rect, confidence = 0.95f, isText = true)
                }
            }

            mergeParagraphRegions(removeDuplicates(rawRegions))
        } catch (error: Exception) {
            error.printStackTrace()
            emptyList()
        }
    }

    private suspend fun recognize(bitmap: Bitmap): Text? {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        return suspendCancellableCoroutine { continuation ->
            recognizer.process(inputImage)
                .addOnSuccessListener { result ->
                    if (continuation.isActive) continuation.resume(result)
                }
                .addOnFailureListener {
                    if (continuation.isActive) continuation.resume(null)
                }
        }
    }

    private fun prepareBitmap(bitmap: Bitmap): Bitmap {
        val maximumDimension = maxOf(bitmap.width, bitmap.height).coerceAtLeast(1)
        val scale = when {
            maximumDimension > 2400 -> 2400f / maximumDimension.toFloat()
            maximumDimension < 1600 -> (1600f / maximumDimension.toFloat()).coerceAtMost(2.5f)
            else -> 1f
        }
        if (scale == 1f) return bitmap
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun increaseContrast(bitmap: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val contrast = 1.45f
        val translation = (-0.5f * contrast + 0.5f) * 255f
        val matrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translation,
                0f, contrast, 0f, 0f, translation,
                0f, 0f, contrast, 0f, translation,
                0f, 0f, 0f, 1f, 0f
            )
        )
        Canvas(output).drawBitmap(
            bitmap,
            0f,
            0f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(matrix)
            }
        )
        return output
    }

    private fun removeDuplicates(regions: List<PanelCoordinate>): List<PanelCoordinate> {
        val result = mutableListOf<PanelCoordinate>()
        regions.forEach { candidate ->
            val duplicate = result.firstOrNull { existing ->
                intersectionOverUnion(existing.rect, candidate.rect) >= 0.60f ||
                    containment(existing.rect, candidate.rect) >= 0.82f
            }
            if (duplicate == null) {
                result += candidate
            } else {
                duplicate.rect.union(candidate.rect)
            }
        }
        return result
    }

    private fun mergeParagraphRegions(regions: List<PanelCoordinate>): List<PanelCoordinate> {
        val merged = regions.map { it.copy(rect = RectF(it.rect)) }.toMutableList()
        var didMerge: Boolean
        do {
            didMerge = false
            outer@ for (firstIndex in 0 until merged.size) {
                for (secondIndex in firstIndex + 1 until merged.size) {
                    val first = merged[firstIndex]
                    val second = merged[secondIndex]
                    if (belongToSameParagraph(first.rect, second.rect)) {
                        val union = RectF(first.rect).apply { union(second.rect) }
                        merged[firstIndex] = first.copy(
                            rect = union,
                            confidence = maxOf(first.confidence, second.confidence)
                        )
                        merged.removeAt(secondIndex)
                        didMerge = true
                        break@outer
                    }
                }
            }
        } while (didMerge)
        return merged
    }

    private fun belongToSameParagraph(first: RectF, second: RectF): Boolean {
        val horizontalOverlap = overlap(first.left, first.right, second.left, second.right)
        val verticalOverlap = overlap(first.top, first.bottom, second.top, second.bottom)
        val horizontalOverlapRatio = horizontalOverlap / minOf(first.width(), second.width()).coerceAtLeast(0.001f)
        val verticalOverlapRatio = verticalOverlap / minOf(first.height(), second.height()).coerceAtLeast(0.001f)
        val verticalGap = maxOf(first.top - second.bottom, second.top - first.bottom, 0f)
        val horizontalGap = maxOf(first.left - second.right, second.left - first.right, 0f)
        val combined = RectF(first).apply { union(second) }

        // Restrict maximum merged box area to 5% of the screen (text bubbles shouldn't be huge)
        if (combined.width() * combined.height() > 0.05f) return false
        
        // Ensure the combined box doesn't become too wide or too tall
        if (combined.width() > 0.4f || combined.height() > 0.35f) return false

        // Use minOf for the gap threshold so a large merged box doesn't swallow distant small text
        val stackedLines = horizontalOverlapRatio >= 0.45f &&
            verticalGap <= minOf(first.height(), second.height()) * 1.5f
        val adjacentPieces = verticalOverlapRatio >= 0.60f &&
            horizontalGap <= minOf(first.width(), second.width()) * 1.5f
        return stackedLines || adjacentPieces
    }

    private fun overlap(firstStart: Float, firstEnd: Float, secondStart: Float, secondEnd: Float): Float =
        maxOf(0f, minOf(firstEnd, secondEnd) - maxOf(firstStart, secondStart))

    private fun containment(first: RectF, second: RectF): Float {
        val intersection = intersectionArea(first, second)
        val smaller = minOf(first.width() * first.height(), second.width() * second.height())
        return if (smaller > 0f) intersection / smaller else 0f
    }

    private fun intersectionOverUnion(first: RectF, second: RectF): Float {
        val intersection = intersectionArea(first, second)
        val union = first.width() * first.height() + second.width() * second.height() - intersection
        return if (union > 0f) intersection / union else 0f
    }

    private fun intersectionArea(first: RectF, second: RectF): Float {
        val width = maxOf(0f, minOf(first.right, second.right) - maxOf(first.left, second.left))
        val height = maxOf(0f, minOf(first.bottom, second.bottom) - maxOf(first.top, second.top))
        return width * height
    }
}
