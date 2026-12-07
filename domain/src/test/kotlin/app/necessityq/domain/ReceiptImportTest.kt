package app.necessityq.domain

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReceiptImportTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val now = LocalDate.of(2026, 11, 29).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()

    private fun line(
        raw: String, name: String = raw, variant: String? = null, amount: Double? = null,
        unit: String? = null, total: Double? = null, category: String = "OTHER",
    ) = ReceiptLine(raw, name, variant, amount, unit, total, category)

    private fun reading(vararg lines: ReceiptLine, date: String? = "2026-11-27", total: Double? = 100.0) =
        ReceiptReading("רמי לוי", date, total, lines.toList())

    @Test fun `a receipt link is found in a pasted link or a shared message`() {
        val link = "https://digi.rami-levy.co.il/VIXfsKABpGmiVYbEOHf7"
        assertEquals(link, ReceiptLinks.find(link))
        assertEquals(link, ReceiptLinks.find("  $link  "))
        assertEquals(link, ReceiptLinks.find("תודה שקנית ברמי לוי! הקבלה הדיגיטלית שלך: $link."))
        assertEquals(link, ReceiptLinks.find("הקבלה ($link) מחכה לך"))
        assertEquals(link, ReceiptLinks.find("קודם https://example.com/x ואז $link"))
        assertEquals("http://digi.rami-levy.co.il/abc", ReceiptLinks.find("http://digi.rami-levy.co.il/abc"))
    }

    @Test fun `other addresses are not receipt links`() {
        for (bad in listOf(
            null, "", "חלב ולחם",
            "https://example.com/x",
            "https://digi.rami-levy.co.il.evil.com/abc",
            "https://digi.rami-levy.co.il@evil.com/abc",
            "https://user:pw@digi.rami-levy.co.il/abc",
            "https://digi.rami-levy.co.il:8443/abc",
            "https://digi.rami-levy.co.il/", // the site itself, not a receipt
            "https://www.rami-levy.co.il/he/shop",
        )) assertNull(bad, ReceiptLinks.find(bad))
    }

    @Test fun `a receipt that shows only its first items is told, a small gap is not`() {
        val ten = (1..10).map { line("מוצר $it", "מוצר $it") }.toTypedArray()
        assertEquals(75, ReceiptImport.unreadItems(ReceiptReading("רמי לוי", "2026-11-27", 100.0, ten.toList(), itemCount = 85)))
        // bags and deposits are counted by the receipt but are not products
        assertEquals(0, ReceiptImport.unreadItems(ReceiptReading("רמי לוי", "2026-11-27", 100.0, ten.toList(), itemCount = 12)))
        assertEquals(0, ReceiptImport.unreadItems(ReceiptReading("רמי לוי", "2026-11-27", 100.0, ten.toList(), itemCount = null)))
        assertEquals(0, ReceiptImport.unreadItems(ReceiptReading("רמי לוי", "2026-11-27", 100.0, ten.toList(), itemCount = 5)))
    }

    @Test fun `product lines become items, discounts bags and totals do not`() {
        val items = ReceiptImport.items(
            reading(
                line("חלב תנובה 3% 1 ליטר", "חלב", "3%", 2.0, "package", 13.8, "DAIRY"),
                line("הנחת מבצע", total = -3.0),
                line("שקית", total = 0.3),
                line("פיקדון בקבוקים", total = 0.3),
                line("סה\"כ לתשלום", total = 97.0),
            ),
        )
        assertEquals(listOf("חלב 3%"), items.map { it.identity.displayName })
        assertEquals(13.8, items.single().price!!, 0.001)
    }

    @Test fun `a line without an amount is one piece, and a weight keeps its unit`() {
        val items = ReceiptImport.items(
            reading(
                line("לחם אחיד", "לחם", category = "BAKERY"),
                line("עגבניות שרי", "עגבניות שרי", amount = 0.532, unit = "kilogram", total = 9.0, category = "PRODUCE"),
            ),
        )
        assertEquals(Quantity.pieces(1), items.first { it.identity.name == "לחם" }.quantity)
        assertEquals(QuantityUnit.KILOGRAM, items.first { it.identity.name.startsWith("עגבניות") }.quantity.unit)
    }

    @Test fun `the same product on two lines is one item with the amounts and prices added`() {
        val items = ReceiptImport.items(
            reading(
                line("חלב 3%", "חלב", "3%", 1.0, "piece", 6.9, "DAIRY"),
                line("חלב תנובה 3%", "חלב", "3%", 2.0, "piece", 13.8, "DAIRY"),
            ),
        )
        val milk = items.single()
        assertEquals(3.0, milk.quantity.amount, 0.001)
        assertEquals(20.7, milk.price!!, 0.001)
    }

    @Test fun `the model's category is used only when the catalogue does not know the item`() {
        val known = ReceiptImport.items(reading(line("חלב", "חלב", category = "FROZEN"))).single()
        val unknown = ReceiptImport.items(reading(line("מוצר מוזר לגמרי", category = "CLEANING"))).single()
        assertEquals(ItemIdentity.fromText("חלב").category, known.identity.category)
        assertEquals(Category.CLEANING, unknown.identity.category)
    }

    @Test fun `the receipt's day is used, but not a future or a very old one`() {
        val day = LocalDate.of(2026, 11, 27).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(day, ReceiptImport.boughtAt("2026-11-27", now, zone))
        assertEquals(now, ReceiptImport.boughtAt("2026-11-29", now, zone)) // today: the moment of scanning
        assertEquals(now, ReceiptImport.boughtAt("2027-03-01", now, zone)) // future: a misread
        assertEquals(now, ReceiptImport.boughtAt("2019-01-01", now, zone)) // too old: a misread year
        assertEquals(now, ReceiptImport.boughtAt(null, now, zone))
        assertEquals(now, ReceiptImport.boughtAt("27/11/2026", now, zone))
    }

    @Test fun `purchases carry the day, the amount and the household size`() {
        val r = reading(line("חלב", "חלב", amount = 2.0, unit = "piece", category = "DAIRY"))
        val p = ReceiptImport.purchases(r, ReceiptImport.items(r), "u1", now, 3.5).single()
        assertEquals("חלב", p.name)
        assertEquals(Quantity.pieces(2), p.quantity)
        assertEquals(ReceiptImport.boughtAt("2026-11-27", now, zone), p.boughtAtMillis)
        assertEquals(3.5, p.householdPeople!!, 0.001)
        assertNull(p.lineId)
        assertTrue(p.id.startsWith(ReceiptImport.PURCHASE_PREFIX))
    }

    @Test fun `the same receipt read twice records once, a different receipt records again`() = runBlocking {
        val repo = InMemoryShoppingRepository()
        val service = ShoppingService(repo, object : Clock { override fun nowMillis() = now }, object : IdGenerator {
            private var n = 0
            override fun newId() = "id${n++}"
        })
        val first = reading(line("חלב", "חלב", category = "DAIRY"), line("לחם", "לחם", category = "BAKERY"))
        // the second reading words a product differently and misses a line; day and total are the same receipt
        val again = reading(line("חלב תנובה", "חלב", category = "DAIRY"))
        val other = reading(line("חלב", "חלב", category = "DAIRY"), date = "2026-11-20", total = 80.0)

        assertEquals(2, service.importReceipt("h", "u1", first, ReceiptImport.items(first)).recorded)
        service.importReceipt("h", "u1", again, ReceiptImport.items(again))
        assertEquals(2, repo.purchases("h").first().size)
        service.importReceipt("h", "u1", other, ReceiptImport.items(other))
        assertEquals(3, repo.purchases("h").first().size)
    }

    private fun service(repo: InMemoryShoppingRepository) = ShoppingService(repo, object : Clock { override fun nowMillis() = now }, object : IdGenerator {
        private var n = 0
        override fun newId() = "id${n++}"
    })

    @Test fun `a receipt checks off the list lines it shows were bought, once, with the price paid`() = runBlocking {
        val repo = InMemoryShoppingRepository()
        val service = service(repo)
        // added before the receipt's day: bought on it; added after it: a new need
        val before = LocalDate.of(2026, 11, 25).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val after = LocalDate.of(2026, 11, 28).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        fun listLine(id: String, text: String, at: Long): ListLine {
            val identity = ItemIdentity.fromText(text)
            return ListLine(id, identity.id, identity.name, identity.variant, identity.category, null, null,
                LineStatus.NEEDED, LineSource.MANUAL, "u1", at, at)
        }
        repo.addLine("h", listLine("l1", "חלב", before))
        repo.addLine("h", listLine("l2", "לחם", after))
        repo.addLine("h", listLine("l3", "עגבניות", before))

        val r = reading(
            line("חלב תנובה", "חלב", amount = 2.0, unit = "package", total = 13.8, category = "DAIRY"),
            line("לחם", "לחם", total = 9.9, category = "BAKERY"),
        )
        val done = service.importReceipt("h", "u1", r, ReceiptImport.items(r))
        assertEquals(ReceiptImported(recorded = 2, checkedOff = 1), done)

        val lines = repo.lines("h").first().associateBy { it.id }
        assertEquals(LineStatus.BOUGHT, lines.getValue("l1").status)
        assertEquals(LineStatus.NEEDED, lines.getValue("l2").status)
        assertEquals(LineStatus.NEEDED, lines.getValue("l3").status)

        // one purchase per product: the checked-off line carries the receipt's purchase, not a second one
        val purchases = repo.purchases("h").first()
        assertEquals(2, purchases.size)
        val milk = purchases.single { it.itemId == ItemIdentity.fromText("חלב").id }
        assertEquals("l1", milk.lineId)
        assertEquals(13.8, milk.paid!!, 1e-9)
        assertEquals("רמי לוי", milk.paidStore)
    }

    @Test fun `the last price paid prices another amount of the same item, not another dimension`() {
        val at = now - 86_400_000L
        val milkId = ItemIdentity.fromText("חלב").id
        val purchases = listOf(
            Purchase("p1", milkId, "חלב", null, Category.DAIRY, Quantity.pieces(2), at - 30 * 86_400_000L, "u", null, paid = 12.0),
            Purchase("p2", milkId, "חלב", null, Category.DAIRY, Quantity.pieces(2), at, "u", null, paid = 13.8, paidStore = "רמי לוי"),
            Purchase("p3", milkId, "חלב", null, Category.DAIRY, Quantity.pieces(1), at + 1, "u", null), // no price: skipped
        )
        val last = PaidPrices.last(purchases, milkId)!!
        assertEquals(13.8, last.paid, 1e-9)
        assertEquals(6.9, last.unitPrice, 1e-9)
        assertEquals("רמי לוי", last.store)

        fun lineOf(q: Quantity?) = ListLine("l", milkId, "חלב", null, Category.DAIRY, q, null, LineStatus.NEEDED, LineSource.MANUAL, "u", 0, 0)
        assertEquals(20.7, PaidPrices.estimate(lineOf(Quantity.pieces(3)), last, now)!!, 1e-9)
        assertEquals(13.8, PaidPrices.estimate(lineOf(null), last, now)!!, 1e-9)
        assertNull(PaidPrices.estimate(lineOf(Quantity(1.0, QuantityUnit.KILOGRAM)), last, now))
        // an old price is not used for an estimate
        assertNull(PaidPrices.estimate(lineOf(Quantity.pieces(3)), last, now + 200 * 86_400_000L))

        // by weight: per kilo
        val tomatoes = PaidPrice(7.5, Quantity(1.5, QuantityUnit.KILOGRAM), null, at)
        assertEquals(5.0, tomatoes.unitPrice, 1e-9)
        val tLine = ListLine("t", "x", "עגבניות", null, Category.PRODUCE, Quantity(500.0, QuantityUnit.GRAM), null, LineStatus.NEEDED, LineSource.MANUAL, "u", 0, 0)
        assertEquals(2.5, PaidPrices.estimate(tLine, tomatoes, now)!!, 1e-9)
    }

    @Test fun `a line no branch prices is estimated from the receipt in the whole-list totals`() {
        val quotes = mapOf(
            "a" to mapOf("l1" to LineQuote(10.0, 10.0)),
            "b" to mapOf("l1" to LineQuote(12.0, 12.0)),
        )
        val without = BasketComparison.byBranch(listOf("l1", "l2"), quotes)
        assertEquals(10.0, without.first().estimatedTotal, 1e-9)
        val with = BasketComparison.byBranch(listOf("l1", "l2"), quotes, paid = mapOf("l2" to 5.0))
        assertEquals(15.0, with.first().estimatedTotal, 1e-9)
        assertEquals(17.0, with.last().estimatedTotal, 1e-9)
    }
}
