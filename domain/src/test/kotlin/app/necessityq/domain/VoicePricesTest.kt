package app.necessityq.domain

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePricesTest {
    private fun product(
        code: String, name: String, price: Double, size: Double? = null, unit: String = "", weighted: Boolean = false,
        measure: String = "", internal: Boolean = false,
    ) = BranchProduct(
        code = code, name = name, brand = "", packageSize = size, unit = unit, weighted = weighted, internalCode = internal,
        price = price, unitPrice = null, since = "2026-12-01", low = price, high = price, measure = measure,
    )

    private fun branch(title: String, vararg products: BranchProduct, promos: BranchPromotions? = null) =
        VoicePriceBranch(title, ProductIndex(title, System.currentTimeMillis(), products.toList()), promos)

    private val milk1 = product("7290000000011", "חלב תנובה 3% 1 ליטר", 6.9, 1.0, "ליטר")
    private val milk2 = product("7290000000028", "חלב טרה 3% בקבוק", 11.5, 2.0, "ליטר")
    private val ramiLevi = branch("רמי לוי תלפיות", milk1, milk2)

    // ---------- reading the question ----------

    @Test
    fun `price questions are read with the product, its kind and its amount`() {
        assertEquals("חלב", VoicePrices.question("כמה עולה חלב?")?.name)
        val q = VoicePrices.question("מה המחיר של 2 ליטר חלב 3%")!!
        assertEquals("חלב", q.name)
        assertEquals("3%", q.variant)
        assertEquals(Quantity(2.0, QuantityUnit.LITER), q.quantity)
        assertEquals("קוטג'", VoicePrices.question("תגיד לי כמה עולה קוטג' בבקשה")?.name)
        assertTrue(VoicePrices.question("איפה הכי זול לקנות ביצים?")!!.where)
        // a brand said is kept: it narrows the products
        val brand = VoicePrices.question("כמה עולה חלב תנובה")!!
        assertEquals("חלב", brand.name)
        assertEquals("תנובה", brand.variant)
    }

    @Test
    fun `a brand said picks that brand's product`() {
        val said = VoicePrices.answer(VoicePrices.question("כמה עולה חלב טרה")!!, listOf(ramiLevi))
        assertTrue(said, said.startsWith("ברמי לוי תלפיות: חלב טרה 3% בקבוק, 2 ליטר"))
    }

    @Test
    fun `counted produce is priced by its usual weight, said as near`() {
        val tomato = product("123", "עגבניה", 0.79, unit = "גרם", weighted = true, measure = "100 גרם", internal = true)
        val said = VoicePrices.answer(VoicePrices.question("כמה עולות 5 עגבניות")!!, listOf(branch("שופרסל", tomato)))
        assertTrue(said, said.contains("ל-5 עגבניות, בערך 650 גרם: בערך 5 שקלים ו-14 אגורות."))
    }

    @Test
    fun `what is no price question is left alone`() {
        assertNull(VoicePrices.question("תוסיף חלב"))
        assertNull(VoicePrices.question("תפתח את המחירים"))
        assertNull(VoicePrices.question("כמה עולה הרשימה?"))
        assertNull(VoicePrices.question("כמה דברים נשארו"))
    }

    @Test
    fun `a bare 'how much is it' means the product talked about before`() {
        assertEquals("חלב", VoicePrices.question("כמה זה עולה?", previous = "חלב")?.name)
        assertNull(VoicePrices.question("כמה זה עולה?"))
    }

    @Test
    fun `a branch named in the question is that branch`() {
        val q = VoicePrices.question("כמה עולה חלב בשופרסל דיל", branchTitles = listOf("רמי לוי תלפיות", "שופרסל דיל"))!!
        assertEquals("חלב", q.name)
        assertEquals("שופרסל דיל", q.at)
    }

    // ---------- the answer ----------

    @Test
    fun `prices are said in words, exact to the agora`() {
        assertEquals("6 שקלים ו-90 אגורות", VoicePrices.shekels(6.9))
        assertEquals("12 שקלים", VoicePrices.shekels(12.0))
        assertEquals("שקל אחד ו-5 אגורות", VoicePrices.shekels(1.05))
        assertEquals("90 אגורות", VoicePrices.shekels(0.9))
    }

    @Test
    fun `the answer names the product with its size and price, cheapest first`() {
        val said = VoicePrices.answer(VoicePrices.Question("חלב", "3%"), listOf(ramiLevi))
        assertTrue(said, said.startsWith("ברמי לוי תלפיות: חלב תנובה 3% 1 ליטר, 6 שקלים ו-90 אגורות."))
        // the other kind, with its size and its price per liter
        assertTrue(said, said.contains("חלב טרה 3% בקבוק, 2 ליטר, 11 שקלים ו-50 אגורות, כלומר 5 שקלים ו-75 אגורות לליטר"))
    }

    @Test
    fun `the household's chosen product is said first`() {
        val said = VoicePrices.answer(VoicePrices.Question("חלב"), listOf(ramiLevi), preferredCode = milk2.code)
        assertTrue(said, said.startsWith("ברמי לוי תלפיות: חלב טרה 3% בקבוק, 2 ליטר"))
    }

    @Test
    fun `an amount is priced in whole packages of the product`() {
        val said = VoicePrices.answer(VoicePrices.Question("חלב", null, Quantity(3.0, QuantityUnit.LITER)), listOf(ramiLevi))
        // no 3 L carton: three of 1 L
        assertTrue(said, said.contains("ל-3 ליטר צריך 3 יחידות של 1 ליטר, ביחד 20 שקלים ו-70 אגורות."))
        // 2 L: the 2 L bottle fits, and its price is the answer
        val two = VoicePrices.answer(VoicePrices.Question("חלב", null, Quantity(2.0, QuantityUnit.LITER)), listOf(ramiLevi))
        assertTrue(two, two.startsWith("ברמי לוי תלפיות: חלב טרה 3% בקבוק, 2 ליטר, 11 שקלים ו-50 אגורות"))
    }

    @Test
    fun `a pack of pieces is said with its count and the price of one`() {
        val eggs = product("7290000000035", "ביצים L מארז 30", 36.0)
        val said = VoicePrices.answer(VoicePrices.Question("ביצים"), listOf(branch("ויקטורי", eggs)))
        assertTrue(said, said.contains("36 שקלים, כלומר שקל אחד ו-20 אגורות ליחידה"))
    }

    @Test
    fun `produce sold by weight is priced per kilo, also when the file prices it per 100 grams`() {
        val tomato = product("123", "עגבניה", 0.79, unit = "גרם", weighted = true, measure = "100 גרם", internal = true)
        val said = VoicePrices.answer(VoicePrices.Question("עגבניות", null, Quantity(2.0, QuantityUnit.KILOGRAM)), listOf(branch("שופרסל", tomato)))
        assertTrue(said, said.contains("עגבניה, במשקל, 7 שקלים ו-90 אגורות לקילו."))
        assertTrue(said, said.contains("2 קילו יעלו 15 שקלים ו-80 אגורות."))
    }

    @Test
    fun `a price by weight whose unit is not known is not turned into a price per kilo`() {
        val cheese = product("456", "גבינה צהובה במשקל", 4.9, weighted = true, measure = "יחידה", internal = true)
        val said = VoicePrices.answer(VoicePrices.Question("גבינה צהובה", null, Quantity(1.0, QuantityUnit.KILOGRAM)), listOf(branch("יוחננוף", cheese)))
        assertTrue(said, said.contains("4 שקלים ו-90 אגורות לפי המחיר שפורסם, בלי שכתוב לאיזו כמות"))
        assertFalse(said, said.contains("יעלו"))
    }

    @Test
    fun `units in a product's name are said as words`() {
        val p = product("1", "שמנת מתוקה 32% 250מ\"ל", 6.5)
        assertEquals("שמנת מתוקה 32% 250 מיליליטר", VoicePrices.spokenName(p))
        // the size is in the name already: not said twice
        assertTrue(VoicePrices.product(p).startsWith("שמנת מתוקה 32% 250 מיליליטר, 6 שקלים ו-50 אגורות"))
    }

    @Test
    fun `the same product at the household's other branches is said by its barcode`() {
        val shufersal = branch("שופרסל דיל", product(milk1.code, "חלב תנובה 3% 1 ל'", 7.4, 1.0, "ליטר"))
        val said = VoicePrices.answer(VoicePrices.Question("חלב"), listOf(ramiLevi, shufersal))
        assertTrue(said, said.contains("באותו מוצר: בשופרסל דיל 7 שקלים ו-40 אגורות."))
    }

    @Test
    fun `where is it cheapest compares the same product across branches`() {
        val shufersal = branch("שופרסל דיל", product(milk1.code, "חלב תנובה 3% 1 ל'", 6.5, 1.0, "ליטר"))
        val said = VoicePrices.answer(VoicePrices.Question("חלב", where = true), listOf(ramiLevi, shufersal))
        assertTrue(said, said.contains("הכי זול בשופרסל דיל: 6 שקלים ו-50 אגורות."))
        assertTrue(said, said.contains("ברמי לוי תלפיות 6 שקלים ו-90 אגורות"))
    }

    @Test
    fun `a running promotion on the product is said`() {
        val promo = Promotion(id = "p", description = "2 ב-12", codes = setOf(milk1.code), minQty = 2.0, discountedPrice = 12.0)
        val b = branch("רמי לוי תלפיות", milk1, promos = BranchPromotions("רמי לוי תלפיות", 0, listOf(promo)))
        val said = VoicePrices.answer(VoicePrices.Question("חלב"), listOf(b), nowLocal = "2026-12-09T10:00:00")
        assertTrue(said, said.contains("יש עליו מבצע: 2 ב-12."))
    }

    @Test
    fun `without a branch or the product, it says so`() {
        assertEquals(VoicePrices.NO_BRANCH, VoicePrices.answer(VoicePrices.Question("חלב"), emptyList()))
        val said = VoicePrices.answer(VoicePrices.Question("אננס"), listOf(ramiLevi))
        assertEquals("לא מצאתי אננס במחירים של רמי לוי תלפיות.", said)
    }

    // ---------- in the conversation ----------

    private class PricedList(private val branches: List<VoicePriceBranch>) : VoiceListOps {
        override fun lines() = emptyList<ListLine>()
        override fun known() = emptyList<ItemIdentity>()
        override suspend fun addText(text: String): String? = null
        override suspend fun addItem(item: ProposedItem) = item.identity.displayName
        override suspend fun bought(line: ListLine) {}
        override suspend fun remove(line: ListLine) {}
        override suspend fun missing(line: ListLine, missing: Boolean) {}
        override suspend fun reopen(line: ListLine) {}
        override suspend fun restore(line: ListLine) {}
        override suspend fun unAdd(itemId: String, before: ListLine?) {}
        override suspend fun priceBranches() = branches
    }

    private class NoBrain : VoiceBrain {
        var asked = 0
        override suspend fun understand(householdId: String, sentence: String, state: VoiceState, history: List<VoiceExchange>, people: Double): VoiceTurn? {
            asked++
            return null
        }
    }

    @Test
    fun `the assistant answers a price question from the price files, without the model`() = runBlocking {
        val brain = NoBrain()
        val talk = VoiceConversation("h", PricedList(listOf(ramiLevi)), brain)
        val reply = talk.respond("אממ כמה עולה חלב 3%?")
        assertTrue(reply.text, reply.text.startsWith("ברמי לוי תלפיות: חלב תנובה 3% 1 ליטר, 6 שקלים ו-90 אגורות."))
        assertEquals(0, brain.asked)
        // "and that one?" asks about the same product
        val again = talk.respond("כמה זה עולה?")
        assertTrue(again.text, again.text.startsWith("ברמי לוי תלפיות: חלב"))
    }

    @Test
    fun `a price the model was asked about is said by the phone, not by the model`() = runBlocking {
        val brain = object : VoiceBrain {
            override suspend fun understand(householdId: String, sentence: String, state: VoiceState, history: List<VoiceExchange>, people: Double) =
                VoiceTurn(listOf(VoiceAction(VoiceAction.Kind.PRICE, InterpretedItem("חלב", "3%", 3.0, "liter", "DAIRY"))), "", false)
        }
        val reply = VoiceConversation("h", PricedList(listOf(ramiLevi)), brain).respond("אני חושב לקנות חלב, תגיד, זה יקר אצלם?")
        assertTrue(reply.text, reply.text.contains("ל-3 ליטר צריך 3 יחידות של 1 ליטר, ביחד 20 שקלים ו-70 אגורות."))
        assertNotNull(reply.text)
    }
}
