package com.corejbh.coradian.ai

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * The Hugging Face model browser, without a client library.
 *
 * Two requests are enough for the shop: one search for GGUF repositories sorted
 * by downloads, and one metadata call per shortlisted repository to learn its
 * files and their sizes. Nothing is sent about the user, the device or the
 * vault — only the search term and the repository name — and the API needs no
 * account for public models.
 */
class HuggingFaceClient(
    private val baseUrl: String = "https://huggingface.co",
    private val timeoutMillis: Int = 15_000
) {

    /** GGUF repositories matching [query], most downloaded first. */
    fun search(query: String = "Q4_K_M", limit: Int = 24): List<ModelCandidate> {
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val body = get("$baseUrl/api/models?search=$encoded&filter=gguf&sort=downloads&direction=-1&limit=$limit")
        val array = JSONArray(body)
        val out = ArrayList<ModelCandidate>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id", "")
            if (id.isBlank()) continue
            val tags = item.optJSONArray("tags").toStringList()
            val gated = item.opt("gated") != null && item.opt("gated") != false
            out += ModelCandidate(
                repoId = id,
                fileName = "",
                sizeBytes = 0,
                downloads = item.optLong("downloads", 0),
                lastModified = parseTime(item.optString("lastModified", "")),
                languages = ModelCatalog.languagesOf(tags, item.optString("pipeline_tag", "")),
                tags = tags,
                gated = gated
            )
        }
        return out
    }

    /** Every `.gguf` sibling of [repoId], with sizes. */
    fun repoFiles(repoId: String): List<ModelCandidate> {
        val encoded = repoId.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8") }
        val body = get("$baseUrl/api/models/$encoded?blobs=true")
        val objectValue = JSONObject(body)
        val repo = ModelCandidate(
            repoId = objectValue.optString("id", repoId),
            fileName = "",
            sizeBytes = 0,
            downloads = objectValue.optLong("downloads", 0),
            lastModified = parseTime(objectValue.optString("lastModified", "")),
            languages = ModelCatalog.languagesOf(objectValue.optJSONArray("tags").toStringList()),
            tags = objectValue.optJSONArray("tags").toStringList(),
            gated = objectValue.opt("gated") != null && objectValue.opt("gated") != false
        )
        val siblings = objectValue.optJSONArray("siblings") ?: return emptyList()
        val out = ArrayList<ModelCandidate>()
        for (index in 0 until siblings.length()) {
            val sibling = siblings.optJSONObject(index) ?: continue
            val name = sibling.optString("rfilename", "")
            if (name.isBlank()) continue
            val candidate = ModelCatalog.candidateFromFile(repo, name, sibling.optLong("size", 0)) ?: continue
            out += candidate
        }
        return out
    }

    /**
     * The shop list: the curated models first, then live search results with
     * their Q4_K_M file resolved, ranked for [deviceRamBytes].
     */
    fun shoppingList(deviceRamBytes: Long): List<RankedModel> {
        val candidates = LinkedHashMap<String, ModelCandidate>()
        ModelCatalog.curated().forEach { candidates[it.repoId] = it }

        val searchResults = runCatching { search() }.getOrDefault(emptyList())
        searchResults.asSequence()
            .filter { !it.gated }
            .filter { it.repoId !in candidates }
            .take(MAX_REPOS)
            .forEach { repo ->
                val files = runCatching { repoFiles(repo.repoId) }.getOrDefault(emptyList())
                val picked = ModelCatalog.pickQuantFile(files) ?: return@forEach
                candidates[repo.repoId] = picked
            }

        return ModelRanker.rank(candidates.values.toList(), deviceRamBytes)
    }

    private fun get(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMillis
            readTimeout = timeoutMillis
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val stream = connection.inputStream
            return stream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val MAX_REPOS = 10
        private const val USER_AGENT = "Coradian/1.1 (on-device model browser)"

        fun parseTime(value: String): Long = try {
            Instant.parse(value).epochSecond
        } catch (_: Exception) {
            0L
        }

        private fun JSONArray?.toStringList(): List<String> {
            if (this == null) return emptyList()
            val out = ArrayList<String>(length())
            for (index in 0 until length()) {
                val value = optString(index, "")
                if (value.isNotBlank()) out += value
            }
            return out
        }
    }
}
