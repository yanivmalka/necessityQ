package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandTest {
    private fun line(id: String, text: String, status: LineStatus = LineStatus.NEEDED): ListLine {
        val identity = ItemIdentity.fromText(text)
        return ListLine(
            id = id, itemId = identity.id, name = identity.name, variant = identity.variant, category = identity.category,
            quantity = null, note = null, status = status, source = LineSource.MANUAL, addedBy = "u",
            addedAtMillis = 0, updatedAtMillis = 0,
        )
    }

    @Test
    fun `add reads several items and amounts`() {
        assertEquals(VoiceCommand.Add(listOf("חלב", "שני לחמים")), VoiceCommands.parse("תוסיף חלב ושני לחמים"))
        assertEquals(VoiceCommand.Add(listOf("חלב", "3 ביצים")), VoiceCommands.parse("תוסיף את החלב ו3 ביצים לרשימה"))
        assertEquals(VoiceCommand.Add(listOf("קוטג'", "עגבניות")), VoiceCommands.parse("אני צריך קוטג', עגבניות"))
        assertEquals(VoiceCommand.Add(listOf("חלב", "לחם")), VoiceCommands.parse("בבקשה תוסיף לי חלב ועוד לחם"))
    }

    @Test
    fun `no verb is a typed entry`() {
        assertEquals(VoiceCommand.Add(listOf("2 קוטג' 5%")), VoiceCommands.parse("2 קוטג' 5%"))
    }

    @Test
    fun `a letter vav inside a name is not a split`() {
        assertEquals(VoiceCommand.Add(listOf("סוכר וניל")), VoiceCommands.parse("תוסיף סוכר וניל"))
    }

    @Test
    fun `other commands`() {
        assertEquals(VoiceCommand.Bought(listOf("חלב", "לחם")), VoiceCommands.parse("קניתי חלב ולחם"))
        assertEquals(VoiceCommand.Remove(listOf("בננות")), VoiceCommands.parse("תמחק את בננות מהרשימה"))
        assertEquals(VoiceCommand.Missing(listOf("חלב")), VoiceCommands.parse("נגמר חלב"))
        assertEquals(VoiceCommand.Bought(listOf("חלב")), VoiceCommands.parse("סמן חלב כנקנה"))
    }

    @Test
    fun `nothing said is nothing understood`() {
        assertNull(VoiceCommands.parse(""))
        assertNull(VoiceCommands.parse("  ... "))
        assertNull(VoiceCommands.parse("תוסיף"))
    }

    @Test
    fun `resolve finds the lines meant`() {
        val lines = listOf(line("1", "חלב"), line("2", "לחם"), line("3", "קוטג'"))
        val r = VoiceCommands.resolve(listOf("חלב", "2 לחם", "שוקולד"), lines)
        assertEquals(listOf("1", "2"), r.lines.map { it.id })
        assertEquals(listOf("שוקולד"), r.notFound)
    }

    @Test
    fun `questions and short commands`() {
        assertEquals(VoiceCommand.ReadList, VoiceCommands.parse("מה ברשימה?"))
        assertEquals(VoiceCommand.ReadList, VoiceCommands.parse("בבקשה מה צריך לקנות"))
        assertEquals(VoiceCommand.Has(listOf("חלב")), VoiceCommands.parse("יש חלב ברשימה?"))
        assertEquals(VoiceCommand.Undo, VoiceCommands.parse("תבטל"))
        assertEquals(VoiceCommand.End, VoiceCommands.parse("זהו, תודה"))
        assertEquals(VoiceCommand.Yes, VoiceCommands.parse("כן בבקשה"))
        assertEquals(VoiceCommand.No, VoiceCommands.parse("לא צריך"))
        assertEquals(VoiceCommand.Help, VoiceCommands.parse("מה אפשר להגיד?"))
    }

    @Test
    fun `a question the list cannot answer is left to the assistant`() {
        assertNull(VoiceCommands.parse("מה להכין לארוחת ערב?"))
        assertNull(VoiceCommands.parse("כמה עולה חלב"))
        assertNull(VoiceCommands.parse("יש לי חלב בבית"))
    }

    @Test
    fun `the sentence before counts`() {
        val bought = VoiceCommands.parse("קניתי חלב")
        assertEquals(VoiceCommand.Bought(listOf("לחם")), VoiceCommands.parse("וגם לחם", bought))
        assertEquals(VoiceCommand.Bought(listOf("עגבניות")), VoiceCommands.parse("ועגבניות", bought))
        val added = VoiceCommands.parse("תוסיף ביצים")
        assertEquals(VoiceCommand.Remove(listOf("ביצים")), VoiceCommands.parse("תמחק את זה", added))
        // without a sentence before, the same words are an add
        assertEquals(VoiceCommand.Add(listOf("לחם")), VoiceCommands.parse("וגם לחם"))
    }

    @Test
    fun `acting in the app`() {
        assertEquals(VoiceCommand.SetQuantity("חלב", "3 ליטר"), VoiceCommands.parse("תשנה את החלב ל-3 ליטר"))
        assertEquals(VoiceCommand.SetQuantity("ביצים", "שתיים"), VoiceCommands.parse("תעדכן ביצים לשתיים"))
        assertEquals(VoiceCommand.Favorite(listOf("קוטג'")), VoiceCommands.parse("תסמן קוטג' כמועדף"))
        assertEquals(VoiceCommand.AddRecipe("שקשוקה"), VoiceCommands.parse("תוסיף את המתכון של שקשוקה"))
        assertEquals(VoiceCommand.StartShopping, VoiceCommands.parse("יוצאים לקנות"))
        assertEquals(VoiceCommand.FinishShopping, VoiceCommands.parse("סיימתי לקנות"))
        assertEquals(VoiceCommand.ClearBought, VoiceCommands.parse("תנקה את מה שנקנה"))
        assertEquals(VoiceCommand.ClearList, VoiceCommands.parse("תמחק את כל הרשימה"))
        assertEquals(VoiceCommand.WeekList, VoiceCommands.parse("תבנה רשימה לשבוע"))
        assertEquals(VoiceCommand.Open(VoiceScreen.PRICES), VoiceCommands.parse("תפתח את המחירים"))
        assertEquals(VoiceCommand.Open(VoiceScreen.SETTINGS), VoiceCommands.parse("לך להגדרות"))
        assertEquals(VoiceCommand.Open(VoiceScreen.MESSAGES), VoiceCommands.parse("תפתח את הצ'אט פוד"))
    }

    @Test
    fun `a correction keeps only what was said last`() {
        assertEquals("תוסיף לחם", VoiceCommands.lastSaid("תוסיף חלב, לא רגע, בעצם לחם"))
        assertEquals("קניתי קוטג'", VoiceCommands.lastSaid("קניתי גבינה, סליחה, התכוונתי קוטג'"))
        assertEquals("תמחק את הבננות", VoiceCommands.lastSaid("תוסיף בננות, בעצם תמחק את הבננות"))
        assertEquals("תוסיף חלב ולחם", VoiceCommands.lastSaid("תוסיף חלב ולחם"))
        // nothing after the correction: the sentence as it was
        assertEquals("תוסיף חלב, בעצם", VoiceCommands.lastSaid("תוסיף חלב, בעצם"))
        assertEquals(VoiceCommand.Add(listOf("לחם")), VoiceCommands.parse(VoiceCommands.lastSaid("תוסיף חלב, לא רגע, בעצם לחם")))
    }

    @Test
    fun `thinking aloud is not a product`() {
        assertEquals(VoiceCommand.Add(listOf("חלב")), VoiceCommands.parse("אממ תוסיף חלב"))
        assertEquals(VoiceCommand.Add(listOf("חלב")), VoiceCommands.parse("תוסיף אה חלב"))
    }

    @Test
    fun `free talk is told from a short command`() {
        for (s in listOf(
            "תוסיף חלב", "קניתי לחם ועגבניות", "מה ברשימה?", "זהו", "כן", "תבטל", "תבנה רשימה לשבוע", "נגמר החלב",
            "תפתח את המחירים", "2 קוטג' 5%",
        )) assertEquals(s, false, VoiceCommands.isTalk(s))
        for (s in listOf(
            "אממ תוסיף חלב", "תוסיף חלב, לא רגע, בעצם לחם", "קניתי הכול חוץ מהביצים", "תוסיף פסטה כי באים אורחים מחר",
            "קניתי חלב ותוסיף לחם", "תוסיף חלב לא לחם", "אתמול קנינו חלב והוא היה חמוץ אז אולי ניקח אחר",
        )) assertEquals(s, true, VoiceCommands.isTalk(s))
    }

    @Test
    fun `a question about one section of the supermarket`() {
        assertEquals(VoiceCommand.ReadSection(Category.PRODUCE), VoiceCommands.parse("מה נשאר בירקות?"))
        assertEquals(VoiceCommand.ReadSection(Category.DAIRY), VoiceCommands.parse("מה צריך מהמקרר"))
        assertEquals(VoiceCommand.ReadSection(Category.PRODUCE), VoiceCommands.parse("מה נשאר במחלקת הירקות"))
        assertEquals(VoiceCommand.ReadSection(Category.DAIRY), VoiceCommands.parse("מה יש במוצרי חלב"))
        assertEquals(VoiceCommand.ReadSection(Category.FROZEN), VoiceCommands.parse("מה צריך בקפואים?"))
        // not a section: a dish, the house
        assertTrue(VoiceCommands.parse("מה צריך לשקשוקה?") !is VoiceCommand.ReadSection)
        assertTrue(VoiceCommands.parse("מה יש בבית") !is VoiceCommand.ReadSection)
        assertEquals(VoiceCommand.ReadList, VoiceCommands.parse("מה צריך לקנות"))
    }

    @Test
    fun `as usual, and the regulars`() {
        assertEquals("חלב", VoiceCommands.usualOf("חלב כרגיל"))
        assertEquals("קוטג", VoiceCommands.usualOf("את הרגיל של הקוטג'")?.removePrefix("ה"))
        assertEquals("ביצים", VoiceCommands.usualOf("ביצים כמו תמיד"))
        assertNull(VoiceCommands.usualOf("חלב 3%"))
        assertEquals(false, VoiceCommands.isTalk("תוסיף חלב כרגיל"))
        assertEquals(false, VoiceCommands.isTalk("תוסיף ביצים כמו תמיד"))
        assertEquals(VoiceCommand.WeekList, VoiceCommands.parse("תוסיף את הקבועים"))
        assertEquals(VoiceCommand.WeekList, VoiceCommands.parse("מה שאנחנו קונים כל שבוע"))
        assertEquals(false, VoiceCommands.isTalk("תוסיף את מה שאנחנו קונים כל שבוע"))
    }

    @Test
    fun `everyday ways of asking to add`() {
        for (said in listOf("תביא חלב", "תקנה חלב", "קח חלב", "אנחנו צריכים חלב", "אל תשכח חלב", "לא לשכוח חלב"))
            assertEquals(said, VoiceCommand.Add(listOf("חלב")), VoiceCommands.parse(said))
        // the second verb is part of the asking, not of the product
        assertEquals(VoiceCommand.Add(listOf("חלב", "לחם")), VoiceCommands.parse("צריך לקנות חלב ולחם"))
    }

    @Test
    fun `there is no is missing, but only for a product`() {
        assertEquals(VoiceCommand.Missing(listOf("חלב")), VoiceCommands.parse("אין חלב"))
        assertEquals(VoiceCommand.Missing(listOf("חלב")), VoiceCommands.parse("אין לנו חלב בבית"))
        assertNull(VoiceCommands.parse("אין לי מושג"))
        assertEquals(VoiceCommand.No, VoiceCommands.parse("אין צורך"))
    }

    @Test
    fun `products said one after another without a word between them`() {
        assertEquals(VoiceCommand.Add(listOf("חלב", "לחם", "ביצים")), VoiceCommands.parse("תוסיף חלב לחם ביצים"))
        assertEquals(VoiceCommand.Add(listOf("שמן זית", "מלח", "פלפל שחור")), VoiceCommands.parse("שמן זית מלח פלפל שחור"))
        assertEquals(VoiceCommand.Add(listOf("ביצים", "גבינה לבנה")), VoiceCommands.parse("ביצים גבינה לבנה"))
        // one product, whose second word describes it or is no product at all
        for (one in listOf("גבינה צהובה", "קמח לבן", "לחם מלא", "חלב סויה", "פלפל אדום", "סוכר וניל"))
            assertEquals(one, VoiceCommand.Add(listOf(one)), VoiceCommands.parse("תוסיף $one"))
        // kinds of a product, and a word that is no product describing the one before it
        assertEquals(
            VoiceCommand.Add(listOf("שוקולד מריר", "שוקולד חלב", "עגבניות", "ביצים", "לחם")),
            VoiceCommands.parse("שוקולד מריר שוקולד חלב עגבניות ביצים לחם"),
        )
        assertEquals(
            VoiceCommand.Add(listOf("שוקולד מריר", "עגבניות", "לחם", "שוקולד חלב")),
            VoiceCommands.parse("שוקולד מריר עגבניות לחם שוקולד חלב"),
        )
        assertEquals(VoiceCommand.Add(listOf("חלב סויה", "לחם")), VoiceCommands.parse("חלב סויה לחם"))
        // an amount keeps the words together: the quick-add reading takes them
        assertEquals(VoiceCommand.Add(listOf("חלב 3% לחם")), VoiceCommands.parse("חלב 3% לחם"))
        // the article and a comma, mixed
        assertEquals(VoiceCommand.Remove(listOf("חלב", "לחם", "ביצים")), VoiceCommands.parse("תמחק את החלב, הלחם והביצים"))
    }

    @Test
    fun `endings, yes and no, said in more ways`() {
        for (said in listOf("זהו להיום", "אפשר לסגור", "תסגור", "לא תודה זהו", "יופי תודה", "זהו בינתיים"))
            assertEquals(said, VoiceCommand.End, VoiceCommands.parse(said))
        for (said in listOf("כן בטח", "כן תוסיף את זה", "בהחלט", "אחלה"))
            assertEquals(said, VoiceCommand.Yes, VoiceCommands.parse(said))
        for (said in listOf("שכח מזה", "לא משנה", "עזוב את זה", "אל תמחק"))
            assertEquals(said, VoiceCommand.No, VoiceCommands.parse(said))
    }

    @Test
    fun `how many are left, a section, a screen and an amount`() {
        assertEquals(VoiceCommand.Count, VoiceCommands.parse("כמה נשאר לקנות?"))
        assertEquals(VoiceCommand.Count, VoiceCommands.parse("כמה פריטים יש ברשימה"))
        assertEquals(VoiceCommand.ReadList, VoiceCommands.parse("מה עוד נשאר?"))
        assertEquals(VoiceCommand.ReadSection(Category.PRODUCE), VoiceCommands.parse("מה אני צריך מהירקות?"))
        assertEquals(VoiceCommand.Open(VoiceScreen.LIST), VoiceCommands.parse("תחזור לרשימה"))
        assertEquals(VoiceCommand.SetQuantity("חלב", "3"), VoiceCommands.parse("תגדיל את החלב ל-3"))
    }

    @Test
    fun `how the assistant speaks`() {
        assertEquals(VoiceCommand.Voice(VoiceChange.SLOWER), VoiceCommands.parse("תדבר יותר לאט"))
        assertEquals(VoiceCommand.Voice(VoiceChange.SLOWER), VoiceCommands.parse("לאט בבקשה"))
        assertEquals(VoiceCommand.Voice(VoiceChange.FASTER), VoiceCommands.parse("תדברי מהר יותר"))
        assertEquals(VoiceCommand.Voice(VoiceChange.QUIET), VoiceCommands.parse("תשתוק"))
        assertEquals(VoiceCommand.Voice(VoiceChange.QUIET), VoiceCommands.parse("תענה רק בכתב"))
        assertEquals(VoiceCommand.Voice(VoiceChange.ALOUD), VoiceCommands.parse("תחזור לדבר"))
    }

    @Test
    fun `the pace said in other words, not a product to remove`() {
        for (s in listOf("תוריד קצב", "להוריד קצב", "תוריד את הקצב", "תאט את הקצב", "קצב איטי יותר", "אתה מדבר מהר מדי", "תוריד מהירות", "פחות מהר בדיבור"))
            assertEquals(s, VoiceCommand.Voice(VoiceChange.SLOWER), VoiceCommands.parse(s))
        for (s in listOf("תעלה קצב", "להעלות את הקצב", "תגביר את המהירות", "את מדברת לאט מדי", "תאיץ את הקצב"))
            assertEquals(s, VoiceCommand.Voice(VoiceChange.FASTER), VoiceCommands.parse(s))
        // no word about speaking: a product, and the list read
        assertTrue(VoiceCommands.parse("תביא מהר חלב") is VoiceCommand.Add)
        assertEquals(VoiceCommand.ReadList, VoiceCommands.parse("תקריא את הרשימה"))
    }

    @Test
    fun `a product made of the produce named after it is one product`() {
        for (one in listOf("קמח תפוחי אדמה", "מיץ תפוזים", "ריבת תותים", "חמאת בוטנים", "קמח שקדים"))
            assertEquals(one, VoiceCommand.Add(listOf(one)), VoiceCommands.parse("תוסיף $one"))
        assertEquals(VoiceCommand.Add(listOf("קמח תפוחי אדמה", "ביצים")), VoiceCommands.parse("קמח תפוחי אדמה ביצים"))
        // a list of baking products is still cut apart
        assertEquals(VoiceCommand.Add(listOf("קמח", "סוכר", "ביצים")), VoiceCommands.parse("תוסיף קמח סוכר ביצים"))
    }

    @Test
    fun `also between products parts them`() {
        assertEquals(
            VoiceCommand.Add(listOf("חלב", "שני לחמים", "ביצים", "עגבניות")),
            VoiceCommands.parse("אני צריך חלב ושני לחמים וגם ביצים ועגבניות"),
        )
    }
}
