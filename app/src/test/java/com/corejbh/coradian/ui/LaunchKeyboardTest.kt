package com.corejbh.coradian.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * The window's soft-input policy at launch.
 *
 * v1.1.11 declared `adjustResize` alone, which leaves the soft-input state
 * UNSPECIFIED: the window then inherits whatever the IME was doing when the app
 * came to the front, and because the home screen's input pill is a text field
 * that keeps its focus, opening the app put the keyboard on screen before the
 * splash had finished. These tests pin both halves of the fix — the window flag
 * and the launch-time drop in [CoradianApp] — and pin that nothing on the
 * launch path asks for focus, which is the other way a keyboard can arrive
 * uninvited.
 *
 * The manifest is read as XML, not grepped, so a typo in the attribute name
 * (`android:softInputMode`) fails here instead of on a phone.
 */
class LaunchKeyboardTest {

    private val androidNs = "http://schemas.android.com/apk/res/android"

    /** A file or directory of the checkout, found from wherever Gradle runs the test. */
    private fun projectFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("not found: $relative (from ${System.getProperty("user.dir")})")
    }

    private fun mainActivity(): Element {
        val manifest = projectFile("app/src/main/AndroidManifest.xml")
        val factory = DocumentBuilderFactory.newInstance()
        // Namespace-aware, so `android:name` is read as an attribute of the
        // Android namespace rather than as a plain lookup that returns "".
        factory.isNamespaceAware = true
        val document = factory.newDocumentBuilder().parse(manifest)
        val activities = document.getElementsByTagName("activity")
        for (i in 0 until activities.length) {
            val activity = activities.item(i) as Element
            if (activity.getAttributeNS(androidNs, "name") == ".MainActivity") return activity
        }
        throw AssertionError("no .MainActivity in ${manifest.path}")
    }

    private fun softInputMode(): List<String> {
        val value = mainActivity().getAttributeNS(androidNs, "windowSoftInputMode")
        assertTrue("MainActivity declares no windowSoftInputMode", value.isNotBlank())
        return value.split("|").map { it.trim() }.filter { it.isNotEmpty() }
    }

    @Test
    fun `the launch window keeps the keyboard down when it comes to the front`() {
        assertTrue(
            "stateAlwaysHidden is what stops the window restoring the IME on launch; got ${softInputMode()}",
            softInputMode().contains("stateAlwaysHidden")
        )
    }

    @Test
    fun `the window still resizes for the keyboard the user asked for`() {
        // The flag that was already there must survive: the input pill pads
        // itself with imePadding, which needs adjustResize to be told the height.
        assertTrue(softInputMode().contains("adjustResize"))
    }

    @Test
    fun `the manifest never asks for a visible keyboard`() {
        val mode = softInputMode()
        assertFalse(mode.contains("stateVisible"))
        assertFalse(mode.contains("stateAlwaysVisible"))
    }

    @Test
    fun `the attribute is a soft-input mode the platform reads`() {
        // `android:softInputMode` is silently ignored; only this name exists.
        assertNotNull(mainActivity().getAttributeNodeNS(androidNs, "windowSoftInputMode"))
    }

    @Test
    fun `the launch path drops the keyboard instead of asking for it`() {
        val app = projectFile("app/src/main/java/com/corejbh/coradian/ui/CoradianApp.kt").readText()
        val home = projectFile("app/src/main/java/com/corejbh/coradian/ui/HomeScreen.kt").readText()
        assertTrue("CoradianApp no longer holds the launch-time IME drop", app.contains("keyboard?.hide()"))
        assertFalse("the home screen asks for focus; that is what opens the keyboard", home.contains("requestFocus"))
        assertFalse("the launch path asks for focus", app.contains("requestFocus"))
    }

    @Test
    fun `the only focus request left is the name dialog's`() {
        // TextPromptDialog focuses its field on purpose, 140 ms after it opens,
        // because the user just asked to type a title. Nothing else should.
        val sources = projectFile("app/src/main/java/com/corejbh/coradian").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("requestFocus") }
            .map { it.name }
            .toList()
        assertEquals(listOf("Dialogs.kt"), sources)
    }
}
