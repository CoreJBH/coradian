package com.corejbh.coradian.ui

import com.corejbh.coradian.data.Note

/**
 * What the app does with a note that was just created.
 *
 * Creating a note happens on a background dispatcher and the editor is opened by
 * a callback, so the two have an order to keep: the vault snapshot must already
 * contain the note when the "note" route is shown. v1.1.3 called the callback
 * while the refresh was still running, the route resolved to no note, and the
 * screen fell back to the home screen — a new note opened as nothing at all.
 * [routeFor] and [resolve] are the two halves of that rule, kept out of the
 * composable so the behaviour can be tested without a device.
 */
object NoteOpening {

    /** The route a creation should leave the app on, or null when nothing was created. */
    fun routeFor(created: Note?): String? = if (created == null) null else ROUTE_NOTE

    /**
     * The note the note route is showing, or null while the vault does not hold
     * it. Null for a deleted note is what sends the screen back home.
     */
    fun resolve(notes: List<Note>, path: String?): Note? =
        path?.let { wanted -> notes.firstOrNull { it.path == wanted } }

    const val ROUTE_NOTE = "note"
    const val ROUTE_HOME = "home"
}
