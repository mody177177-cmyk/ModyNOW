package com.opencloudgaming.opennow

/** Sends a mouse button edge only when the first source presses or the last source releases it. */
internal class MouseButtonPressSources {
    private val sourcesByButton = mutableMapOf<Int, MutableSet<String>>()

    fun update(button: Int, sourceId: String, pressed: Boolean, sendEdge: (Boolean) -> Boolean): Boolean {
        val sources = sourcesByButton[button]
        val wasPressed = sources?.isNotEmpty() == true
        if (pressed == (sourceId in sources.orEmpty())) return true

        val isPressed = if (pressed) true else sources.orEmpty().size > 1
        val sent = wasPressed == isPressed || sendEdge(isPressed)
        // A failed DOWN can be retried. A failed UP still ends this local hold so a later press
        // cannot be swallowed after an input-channel interruption.
        if (!sent && pressed) return false

        if (pressed) sourcesByButton.getOrPut(button) { mutableSetOf() }.add(sourceId)
        else {
            sources?.remove(sourceId)
            if (sources?.isEmpty() == true) sourcesByButton.remove(button)
        }
        return sent
    }

    fun clear() = sourcesByButton.clear()
}

/**
 * Full-bitmask mouse button edges. ACTION_UP for the left button while the right button is
 * still held carries buttonState=SECONDARY; picking a single "primary" button from that state
 * released the right button and cancelled hold-ADS. Diff pressed vs buttonState instead:
 * only buttons actually released get an UP, held buttons stay held.
 * Masks are Android MotionEvent BUTTON_* values; results are GFN button numbers.
 */
internal object MouseButtonEdges {
    // Android: PRIMARY=1, SECONDARY=2, TERTIARY=4, BACK=8, FORWARD=16
    private val maskToGfn = listOf(1 to 1, 4 to 2, 2 to 3, 8 to 4, 16 to 5)

    fun gfnButtonsInMask(mask: Int): Set<Int> =
        maskToGfn.filter { (bit, _) -> mask and bit != 0 }.map { it.second }.toSet()

    /** Buttons to press on ACTION_DOWN: everything in buttonState not already held. */
    fun pressEdges(currentlyPressed: Set<Int>, buttonStateMask: Int, actionButtonMask: Int): Set<Int> {
        val target = gfnButtonsInMask(buttonStateMask) + gfnButtonsInMask(actionButtonMask)
        return (target.ifEmpty { setOf(1) }) - currentlyPressed
    }

    /** Buttons to release on ACTION_UP: held buttons no longer in buttonState. */
    fun releaseEdges(currentlyPressed: Set<Int>, buttonStateMask: Int, actionButtonMask: Int): Set<Int> {
        val stillHeld = gfnButtonsInMask(buttonStateMask)
        val action = gfnButtonsInMask(actionButtonMask)
        return when {
            action.isNotEmpty() -> currentlyPressed intersect action
            stillHeld.isNotEmpty() -> currentlyPressed - stillHeld
            else -> currentlyPressed.ifEmpty { setOf(1) }
        }
    }
}
