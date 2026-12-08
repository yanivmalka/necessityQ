package app.necessityq.domain

/**
 * Standard names for supermarket products. The price files name a product as the chain typed it, which is often not
 * what people call it: "גב' לבנה 5%", "גב.רכה 9%", "נ.טואלט", "רדיד אלומיניום". Every product gets the standard
 * names it answers to ([standard]), and abbreviated words in its name are kept as prefixes ([abbreviations]), so a
 * search for "גבינה לבנה" finds them. Standard names only add matches: what the name itself says still counts.
 */
object ProductNames {
    /**
     * A standard name and the ways the files write it. Each alias is in [spaced] form (no quotes, punctuation as
     * spaces) and is matched as whole words of the product's name ("רסק עגב" finds "רסק עגב. 22%", never "רסק
     * עגבניות" — that one is the standard name itself).
     */
    private class Standard(val name: String, aliases: List<String>) {
        val aliases: List<String> = (listOf(name) + aliases).map(::spaced).distinct()
    }

    private val table: List<Standard> = listOf(
        // dairy
        Standard("גבינה לבנה", listOf("גב לבנה", "ג לבנה", "גבינה לב", "גבינת לבנה", "גבינה רכה לבנה", "גב רכה", "ג רכה")),
        Standard("גבינה צהובה", listOf("גב צהובה", "ג צהובה", "גבינה צהוב", "גבינה קשה", "גב קשה", "גאודה", "אמנטל", "צדר")),
        Standard("גבינת שמנת", listOf("גב שמנת", "ג שמנת", "גבינה שמנת", "פילדלפיה")),
        Standard("גבינה מלוחה", listOf("גב מלוחה", "ג מלוחה", "בולגרית", "פטה", "צפתית")),
        Standard("גבינה מגורדת", listOf("גב מגורדת", "ג מגורדת", "גבינה מגוררת", "פרמזן")),
        Standard("שמנת מתוקה", listOf("שמנת להקצפה", "שמנת מתוק", "שמ מתוקה", "שמנת מתוקה")),
        Standard("שמנת חמוצה", listOf("שמנת חמ", "שמ חמוצה")),
        Standard("שוקו", listOf("משקה חלב בטעם שוקולד", "חלב שוקו")),
        // pantry
        Standard("רסק עגבניות", listOf("רסק עגב", "רסק עג")),
        Standard("טונה", listOf("טונא")),
        Standard("קטשופ", listOf("קטשאפ", "קאטשופ")),
        Standard("מיונז", listOf("מיונית", "מיונזה")),
        Standard("קפה נמס", listOf("נס קפה", "נסקפה", "קפה מגורען", "קפה נמס")),
        Standard("קפה שחור", listOf("קפה טורקי", "קפה טחון")),
        Standard("סודה לשתייה", listOf("סודה לשתיה", "ביקרבונט")),
        Standard("אבקת אפייה", listOf("אבקת אפיה", "אבקה לאפיה", "אבקה לאפייה")),
        // home
        Standard("נייר טואלט", listOf("נ טואלט", "נייר טואלט", "נייר טואלאט")),
        Standard("מגבות נייר", listOf("מגבת נייר", "נייר מגבת", "נייר סופג", "מגבות מטבח")),
        Standard("נייר כסף", listOf("נייר אלומיניום", "רדיד אלומיניום", "נייר אלומניום")),
        Standard("ניילון נצמד", listOf("ניילון נצמד", "יריעה נצמדת")),
        Standard("שקיות אשפה", listOf("שקית אשפה", "שקי אשפה", "שקיות זבל", "שקי זבל")),
        Standard("סבון כלים", listOf("נוזל כלים", "נוזל לכלים", "נוזל לניקוי כלים")),
        Standard("אבקת כביסה", listOf("אבקה לכביסה", "ג'ל כביסה", "נוזל כביסה", "ג'ל לכביסה")),
        Standard("מרכך כביסה", listOf("מרכך כביסה", "מרכך לכביסה")),
        Standard("חיתולים", listOf("טיטולים", "חיתול")),
    )

    /** Words a product name abbreviates: "גב'", "גב." and "נ." are a cut word, not a word of their own. */
    private val cut = Regex("""(\p{L}{2,})['.׳](?=\s|\p{L}|\d|$)""")

    /** [HebrewText.matchKey] with punctuation as spaces ("גב.לבנה" → "גב לבנה"). */
    fun spaced(text: String): String =
        HebrewText.matchKey(text.replace('.', ' ').replace(',', ' ').replace('/', ' ').replace('(', ' ').replace(')', ' '))

    /** The standard names [name] answers to ("גב' לבנה 5%" → "גבינה לבנה"). */
    fun standard(name: String): List<String> {
        val key = " " + spaced(name) + " "
        return table.filter { s -> s.aliases.any { key.contains(" $it ") } }.map { it.name }
    }

    /**
     * [name] starts with one of [standard]'s aliases: the product is that thing ("גב' לבנה 5%"), not something that
     * only mentions it ("פסטה ברוטב גב' לבנה").
     */
    fun startsAs(name: String, standard: String): Boolean {
        val key = spaced(name) + " "
        val wanted = HebrewText.matchKey(standard)
        return table.any { s -> HebrewText.matchKey(s.name) == wanted && s.aliases.any { key.startsWith("$it ") } }
    }

    /** Cut words of [name], without their mark ("גב' לבנה" → "גב"). Two letters at least. */
    fun abbreviations(name: String): List<String> =
        cut.findAll(HebrewText.clean(name)).map { HebrewText.matchKey(it.groupValues[1]) }.distinct().toList()

    /** A typed word fits a cut word when it continues it ("גבינה" ← "גב'"). */
    fun fitsAbbreviation(word: String, abbreviations: List<String>): Boolean =
        abbreviations.any { word.length > it.length && word.startsWith(it) }

    /**
     * What a product is searched by: its name and brand, its standard names, and its name with punctuation as spaces
     * (so "גב.לבנה" contains "לבנה" as a word).
     */
    fun searchKey(name: String, brand: String): String =
        (listOf(HebrewText.matchKey("$name $brand"), spaced(name)) + standard(name).map(HebrewText::matchKey)).joinToString(" ")

    /** Every word of [query] is in [key], or continues one of the product's cut words. */
    fun matches(key: String, abbreviations: List<String>, words: List<String>): Boolean =
        words.all { key.contains(it) || fitsAbbreviation(it, abbreviations) }
}
