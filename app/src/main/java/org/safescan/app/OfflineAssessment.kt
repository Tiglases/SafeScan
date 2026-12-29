package org.safescan.app

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.util.Locale
import kotlin.math.sqrt

/** Share of the Random Forest score that counts towards the result. Same value in engine3.py. */
internal const val MODEL_WEIGHT = 0.55

/**
 * Combines both engines. Each one adds risk on top of the other, so neither can hide a warning.
 * The model alone can reach Suspicious (55); higher levels also need a rule warning.
 */
internal fun offlineRiskScore(heuristicScore: Int, maliciousProbability: Double): Int {
    val rules = heuristicScore.coerceIn(0, 100) / 100.0
    val model = MODEL_WEIGHT * maliciousProbability.coerceIn(0.0, 1.0)
    // The tiny addition stops 34.9999999 from being cut to 34 instead of 35.
    return (100.0 * (1.0 - (1.0 - rules) * (1.0 - model)) + 1e-6).toInt()
}

/** Destination behaviour counts for 25% and can only raise the score. */
internal fun scoreWithDestination(urlScore: Int, destinationScore: Int): Int =
    maxOf(urlScore.toDouble(), 0.75 * urlScore + 0.25 * destinationScore).toInt()

internal fun offlineRiskLevelIndex(score: Int): Int = when {
    score >= 70 -> 4
    score >= 60 -> 3
    score >= 35 -> 2
    score >= 15 -> 1
    else -> 0
}

/** True only for the domain itself or its subdomains, so "t.co" does not match "microsoft.com". */
internal fun hostMatchesDomain(authority: String, domain: String): Boolean {
    val host = authority.substringAfterLast('@').substringBefore(':').trimEnd('.')
    return host == domain || host.endsWith(".$domain")
}

private val ModelUrlPrefix = Regex("^https?://(?:www\\.)?", RegexOption.IGNORE_CASE)
private val CountryEnding = Regex("[A-Za-z]{2}")
private val SecondLevelNames = mapOf(
    "com" to "com", "co" to "com", "edu" to "edu", "ac" to "edu", "gov" to "gov",
    "go" to "gov", "org" to "org", "or" to "org", "net" to "net",
)
private val GlobalTwoLetterEndings = setOf(
    "co", "io", "me", "tv", "ly", "ai", "gg", "cc", "to", "gl", "be", "ms", "im", "fm",
)

/** Replaces a country ending with its general form, e.g. "example.com.my" becomes "example.com". */
private fun neutralHost(host: String): String {
    val name = host.substringBefore(':')
    var labels = name.split('.')
    if (labels.size >= 2 && CountryEnding.matches(labels.last())) {
        val second = SecondLevelNames[labels[labels.size - 2].lowercase(Locale.ROOT)]
        if (labels.size >= 3 && second != null) {
            labels = labels.dropLast(2) + second
        } else if (labels.last().lowercase(Locale.ROOT) !in GlobalTwoLetterEndings) {
            labels = labels.dropLast(1) + "com"
        }
    }
    return labels.joinToString(".") + host.substring(name.length)
}

/** Same clean-up as url_normalizer.py, so the model never sees clues that only exist in the dataset. */
internal fun normalizeForModel(url: String, maxLength: Int): String {
    var body = url.trim().replaceFirst(ModelUrlPrefix, "").removeSuffix("...")
    if (body.none { it == '/' || it == '?' || it == '#' }) body += "/"
    body = body.take(maxLength)
    val host = body.takeWhile { it != '/' && it != '?' && it != '#' }
    return "http://" + neutralHost(host) + body.substring(host.length)
}

private val WebUrl = Regex("https?://[^\\s,;\\\"<>]+", RegexOption.IGNORE_CASE)
private val BareDomain = Regex("^[a-z0-9-]+(\\.[a-z0-9-]+)*\\.[a-z]{2,}(:\\d+)?([/?#]\\S*)?$", RegexOption.IGNORE_CASE)

/**
 * Finds the web link in QR text or typed text. Returns null when there is none.
 * [allowBareDomain] also accepts "example.com", because people rarely type "https://".
 */
internal fun extractWebUrl(raw: String, allowBareDomain: Boolean = false): String? {
    val text = raw.trim()
    val found = WebUrl.find(text)?.value?.trimEnd('.', ',', ';', ')', ']', '}')
        ?: if (allowBareDomain && BareDomain.matches(text)) "https://$text" else return null
    val scheme = found.substringBefore("://").lowercase(Locale.ROOT)
    val rest = found.substringAfter("://")
    val host = rest.takeWhile { it != '/' && it != '?' && it != '#' }
    if (host.isBlank()) return null
    return "$scheme://${host.lowercase(Locale.ROOT)}${rest.substring(host.length)}"
}

internal data class Assessment(
    val url: String,
    val score: Int,
    val levelIndex: Int,
    val level: String,
    val modelScore: Double,
    val heuristicScore: Int,
    val heuristicReasons: List<String>,
    val destinationReasons: List<String> = emptyList(),
    val finalUrl: String = url,
)

private val LevelNames = listOf("Safe", "Likely safe", "Suspicious", "Likely dangerous", "Dangerous")

internal class OfflineAssessment(context: Context) {
    private val appContext = context.applicationContext
    private val forest by lazy { OfflineForest(appContext) }

    fun assess(url: String): Assessment {
        val parsed = Uri.parse(url)
        require(parsed.scheme == "http" || parsed.scheme == "https") { "Enter a complete HTTP or HTTPS URL." }
        require(!parsed.host.isNullOrBlank()) { "The URL has no valid host." }

        val heuristic = analyzeHeuristics(url)
        val modelScore = forest.maliciousProbability(url)
        val score = offlineRiskScore(heuristic.first, modelScore)
        return Assessment(
            url, score, offlineRiskLevelIndex(score), LevelNames[offlineRiskLevelIndex(score)],
            modelScore, heuristic.first, heuristic.second,
        )
    }

    /** Loads the model early so the first scan is not slow. */
    fun warmUp() {
        forest
    }

    /** Adds what was found at the destination. A redirect to another site is assessed as well. */
    fun withDestination(result: Assessment, destination: DestinationResult): Assessment {
        if (!destination.available) return result.copy(destinationReasons = destination.reasons)
        val reasons = destination.reasons.toMutableList()
        var urlScore = result.score
        if (!sameSite(Uri.parse(result.url).host.orEmpty(), Uri.parse(destination.finalUrl).host.orEmpty())) {
            val final = assess(destination.finalUrl.substringBefore('?').substringBefore('#'))
            if (final.score > urlScore) {
                urlScore = final.score
                reasons += "The final address has a higher risk score (${final.score}) than the scanned link"
            }
        }
        val score = scoreWithDestination(urlScore, destination.score)
        val levelIndex = offlineRiskLevelIndex(score)
        return result.copy(
            score = score, levelIndex = levelIndex, level = LevelNames[levelIndex],
            destinationReasons = reasons, finalUrl = destination.finalUrl,
        )
    }

    private fun analyzeHeuristics(url: String): Pair<Int, List<String>> {
        val uri = Uri.parse(url)
        val host = (uri.encodedAuthority ?: "").lowercase(Locale.ROOT)
        val path = (uri.encodedPath ?: "").lowercase(Locale.ROOT)
        var score = 0
        val reasons = mutableListOf<String>()

        if (url.length > 200) { score += 30; reasons += "Very long URL" }
        if ('@' in host) { score += 30; reasons += "Address uses @ to disguise the real website" }
        if (Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$").matches(host.substringBefore(':'))) {
            score += 40; reasons += "URL uses an IP address instead of a domain"
        }
        if ("xn--" in host) { score += 20; reasons += "Internationalized or obfuscated domain" }
        if (listOf("bit.ly", "tinyurl.com", "goo.gl", "t.co", "ow.ly", "buff.ly").any { hostMatchesDomain(host, it) }) {
            score += 25; reasons += "Shortened link hides its final destination"
        }
        if (listOf(".xyz", ".top", ".pw", ".club", ".info").any { host.endsWith(it) }) {
            score += 20; reasons += "Uncommon or suspicious web ending"
        }
        val freeHosts = listOf("000webhostapp.com", "heroku.com", "glitch.me", "vercel.app", "github.io", "netlify.app", "pages.dev")
        if (freeHosts.any { hostMatchesDomain(host, it) }) { score += 35; reasons += "Hosted on a platform often abused for phishing" }
        if (listOf("phishing", "malware", "login", "signin", "verify", "confirm", "update", "urgent", "suspended", "locked", "comcast", "paypal").any { it in path || it in host }) {
            score += 15; reasons += "Suspicious keyword in the address"
        }
        if (uri.scheme.equals("http", true)) { score += 10; reasons += "Not a secure connection (HTTP)" }
        if (listOf("/wp-includes/", "/wp-admin/", "/wp-content/uploads/").any { it in path }) {
            score += 30; reasons += "Uses a sensitive WordPress system or upload path"
        }
        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.size >= 5) { score += 10; reasons += "Unusually deep URL path" }
        if (Regex("/[^/?]+\\.php(?:$|\\?)", RegexOption.IGNORE_CASE).containsMatchIn(path)) {
            score += 20; reasons += "Runs a PHP script in the URL path"
        }
        if (Regex("\\.(exe|zip|scr|msi|apk)(?:$|\\?)", RegexOption.IGNORE_CASE).containsMatchIn(path)) {
            score += 30; reasons += "URL points to a potentially risky download"
        }
        if (segments.any { segment -> segment.length >= 12 && segment.count(Char::isDigit) >= 4 && segment.any(Char::isLetter) }) {
            score += 15; reasons += "URL contains a random-looking path segment"
        }
        if (host.count { it == '-' } >= 2 || host.count { it == '.' } >= 4) {
            score += 10; reasons += "Unusual number of dots or dashes in the host"
        }
        if (reasons.isEmpty()) reasons += "No suspicious URL patterns detected"
        return score.coerceAtMost(100) to reasons
    }
}

private class OfflineForest(context: Context) {
    private val vocabulary = HashMap<String, Int>()
    private val idf: FloatArray
    private val trees: List<ForestTree>
    private val ngramMin: Int
    private val ngramMax: Int
    private val modelUrlLength: Int

    init {
        val jsonText = context.assets.open("dataset_model.json")
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val model = JSONObject(jsonText)
        require(model.getInt("format_version") == 2) { "Unsupported model asset version." }
        require(model.getJSONArray("classes").getInt(1) == 1) { "Model class order is unsupported." }
        ngramMin = model.getInt("ngram_min")
        ngramMax = model.getInt("ngram_max")
        modelUrlLength = model.getInt("model_url_length")
        val vocabularyObject = model.getJSONObject("vocabulary")
        val keys = vocabularyObject.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            vocabulary[key] = vocabularyObject.getInt(key)
        }
        val idfJson = model.getJSONArray("idf")
        idf = FloatArray(idfJson.length()) { index -> idfJson.getDouble(index).toFloat() }
        val treeJson = model.getJSONArray("trees")
        trees = List(treeJson.length()) { index -> ForestTree(treeJson.getJSONObject(index)) }
    }

    fun maliciousProbability(rawUrl: String): Double {
        val url = normalizeForModel(rawUrl, modelUrlLength)
        val features = HashMap<Int, Float>()
        val counts = HashMap<Int, Int>()
        val normalized = url.lowercase(Locale.ROOT)
        for (start in normalized.indices) {
            for (size in ngramMin..ngramMax) {
                val end = start + size
                if (end > normalized.length) break
                val feature = vocabulary[normalized.substring(start, end)] ?: continue
                counts[feature] = (counts[feature] ?: 0) + 1
            }
        }
        var squaredNorm = 0.0
        counts.forEach { (index, count) ->
            val value = count * idf[index]
            features[index] = value
            squaredNorm += value * value
        }
        if (squaredNorm > 0.0) {
            val norm = sqrt(squaredNorm).toFloat()
            features.replaceAll { _, value -> value / norm }
        }

        val parsed = Uri.parse(url)
        val host = (parsed.encodedAuthority ?: "").lowercase(Locale.ROOT)
        val path = parsed.encodedPath?.takeIf { it.isNotEmpty() } ?: ""
        val numeric = floatArrayOf(
            url.length.toFloat(),
            host.length.toFloat(),
            path.length.toFloat(),
            host.count { it == '.' }.toFloat(),
            url.count(Char::isDigit).toFloat(),
            if (host.replace(":", "").replace(".", "").isNotEmpty()
                && host.replace(":", "").replace(".", "").all(Char::isDigit)) 1f else 0f,
            if ("xn--" in host) 1f else 0f,
        )
        numeric.forEachIndexed { index, value -> features[idf.size + index] = value }

        return trees.sumOf { it.predict(features) } / trees.size
    }
}

private class ForestTree(json: JSONObject) {
    private val left = json.intArray("left")
    private val right = json.intArray("right")
    private val feature = json.intArray("feature")
    private val threshold = json.doubleArray("threshold")
    private val values: Array<DoubleArray> = json.getJSONArray("value").let { nodes ->
        Array(nodes.length()) { node ->
            val classes = nodes.getJSONArray(node)
            DoubleArray(classes.length()) { index -> classes.getDouble(index) }
        }
    }

    fun predict(features: Map<Int, Float>): Double {
        var node = 0
        while (feature[node] >= 0) {
            val value = features[feature[node]] ?: 0f
            node = if (value.toDouble() <= threshold[node]) left[node] else right[node]
        }
        val counts = values[node]
        val total = counts.sum()
        return if (total == 0.0) 0.0 else counts[1] / total
    }
}

private fun JSONObject.intArray(name: String): IntArray {
    val array = getJSONArray(name)
    return IntArray(array.length()) { index -> array.getInt(index) }
}

private fun JSONObject.floatArray(name: String): FloatArray {
    val array = getJSONArray(name)
    return FloatArray(array.length()) { index -> array.getDouble(index).toFloat() }
}

private fun JSONObject.doubleArray(name: String): DoubleArray {
    val array = getJSONArray(name)
    return DoubleArray(array.length()) { index -> array.getDouble(index) }
}
