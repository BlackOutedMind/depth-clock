package com.halo.companion.memo

/** A line of text on a screenshot, with how tall its letters are. */
data class Line(val text: String, val height: Int = 0)

enum class FactType { DATE, ADDRESS, PHONE, LINK, EMAIL }

/** Something in the text that can be acted on. [time] is set for dates. */
data class Fact(val type: FactType, val value: String, val time: Long = 0)

enum class Category(val label: String) {
    EVENT("Events"),
    SHOPPING("Shopping"),
    TRAVEL("Travel"),
    FOOD("Food"),
    LINK("Links"),
    NOTE("Notes"),
}

data class Insight(val title: String, val summary: String, val category: Category, val facts: List<Fact>)

/**
 * Sorts and titles captured text with plain rules. It does not understand the content the way a
 * language model would: the title is the biggest text and the summary is the longest passages.
 */
fun understand(lines: List<Line>, facts: List<Fact>, now: Long): Insight {
    val readable = lines.map { it.copy(text = it.text.trim()) }
        .filter { line -> line.text.count { it.isLetter() } >= 3 }
    val title = readable
        .filter { it.text.length in 4..80 && !looksLikeAddressBar(it.text) }
        .maxByOrNull { it.height }?.text
        ?: readable.firstOrNull()?.text?.take(80)
        ?: "Picture"
    val summary = readable
        .filter { it.text != title && it.text.length >= 25 }
        .sortedByDescending { it.text.length }
        .take(3)
        .sortedBy { readable.indexOf(it) }
        .joinToString("\n") { it.text }

    val text = lines.joinToString("\n") { it.text }.lowercase()
    fun mentions(vararg words: String) =
        words.count { Regex("(?<![\\p{L}])${Regex.escape(it)}(?![\\p{L}])").containsMatchIn(text) }
    val scores = mapOf(
        Category.TRAVEL to mentions("flight", "boarding", "gate", "check-in", "hotel", "reservation", "departure", "arrival", "voo", "embarque"),
        Category.SHOPPING to mentions("add to cart", "buy now", "checkout", "price", "shipping", "order", "discount", "comprar", "carrinho", "frete") +
            if (Regex("(r\\$|[$€£₹])\\s?\\d").containsMatchIn(text)) 1 else 0,
        Category.FOOD to mentions("recipe", "ingredients", "restaurant", "menu", "tbsp", "receita", "ingredientes"),
        Category.EVENT to mentions("invite", "invitation", "rsvp", "event", "meeting", "concert", "tickets", "appointment", "webinar", "reunião", "evento", "ingresso"),
    )
    val best = scores.maxByOrNull { it.value }!!
    val upcoming = facts.any { it.type == FactType.DATE && it.time > now }
    val category = when {
        best.value >= 2 -> best.key
        upcoming -> Category.EVENT
        best.value == 1 -> best.key
        facts.any { it.type == FactType.LINK } -> Category.LINK
        else -> Category.NOTE
    }
    return Insight(title, summary, category, facts.distinctBy { it.type to it.value.lowercase() })
}

private fun looksLikeAddressBar(text: String) =
    ' ' !in text && ('/' in text || Regex("\\.[a-z]{2,}$").containsMatchIn(text.lowercase()))

private val LINK = Regex("""\b(?:https?://|www\.)[^\s<>"]+|\b[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|org|net|io|app|dev|br|uk|in)(?:/[^\s<>"]*)?(?![\w.])""", RegexOption.IGNORE_CASE)
private val EMAIL = Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")

/** Links and e-mail addresses, found without the language model so they work before it arrives. */
fun simpleFacts(text: String): List<Fact> {
    val emails = EMAIL.findAll(text).map { Fact(FactType.EMAIL, it.value) }.toList()
    val rest = EMAIL.replace(text, " ")
    return emails + LINK.findAll(rest).map { Fact(FactType.LINK, it.value.trimEnd('.', ',', ')')) }
}
