package dev.pigalot.cobbleboosters.data

/**
 * Runs [f] for item [index] (0-based) of a list called [what], prefixing an error with `<what> <n>: ` (1-based), so
 * a message says which item it is about and the editor can find the row.
 */
inline fun <T> located(what: String, index: Int, f: () -> T): T = try {
    f()
} catch (e: RuntimeException) {
    // Any parse failure (bad id, wrong JSON type, missing value); checked exceptions such as a skip pass through.
    throw IllegalArgumentException("$what ${index + 1}: ${e.message}", e)
}

/** [message] without positions (`slot 3: `), so moving rows doesn't make an old error look new. */
fun withoutPositions(message: String): String = POSITION.replace(message, "")

private val POSITION = Regex("\\b(slot|effect|entry) \\d+: ")
