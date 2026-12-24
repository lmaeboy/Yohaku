package com.example.yomu.domain.ai

import android.graphics.RectF
import com.example.yomu.domain.model.PanelCoordinate
import kotlin.math.ceil

object GuidedReadingPlanner {
    fun buildReadingRegions(
        panels: List<PanelCoordinate>,
        textHints: List<PanelCoordinate>,
        pageAspectRatio: Float
    ): List<PanelCoordinate> {
        val stablePanels = removeDuplicateRegions(panels)
        val textAssistedPanels = attachTextHints(stablePanels, removeDuplicateRegions(textHints))
        if (textAssistedPanels.isEmpty()) {
            return listOf(PanelCoordinate(rect = RectF(0f, 0f, 1f, 1f), confidence = 1f))
        }

        return XYCutAlgorithm.sortReadingRegions(textAssistedPanels)
    }

    private fun attachTextHints(
        panels: List<PanelCoordinate>,
        textHints: List<PanelCoordinate>
    ): List<PanelCoordinate> {
        if (textHints.isEmpty()) return panels

        val assisted = panels.toMutableList()

        textHints.forEach { text ->
            assisted += text.copy(
                rect = makeContextRegion(text.rect),
                isText = true
            )
        }

        return removeDuplicateRegions(assisted)
    }

    private fun makeContextRegion(text: RectF): RectF {
        // Expand the text box slightly to provide some context, 
        // but avoid making it so massive that it overlaps other panels.
        val targetWidth = maxOf(text.width() * 1.15f, 0.05f)
        val targetHeight = maxOf(text.height() * 1.15f, 0.05f)
        return clamp(
            RectF(
                text.centerX() - targetWidth / 2f,
                text.centerY() - targetHeight / 2f,
                text.centerX() + targetWidth / 2f,
                text.centerY() + targetHeight / 2f
            )
        )
    }



    private fun removeDuplicateRegions(regions: List<PanelCoordinate>): List<PanelCoordinate> {
        val result = mutableListOf<PanelCoordinate>()
        regions.sortedByDescending { it.confidence }.forEach { candidate ->
            val duplicateIndex = result.indexOfFirst { existing ->
                existing.isText == candidate.isText && (
                    intersectionOverUnion(existing.rect, candidate.rect) >= 0.65f ||
                    intersectionRatio(existing.rect, candidate.rect) >= 0.82f
                )
            }
            if (duplicateIndex == -1) {
                result += candidate
            } else {
                val existing = result[duplicateIndex]
                val union = RectF(existing.rect).apply { union(candidate.rect) }
                result[duplicateIndex] = existing.copy(
                    rect = clamp(union),
                    confidence = maxOf(existing.confidence, candidate.confidence),
                    isText = existing.isText && candidate.isText
                )
            }
        }
        return result
    }

    private fun distanceBetween(first: RectF, second: RectF): Float {
        val horizontal = maxOf(first.left - second.right, second.left - first.right, 0f)
        val vertical = maxOf(first.top - second.bottom, second.top - first.bottom, 0f)
        return maxOf(horizontal, vertical)
    }

    private fun intersectionRatio(first: RectF, second: RectF): Float {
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

    private fun expand(rect: RectF, amount: Float): RectF = RectF(
        rect.left - amount,
        rect.top - amount,
        rect.right + amount,
        rect.bottom + amount
    )

    private fun clamp(rect: RectF): RectF = RectF(
        rect.left.coerceIn(0f, 1f),
        rect.top.coerceIn(0f, 1f),
        rect.right.coerceIn(0f, 1f),
        rect.bottom.coerceIn(0f, 1f)
    )
}
