package com.corejbh.coradian.ui

/**
 * Where the vault drawer sits, and how a finger moves it.
 *
 * The drawer is one surface that moves instead of a surface that appears, so its
 * position is a single number: `0` when it is open and flush with the left edge,
 * `1` when it is one drawer-width off screen. `translationX` is therefore
 * `-width * progress`.
 *
 * The arithmetic lives here rather than inside the gesture so it can be tested on
 * the JVM. v1.1.4 got the sign wrong: a rightward drag (`amount > 0`) was *added*
 * to the progress, so a closed drawer — already at `1` — was pushed against the
 * `1` clamp and never opened by a swipe.
 */
internal object DrawerMotion {

    /** The drawer is on screen, flush with the left edge. */
    const val OPEN = 0f

    /** The drawer is one width off screen to the left. */
    const val CLOSED = 1f

    /** A progress this close to [CLOSED] leaves nothing of the drawer visible. */
    const val OFF_SCREEN = 0.999f

    /** The starting progress for a drawer that begins open or closed. */
    fun progressFor(open: Boolean): Float = if (open) OPEN else CLOSED

    /**
     * The progress after a horizontal drag of [dragAmountPx].
     *
     * A rightward drag (positive amount) pulls the drawer out, so the progress
     * falls toward [OPEN]; a leftward drag pushes it back toward [CLOSED]. The
     * result stays inside the two ends, so over-dragging cannot wrap around.
     */
    fun afterDrag(from: Float, dragAmountPx: Float, widthPx: Float): Float {
        if (widthPx <= 0f) return from
        return (from - dragAmountPx / widthPx).coerceIn(OPEN, CLOSED)
    }

    /** Past the halfway point a release opens the drawer; before it, closes it. */
    fun opensOnRelease(progress: Float): Boolean = progress < 0.5f

    /** Whether any part of the drawer is still on screen. */
    fun onScreen(progress: Float): Boolean = progress < OFF_SCREEN
}
