package com.openmate.feature.session

import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier

class RemeasurementHolder : RemeasurementModifier {
    var remeasurement: Remeasurement? = null
        private set

    override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
        this.remeasurement = remeasurement
    }

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = System.identityHashCode(this)
}

object SessionScrollStabilizer {
    fun adjustScrollOffset(
        lastFirstVisibleKey: Any?,
        lastFirstVisibleSize: Int,
        firstVisibleKey: Any?,
        firstVisibleSize: Int,
        scrollOffset: Int,
    ): Int? {
        if (firstVisibleKey == null || firstVisibleKey != lastFirstVisibleKey) return null
        if (lastFirstVisibleSize <= 0 || firstVisibleSize <= 0) return null
        if (firstVisibleSize == lastFirstVisibleSize || scrollOffset <= 0) return null
        val adjusted = (scrollOffset + (firstVisibleSize - lastFirstVisibleSize))
            .coerceIn(0, firstVisibleSize)
        return adjusted.takeIf { it != scrollOffset }
    }
}
