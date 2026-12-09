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
 *
 * v1.1.6 makes a release eager: the drawer flips once it has been moved a fifth
 * of its width in either direction, or on a flick, so one hand does not have to
 * drag a 292 dp panel across the screen to open it.
 */
internal object DrawerMotion {

    /** The drawer is on screen, flush with the left edge. */
    const val OPEN = 0f

    /** The drawer is one width off screen to the left. */
    const val CLOSED = 1f

    /** A progress this close to [CLOSED] leaves nothing of the drawer visible. */
    const val OFF_SCREEN = 0.999f

    /**
     * How much of the width a release has to cover before the drawer flips.
     *
     * 0.22 of 292 dp is about 64 dp: a short, unhurried swipe with a thumb, not
     * a drag across the glass. The same share applies in both directions, so
     * opening and closing feel alike.
     */
    const val SETTLE_SHARE = 0.22f

    /**
     * A flick at or past this speed, measured in drawer widths per second,
     * decides the end by itself. At 0.9 a 292 dp drawer needs roughly 260 dp/s,
     * which is an ordinary flick rather than a throw.
     */
    const val FLICK_WIDTHS_PER_SECOND = 0.9f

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

    /**
     * Whether a drawer released at [progress] should end open.
     *
     * [fromOpen] is where the gesture started — an open drawer and a closed one
     * are asked different questions, because the distance each must travel to
     * flip is measured from its own end. Without a flick, the drawer flips once
     * [SETTLE_SHARE] of its width has been covered; a flick in either direction
     * wins over the distance, so a quick push closes a drawer that has barely
     * moved and a quick pull opens one that has barely come out.
     *
     * [flingVelocityPx] is the finger's horizontal speed in pixels per second
     * (positive is rightward, toward [OPEN]); [widthPx] turns it into widths.
     */
    fun opensOnRelease(
        progress: Float,
        fromOpen: Boolean,
        flingVelocityPx: Float = 0f,
        widthPx: Float = 1f
    ): Boolean {
        val flick = if (widthPx > 0f) flingVelocityPx / widthPx else 0f
        if (flick >= FLICK_WIDTHS_PER_SECOND) return true
        if (flick <= -FLICK_WIDTHS_PER_SECOND) return false
        return if (fromOpen) progress <= SETTLE_SHARE else progress < CLOSED - SETTLE_SHARE
    }

    /** Whether any part of the drawer is still on screen. */
    fun onScreen(progress: Float): Boolean = progress < OFF_SCREEN
}
