package info.vsecurity.carlauncher

/** Guesses which installed app belongs on a tile. Pure Kotlin so it can be unit tested. */
object TileMatcher {
    data class Candidate(val label: String, val packageName: String, val className: String)

    /**
     * Index of the best match, or null. Earlier keywords win over later ones; for one keyword a
     * package name match wins over an activity name match, which wins over a label match.
     */
    fun best(keywords: List<String>, candidates: List<Candidate>): Int? {
        val fields = listOf<(Candidate) -> String>(
            { it.packageName },
            { it.className },
            { it.label },
        )
        for (keyword in keywords) {
            for (field in fields) {
                val index = candidates.indexOfFirst { normalize(field(it)).contains(keyword) }
                if (index >= 0) return index
            }
        }
        return null
    }

    private fun normalize(text: String) = text.lowercase().filter { it.isLetterOrDigit() }
}
