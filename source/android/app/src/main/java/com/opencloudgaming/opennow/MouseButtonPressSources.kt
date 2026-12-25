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

/** v0.41 gated hold-ADS fix: full-bitmask edges, only used when kbmfix=on. */
internal object MouseButtonEdges {
    private val maskToGfn = listOf(1 to 1, 4 to 2, 2 to 3, 8 to 4, 16 to 5)
    fun gfnButtonsInMask(mask: Int): Set<Int> =
        maskToGfn.filter { (bit, _) -> mask and bit != 0 }.map { it.second }.toSet()
    fun pressEdges(currentlyPressed: Set<Int>, buttonStateMask: Int, actionButtonMask: Int): Set<Int> {
        val target = gfnButtonsInMask(buttonStateMask) + gfnButtonsInMask(actionButtonMask)
        return (target.ifEmpty { setOf(1) }) - currentlyPressed
    }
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
