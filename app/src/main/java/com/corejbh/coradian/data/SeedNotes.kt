package com.corejbh.coradian.data

/**
 * The four notes a new vault starts with.
 *
 * They are not decoration: each one links to the others (and one deliberately
 * links to a note that does not exist yet), so the graph view has a shape on
 * first launch and the backlink panel has something to show. All four can be
 * edited or deleted like any other note, and the vault is never re-seeded once
 * it has been initialised.
 */
object SeedNotes {

    data class Seed(val title: String, val content: String)

    val notes: List<Seed> = listOf(
        Seed(
            title = "Welcome to Coradian",
            content = """
                # Welcome to Coradian

                Coradian is a fully offline Markdown vault. Every note is a plain `.md` file in this app's private storage — no account, no sync, no network permission.

                ## Start here

                - Read [[Cypherpunk Manifesto]] for why local-first tools matter.
                - Follow [[Bitcoin Research]] for the reading trail this vault grew out of.
                - Learn the syntax in [[Markdown Syntax]] before your first long note.

                ## The vault is just files

                Notes live under `vault/` inside the app. Export the whole vault as a ZIP, or share a single note, from the vault screen.

                > Type `[[` in the editor to link another note. A link to a note that does not exist yet can be tapped to create it.

                #welcome #offline #start
            """.trimIndent()
        ),
        Seed(
            title = "Cypherpunk Manifesto",
            content = """
                # Cypherpunk Manifesto

                Privacy is not a feature to be requested. It is the default a tool should ship with.

                ## Three rules this vault follows

                1. **Local first.** The file on this device is the source of truth.
                2. **No server.** There is no account to lose and no service to shut down.
                3. **Plain text.** Markdown outlives every app that reads it.

                ## What that looks like

                Every note here is a file you can copy, diff, and read with `cat`. The graph is built from `[[WikiLinks]]`, not from a cloud index.

                - Link related ideas: [[Bitcoin Research]] is a worked example.
                - File them for filtering: #cypherpunk #privacy #offline

                > "Cypherpunks write code." — Eric Hughes, 1993

                The strongest backup is a ZIP you hold. Open the vault screen and export one.
            """.trimIndent()
        ),
        Seed(
            title = "Bitcoin Research",
            content = """
                # Bitcoin Research

                A reading trail, kept as a thinking tool rather than a price feed.

                ## Core reading

                - Satoshi Nakamoto, *Bitcoin: A Peer-to-Peer Electronic Cash System* (2008)
                - [[Cypherpunk Manifesto]] — the culture the software came from
                - BIP 340 / 341 / 342 — Schnorr signatures and Taproot

                ## Open questions

                - [x] How does compact block relay change bandwidth costs?
                - [ ] What does a post-quantum signature migration cost in block space?
                - [ ] Can assumeUTXO make a fresh node usable sooner?

                Keep the formulas in the note that needs them, and cross-link instead of copying. See [[Markdown Syntax]] for code blocks.

                ```text
                block height  ·  difficulty  ·  mempool
                ```

                Next up: [[Quantum Resistance Reading]] — a note that does not exist yet, so Coradian will offer to create it.

                #bitcoin #research #cryptography
            """.trimIndent()
        ),
        Seed(
            title = "Markdown Syntax",
            content = """
                # Markdown Syntax

                A one-screen reference. Everything below renders in Preview.

                ## Headings

                One to six `#` characters, then a space.

                ## Emphasis

                **bold**, *italic*, ~~strikethrough~~, and `inline code`.

                ## Lists

                - Bullet
                - Nested
                  - Deeper
                1. First
                2. Second

                - [x] Finished task
                - [ ] Open task

                ## Quotes and rules

                > A quote is a left border and a quieter voice.

                ---

                ## Links

                - A wiki link: [[Welcome to Coradian]]
                - A labelled wiki link: [[Cypherpunk Manifesto|the manifesto]]
                - A web link stays in the note: https://example.org

                ## Code

                ```kotlin
                fun greet(name: String) = "hello, " + name
                ```

                ## Tags

                Write #syntax inside a note to file it. Tags are lowercase and filterable from the vault screen.

                #markdown #guide
            """.trimIndent()
        )
    )
}
