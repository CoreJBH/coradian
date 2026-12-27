package com.corejbh.coradian.ai

import android.annotation.SuppressLint
import android.content.Context
import com.corejbh.coradian.data.SettingsStore
import com.corejbh.coradian.data.TidyShelf
import com.corejbh.coradian.data.VaultRepository
import com.corejbh.coradian.data.VaultTidy
import java.io.File

/**
 * The one engine and the one shelf of suggestions this process has.
 *
 * The screens and the work done while charging ([TidyJob]) run in the same process. With an
 * engine each, both could hold a model of more than a gigabyte at the same time; with one,
 * [ModelSlot] sees to it that they take turns.
 */
class Workshop private constructor(app: Context) {

    val settings = SettingsStore(app)
    val vault = VaultRepository(app)
    val models = ModelStore(app)
    val engine = AiEngine(app, vault, settings, models)

    /** The app is on the screen. Its model is then not for the job to take away. */
    @Volatile
    var onScreen = false

    // Outside the vault, so neither is ever exported or shown as a note.
    val shelf = TidyShelf(File(app.filesDir, "tidy/ideas.json"))
    val tidy: VaultTidy = vault.tidying(File(app.filesDir, "tidy/undo.json"))

    companion object {
        @SuppressLint("StaticFieldLeak") // the application's context, which lives as long as the process
        @Volatile
        private var instance: Workshop? = null

        fun of(context: Context): Workshop = instance ?: synchronized(this) {
            instance ?: Workshop(context.applicationContext).also { instance = it }
        }
    }
}
