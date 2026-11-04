package com.moneytracker.app

data class Parsed(
    val amount: Double,
    val isDebit: Boolean,
    val merchant: String,
    val category: String,
    val balance: Double?,
    val upi: String? = null,
    val ref: String? = null
)

/**
 * Reads a bank / UPI SMS and pulls out amount, debit-or-credit, merchant, UPI id,
 * transaction reference and balance.
 */
object SmsParser {

    val CATEGORIES = listOf(
        "Food", "Groceries", "Travel", "Bills", "Shopping", "Health",
        "Entertainment", "Education", "Rent", "Friends", "Transfer", "Other", "Income"
    )

    private val rules: List<Pair<String, List<String>>> = listOf(
        "Food" to listOf(
            "zomato", "swiggy", "restaurant", "hotel", "cafe", "bakery", "biryani", "pizza",
            "burger", "coffee", "food", "dominos", "kfc", "mcdonald", "sweets", "mess", "canteen"
        ),
        "Groceries" to listOf(
            "bigbasket", "dmart", "supermarket", "grocery", "groceries", "zepto", "blinkit",
            "instamart", "provision", "vegetable", "fruit", "milk", "kirana", "ration"
        ),
        "Travel" to listOf(
            "uber", "olacabs", "ola cabs", "rapido", "irctc", "redbus", "petrol", "fuel", "bpcl",
            "hpcl", "iocl", "indianoil", "fastag", "taxi", "railway", "tnstc", "abhibus", "makemytrip",
            "confirmtkt", "ixigo", "goibibo", "cleartrip", "yatra", "indigo", "ticket", "train"
        ),
        "Bills" to listOf(
            "jio", "airtel", "vodafone", "bsnl", "recharge", "electricity", "tneb", "tangedco",
            "broadband", "dth", "tatasky", "postpaid", "insurance", "premium", "bill", "emi", "loan"
        ),
        "Shopping" to listOf(
            "amazon", "flipkart", "myntra", "meesho", "ajio", "nykaa", "shop", "store", "mall",
            "retail", "lifestyle", "decathlon", "textile", "fashion"
        ),
        "Health" to listOf(
            "pharmacy", "medical", "medplus", "apollo", "hospital", "clinic", "netmeds",
            "pharmeasy", "1mg", "doctor", "diagnostic"
        ),
        "Entertainment" to listOf(
            "netflix", "spotify", "hotstar", "primevideo", "prime video", "bookmyshow", "pvr",
            "inox", "youtube", "sonyliv", "zee5"
        ),
        "Education" to listOf("school", "college", "tuition", "udemy", "coursera", "exam"),
        "Rent" to listOf("rent")
    )

    private val balanceRe = Regex("""(?i)\b(?:avl\.?\s*bal(?:ance)?|avbl\.?\s*bal(?:ance)?|available\s*bal(?:ance)?|clear\s*bal(?:ance)?|closing\s*bal(?:ance)?|bal(?:ance)?)\s*(?:is|:|-|=)?\s*(?:\b(?:rs|inr)\.?|₹)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")

    private val amountAfterKeywordRe = Regex("""(?i)(?:debited|credited|debit|credit|spent|paid|received|withdrawn|sent|transferred)\D{0,25}?(?:\b(?:rs|inr)\.?|₹)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")

    private val amountWithCurrencyRe = Regex("""(?i)(?:\b(?:rs|inr)\.?|₹)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")

    private val amountPlainRe = Regex("""(?i)(?:debited|credited)\s*(?:for|by|with|of)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")

    private val debitWordRe = Regex("""(?i)\b(?:debited|debit|spent|paid|withdrawn|withdrawal|purchase|purchased|sent|transferred)\b""")

    private val creditWordRe = Regex("""(?i)\b(?:credited|credit|received|deposited|refund|refunded)\b""")

    private val skipRe = Regex("""(?i)\botp\b|one[- ]?time password|will be debited|to be debited|collect request|has requested|requested money|due on|due date|payment due|pre-?approved|failed|declined|unsuccessful|insufficient""")

    private val bankishRe = Regex("""(?i)a/c|\bac\b|account|\bupi\b|bank|card|\bavl\b|\bavbl\b|\bbal\b|wallet|neft|imps|rtgs|atm""")

    private val vpaRe = Regex("""(?i)\b([a-z0-9][a-z0-9._\-]+@[a-z][a-z0-9]+)\b""")

    // UPI ids that are just a mobile number are almost always a person
    private val phoneIdRe = Regex("""^[6-9][0-9]{9}@""")

    // "UPI Ref No.630818475543" and similar
    private val refRe = Regex("""(?i)ref(?:erence)?\.?\s*(?:no\.?|number)?\s*[:.\-]?\s*([0-9]{9,14})""")
    private val refAltRe = Regex("""(?i)(?:rrn|utr|txn\s*id)\D{0,5}([0-9]{9,14})""")

    private val upiNarrationRe = Regex("""(?i)\bupi/(?:p2[ma]/)?\d{6,}/([A-Za-z0-9 &'_\-]{2,30})""")

    private val toRe = Regex("""(?i)\b(?:to|at|towards)\s+(?:vpa\s+)?([A-Za-z0-9][A-Za-z0-9 &'_\-]{1,34}?)(?=\s+(?:on|ref|refno|rrn|utr|upi|via|using|from|avl|bal|dated|txn|for|if|not|a/c|ac)\b|\s+-|[.,;()]|\s*\z)""")

    private val fromRe = Regex("""(?i)\bfrom\s+(?:vpa\s+)?([A-Za-z0-9][A-Za-z0-9 &'_\-]{1,34}?)(?=\s+(?:on|ref|refno|rrn|utr|upi|via|using|to|avl|bal|dated|txn|for|if|not|a/c|ac)\b|\s+-|[.,;()]|\s*\z)""")

    private val rejectNameRe = Regex("""(?i)^(?:rs|inr|ac|account|your|the|you|block|report|check|know|get|call|avoid|dispute|me|us)\b""")

    /** Returns null when the text is not a money-movement bank message. */
    fun parse(raw: String): Parsed? {
        val text = raw.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (text.length < 15) return null
        if (skipRe.containsMatchIn(text)) return null
        if (!bankishRe.containsMatchIn(text)) return null

        // 1. balance (taken out first so it is not mistaken for the amount)
        var balance: Double? = null
        var body = text
        val bm = balanceRe.find(text)
        if (bm != null) {
            balance = toNum(bm.groupValues[1])
            body = text.removeRange(bm.range.first, bm.range.last + 1)
        }

        // 2. amount
        val amount = firstNum(amountAfterKeywordRe, body)
            ?: firstNum(amountWithCurrencyRe, body)
            ?: firstNum(amountPlainRe, body)
            ?: return null
        if (amount <= 0.0) return null

        // 3. debit or credit: whichever word appears first
        val d = debitWordRe.find(body)?.range?.first
        val c = creditWordRe.find(body)?.range?.first
        val isDebit = when {
            d == null && c == null -> return null
            d == null -> false
            c == null -> true
            else -> d < c
        }

        // 4. merchant / person, UPI id, reference number
        val hasUpi = Regex("(?i)\\bupi\\b").containsMatchIn(body)
        val upi = vpaRe.find(body)?.groupValues?.get(1)
        val merchant = findMerchant(body, isDebit)
            ?: if (hasUpi) (if (isDebit) "UPI payment" else "UPI received")
            else (if (isDebit) "Bank debit" else "Bank credit")

        val ref = refRe.find(body)?.groupValues?.get(1)
            ?: refAltRe.find(body)?.groupValues?.get(1)

        val category = if (isDebit && upi != null && phoneIdRe.containsMatchIn(upi)) {
            "Friends"
        } else {
            categorize(merchant, body, isDebit)
        }

        return Parsed(amount, isDebit, merchant, category, balance, upi, ref)
    }

    /** Uses only the payee name (not the whole SMS), so words like "Current" do not confuse it. */
    fun categorize(merchant: String, body: String, isDebit: Boolean): String {
        if (!isDebit) return "Income"
        val s = merchant.lowercase()
        for ((cat, words) in rules) {
            if (words.any { s.contains(it) }) return cat
        }
        return "Other"
    }

    private fun toNum(s: String): Double? = s.replace(",", "").toDoubleOrNull()

    private fun firstNum(re: Regex, s: String): Double? {
        val m = re.find(s) ?: return null
        return toNum(m.groupValues[1])
    }

    private fun findMerchant(body: String, isDebit: Boolean): String? {
        val vpa = vpaRe.find(body)
        if (vpa != null) return vpa.groupValues[1]

        val narr = upiNarrationRe.find(body)
        if (narr != null) {
            val n = cleanName(narr.groupValues[1])
            if (n != null) return n
        }

        val re = if (isDebit) toRe else fromRe
        for (m in re.findAll(body)) {
            val v = cleanName(m.groupValues[1])
            if (v != null) return v
        }
        return null
    }

    private fun cleanName(s: String): String? {
        var t = s.trim().replace(Regex("\\s+"), " ").trim('-', ' ', '.')
        if (t.length < 2) return null
        if (t.none { it.isLetter() }) return null
        if (rejectNameRe.containsMatchIn(t)) return null
        if (t == t.uppercase()) {
            t = t.lowercase().split(" ").joinToString(" ") { w -> w.replaceFirstChar { ch -> ch.uppercase() } }
        }
        return t.take(30)
    }
}
