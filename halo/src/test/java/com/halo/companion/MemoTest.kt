package com.halo.companion

import com.halo.companion.memo.Category
import com.halo.companion.memo.Fact
import com.halo.companion.memo.FactType
import com.halo.companion.memo.Line
import com.halo.companion.memo.Memo
import com.halo.companion.memo.MemoStore
import com.halo.companion.memo.simpleFacts
import com.halo.companion.memo.understand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MemoTest {
    @Test
    fun theBiggestTextBecomesTheTitleAndAComingDateMakesItAnEvent() {
        val insight = understand(
            listOf(
                Line("example.com/summer", 40),
                Line("Summer Jazz Night", 90),
                Line("An open air concert in the park with food stalls", 40),
                Line("Buy tickets at the gate", 40),
            ),
            listOf(Fact(FactType.DATE, "Friday at 8pm", time = 2_000)),
            now = 1_000,
        )
        assertEquals("Summer Jazz Night", insight.title)
        assertEquals(Category.EVENT, insight.category)
        assertEquals("An open air concert in the park with food stalls", insight.summary)
    }

    @Test
    fun wordsDecideTheCategory() {
        fun category(vararg lines: String) = understand(lines.map { Line(it) }, emptyList(), 0).category
        assertEquals(Category.SHOPPING, category("Running shoes", "R$ 399,90", "Add to cart"))
        assertEquals(Category.TRAVEL, category("Your flight to Lisbon", "Gate 12, boarding 18:20"))
        assertEquals(Category.FOOD, category("Recipe", "Ingredients: flour, eggs"))
        assertEquals(Category.NOTE, category("Remember the blue folder"))
    }

    @Test
    fun linksAndAddressesAreFoundWithoutTheModel() {
        val facts = simpleFacts("Write to ana@example.org or see https://example.com/a?b=1.")
        assertEquals(
            listOf(FactType.EMAIL to "ana@example.org", FactType.LINK to "https://example.com/a?b=1"),
            facts.map { it.type to it.value },
        )
        assertTrue(simpleFacts("Version 2.5 is out. Nothing else").isEmpty())
    }

    @Test
    fun savedItemsCanBeSearchedFilteredAndDeleted() {
        val store = MemoStore(RuntimeEnvironment.getApplication())
        val facts = listOf(Fact(FactType.PHONE, "555 0100"))
        val shoes = store.add(
            Memo(created = 1, text = "Running shoes 50% off", title = "Shoes", summary = "",
                category = Category.SHOPPING, facts = facts),
        )
        store.add(Memo(created = 2, text = "Gate 12", title = "Flight", summary = "", category = Category.TRAVEL))

        assertEquals(listOf("Flight", "Shoes"), store.list().map { it.title })
        assertEquals(listOf("Shoes"), store.list("running 50%").map { it.title })
        assertTrue(store.list("5_").isEmpty())
        assertEquals(listOf("Flight"), store.list(category = Category.TRAVEL).map { it.title })
        assertEquals(facts, store.get(shoes.id)!!.facts)

        store.update(shoes.copy(note = "for Sunday"))
        assertEquals(listOf("Shoes"), store.list("sunday").map { it.title })
        store.delete(shoes)
        assertNull(store.get(shoes.id))
        store.close()
    }
}
