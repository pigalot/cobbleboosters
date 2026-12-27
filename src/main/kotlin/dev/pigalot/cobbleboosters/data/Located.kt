package dev.pigalot.cobbleboosters.data

/**
 * Runs [f] for item [index] (0-based) of a list called [what], prefixing an error with `<what> <n>: ` (1-based), so
 * a message says which item it is about and the editor can find the row.
 */
inline fun <T> located(what: String, index: Int, f: () -> T): T = try {
    f()
} catch (e: IllegalArgumentException) {
    throw IllegalArgumentException("$what ${index + 1}: ${e.message}", e)
} catch (e: IllegalStateException) {
    throw IllegalArgumentException("$what ${index + 1}: ${e.message}", e)
} catch (e: UnsupportedOperationException) {
    throw IllegalArgumentException("$what ${index + 1}: ${e.message}", e)
} catch (e: ClassCastException) {
    throw IllegalArgumentException("$what ${index + 1}: ${e.message}", e)
} catch (e: NumberFormatException) {
    throw IllegalArgumentException("$what ${index + 1}: ${e.message}", e)
}
