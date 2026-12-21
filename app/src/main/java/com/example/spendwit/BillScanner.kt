package com.example.spendwit

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max

data class ScannedBillData(
    val name: String? = null,
    val amountText: String? = null,
    val category: String? = null,
    val dateMillis: Long? = null,
    val note: String? = null,
    val rawText: String = ""
) {
    val hasAnyField: Boolean
        get() = !name.isNullOrBlank() ||
            !amountText.isNullOrBlank() ||
            !category.isNullOrBlank() ||
            dateMillis != null ||
            !note.isNullOrBlank()
}

object BillScanner {

    suspend fun scanFromUri(context: Context, uri: Uri): Result<ScannedBillData> {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val image = InputImage.fromFilePath(context, uri)
            val visionText = recognizer.process(image).await()
            val reconstructed = reconstructReceiptLines(visionText)
            Result.success(BillParser.parse(reconstructed))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { recognizer.close() }
        }
    }

    // Rebuilds horizontal receipt rows using bounding boxes so two-column totals stay on one line
    internal fun reconstructReceiptLines(visionText: Text): String {
        val allLines = visionText.textBlocks.flatMap { it.lines }
        if (allLines.isEmpty()) return visionText.text

        val linesWithBoxes = allLines.filter { it.boundingBox != null }
        if (linesWithBoxes.size != allLines.size) return visionText.text

        val sorted = linesWithBoxes.sortedBy { it.boundingBox!!.centerY() }
        val rows = mutableListOf<MutableList<Text.Line>>()
        val rowCenterY = mutableListOf<Float>()
        val rowAvgHeight = mutableListOf<Float>()

        for (line in sorted) {
            val box = line.boundingBox!!
            val cy = box.centerY().toFloat()
            val h = max(1, box.height()).toFloat()

            var placed = false
            for (idx in rows.indices.reversed()) {
                val tolerance = max(10f, max(rowAvgHeight[idx], h) * 0.55f)
                if (abs(cy - rowCenterY[idx]) <= tolerance) {
                    rows[idx].add(line)
                    val count = rows[idx].size
                    rowCenterY[idx] = (rowCenterY[idx] * (count - 1) + cy) / count
                    rowAvgHeight[idx] = (rowAvgHeight[idx] * (count - 1) + h) / count
                    placed = true
                    break
                }
            }
            if (!placed) {
                rows.add(mutableListOf(line))
                rowCenterY.add(cy)
                rowAvgHeight.add(h)
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.boundingBox!!.left }.joinToString("  ") { it.text.trim() }
        }
    }
}

object BillParser {

    private val amountRegex = Regex(
        """(?<![/\-:\d.])(?:(?:₹|INR|Rs\.?|\$|€|£)\s*)?(\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?|\d{1,9}(?:\.\d{1,2})?)(?![/\-:\d%])""",
        RegexOption.IGNORE_CASE
    )

    private val dateYmdRegex = Regex("""\b(\d{4})[/\-.](\d{1,2})[/\-.](\d{1,2})\b""")
    private val dateDmyRegex = Regex("""\b(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{2,4})\b""")
    private val dateDMonYRegex = Regex(
        """\b(\d{1,2})[\s/\-,]+(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*[\s/\-,]+(\d{2,4})\b""",
        RegexOption.IGNORE_CASE
    )
    private val dateMonDYRegex = Regex(
        """\b(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*[\s.]+(\d{1,2})[,\s]+(\d{2,4})\b""",
        RegexOption.IGNORE_CASE
    )

    private val invoiceNumberRegex = Regex(
        """\b(?:inv(?:oice)?|bill|receipt|order|txn|ref)(?:\s*(?:no|num|#|\.|id))?[:\s#-]+([A-Z0-9][A-Z0-9\-/]{2,24})\b""",
        RegexOption.IGNORE_CASE
    )

    private val ignoreAmountLineKeywords = listOf(
        "gstin", "tin", "fssai", "hsn", "sac", "pin", "zip",
        "phone", "ph:", "ph ", "tel", "mob", "mobile",
        "invoice no", "inv no", "bill no", "order id", "order no", "receipt no",
        "txn", "utr", "rrn", "auth", "card", "a/c", "account", "ifsc", "bar code", "barcode"
    )

    private val strongTotalKeywords = listOf(
        "grand total", "net total", "net payable", "net amount", "net amt",
        "amount payable", "total payable", "payable amount", "bill amount",
        "invoice total", "total amount", "total amt", "amount paid", "you paid",
        "to pay", "balance due", "final total", "total due"
    )

    private val subtotalOrTaxKeywords = listOf(
        "subtotal", "sub total", "sub-total", "item total", "taxable",
        "cgst", "sgst", "igst", "utgst", "vat", "tax", "gst", "discount",
        "savings", "you saved", "mrp", "round off", "rounding", "service charge", "tip"
    )

    private val genericHeaderSkip = setOf(
        "tax invoice", "retail invoice", "invoice", "cash memo", "bill of supply",
        "receipt", "bill", "welcome", "thank you", "thanks for visiting",
        "customer copy", "merchant copy", "original", "duplicate", "gst invoice",
        "order summary", "payment receipt", "e-receipt"
    )

    private val nonMerchantLineKeywords = listOf(
        "gstin", "gst no", "fssai", "cin:", "pan:", "tin:", "tel:", "ph:", "phone",
        "mobile", "mob:", "email", "www.", "http", "bill no", "inv no", "invoice no",
        "order no", "order id", "receipt no", "date", "time", "table", "cashier",
        "server", "qty", "rate", "amount", "total", "subtotal", "cgst", "sgst",
        "igst", "description", "particulars", "item name", "sr.no", "s.no"
    )

    private val addressWordsRegex = Regex(
        """\b(road|rd|street|st|lane|ln|avenue|ave|floor|flr|plot|sector|block|near|opp|opposite|nagar|colony|market|bazar|bazaar|chowk|complex|plaza|tower|mall|india|bengaluru|bangalore|mumbai|delhi|chennai|hyderabad|pune|kolkata|ahmedabad|jaipur|kochi)\b""",
        RegexOption.IGNORE_CASE
    )

    private val sixDigitPinRegex = Regex("""\b\d{6}\b""")

    private val categoryRules: List<Pair<String, List<String>>> = listOf(
        "Food" to listOf(
            "restaurant", "cafe", "coffee", "tea", "bakery", "bakers", "pizza", "burger",
            "biryani", "dining", "kitchen", "foods", "food", "grocery", "groceries",
            "supermarket", "supermart", "hypermarket", "mart", "kirana", "provisions",
            "dairy", "sweets", "zomato", "swiggy", "blinkit", "zepto", "instamart",
            "bigbasket", "dmart", "reliance fresh", "starbucks", "dominos", "kfc",
            "mcdonald", "subway", "haldiram", "barbeque"
        ),
        "Transport" to listOf(
            "uber", "ola", "rapido", "metro", "irctc", "railway", "fuel", "petrol",
            "diesel", "hpcl", "bpcl", "iocl", "indian oil", "bharat petroleum", "shell",
            "parking", "toll", "fastag", "cab", "taxi", "auto", "bus"
        ),
        "Health" to listOf(
            "pharmacy", "medical", "chemist", "clinic", "hospital", "doctor", "lab",
            "diagnostic", "diagnostics", "pathology", "dental", "apollo", "medplus",
            "1mg", "pharmeasy", "netmeds", "wellness", "healthcare"
        ),
        "Bills & Fees" to listOf(
            "electricity", "electric", "power", "water bill", "piped gas", "broadband",
            "wifi", "internet", "recharge", "airtel", "jio", "vodafone", "bsnl",
            "postpaid", "prepaid", "dth", "utility", "municipal", "billdesk", "bescom",
            "mahavitaran", "tata power", "adani electricity"
        ),
        "Shopping" to listOf(
            "amazon", "flipkart", "myntra", "ajio", "apparel", "fashion", "clothing",
            "garments", "footwear", "shoes", "electronics", "croma", "reliance digital",
            "vijay sales", "ikea", "decathlon", "westside", "zudio", "trends", "lifestyle"
        ),
        "Travel" to listOf(
            "flight", "airline", "airlines", "indigo", "air india", "vistara", "akasa",
            "spicejet", "makemytrip", "goibibo", "yatra", "cleartrip", "airbnb",
            "resort", "lodge", "hotel", "boarding", "tour", "travels"
        ),
        "Education" to listOf(
            "school", "college", "university", "tuition", "academy", "institute",
            "stationery", "books", "bookstore", "udemy", "coursera", "exam", "library"
        ),
        "Housing" to listOf(
            "rent", "maintenance", "society", "apartment", "hardware", "plumbing",
            "electrician", "carpenter", "furniture", "paint", "home centre"
        ),
        "Lifestyle" to listOf(
            "salon", "spa", "gym", "fitness", "movie", "cinema", "pvr", "inox",
            "bookmyshow", "netflix", "spotify", "multiplex", "bowling", "gaming"
        )
    )

    fun parse(
        rawText: String,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault()
    ): ScannedBillData {
        val lines = rawText.lines()
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotBlank() }

        if (lines.isEmpty()) {
            return ScannedBillData(rawText = rawText)
        }

        val name = extractMerchantName(lines)
        val amountText = extractAmountText(lines)
        val dateMillis = extractDateMillis(lines, today, zone)
        val category = guessCategory(rawText, name)
        val note = extractNote(lines)

        return ScannedBillData(
            name = name,
            amountText = amountText,
            category = category,
            dateMillis = dateMillis,
            note = note,
            rawText = rawText
        )
    }

    private data class AmountCandidate(
        val value: BigDecimal,
        val score: Int,
        val lineIndex: Int
    )

    private fun extractAmountText(lines: List<String>): String? {
        val candidates = mutableListOf<AmountCandidate>()

        for (i in lines.indices) {
            val line = lines[i]
            val lower = line.lowercase(Locale.ROOT)
            if (ignoreAmountLineKeywords.any { lower.contains(it) }) continue

            val prevLower = if (i > 0) lines[i - 1].lowercase(Locale.ROOT) else ""
            val hasStrongTotal = strongTotalKeywords.any { lower.contains(it) }
            val hasSubtotalOrTax = subtotalOrTaxKeywords.any { lower.contains(it) }
            val hasWordTotal = !hasSubtotalOrTax && Regex("""\btotal\b""").containsMatchIn(lower)
            val prevHadTotalLabelOnly =
                (strongTotalKeywords.any { prevLower.contains(it) } ||
                    (!subtotalOrTaxKeywords.any { prevLower.contains(it) } &&
                        Regex("""\btotal\b""").containsMatchIn(prevLower))) &&
                    !amountRegex.containsMatchIn(prevLower)

            val matches = amountRegex.findAll(line).toList()
            for (match in matches) {
                val rawToken = match.value
                val numStr = match.groupValues[1].replace(",", "")
                val bd = numStr.toBigDecimalOrNull() ?: continue

                if (bd <= BigDecimal.ZERO || bd > BigDecimal("99999999.99")) continue
                // Skip pure 6+ digit integers without decimals unless preceded by currency or total keyword
                val hasDecimal = numStr.contains('.')
                val hasCurrency = Regex("""₹|INR|Rs\.?|\$|€|£""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(rawToken)
                if (!hasDecimal && !hasCurrency && numStr.length >= 6) continue

                // Skip quantities like "Qty: 2" or "2 pcs"
                val beforeMatch = lower.substring(0, match.range.first)
                val afterMatch = lower.substring(match.range.last + 1)
                if (!hasDecimal && !hasCurrency) {
                    if (Regex("""\b(?:qty|quantity|items?|pcs|nos?)\s*[:=\-]?\s*$""").containsMatchIn(beforeMatch)) {
                        continue
                    }
                    if (Regex("""^\s*(?:pcs|nos?|items?|x)\b""").containsMatchIn(afterMatch)) {
                        continue
                    }
                }

                var score = 0
                if (hasStrongTotal) score += 120
                else if (hasWordTotal) score += 95
                else if (prevHadTotalLabelOnly) score += 85

                if (hasSubtotalOrTax) score -= 40
                if (hasCurrency) score += 25
                if (hasDecimal) score += 20
                if (i >= lines.size / 2) score += 10
                if (Regex("""\b(?:paid|cash|upi|card|gpay|phonepe|paytm)\b""").containsMatchIn(lower)) {
                    score += 15
                }
                // On a line with multiple numbers (e.g. "2 x 150.00 = 300.00"), prefer the rightmost
                if (match == matches.last()) score += 5

                candidates.add(AmountCandidate(bd, score, i))
            }
        }

        val best = candidates.maxWithOrNull(
            compareBy<AmountCandidate> { it.score }
                .thenBy { it.value }
                .thenBy { it.lineIndex }
        ) ?: return null

        val formatted = best.value.setScale(2, RoundingMode.HALF_UP).toPlainString()
        return if (formatted.matches(amountPattern)) formatted else null
    }

    private fun extractDateMillis(
        lines: List<String>,
        today: LocalDate,
        zone: ZoneId
    ): Long? {
        data class DateCandidate(val date: LocalDate, val score: Int)

        val candidates = mutableListOf<DateCandidate>()
        for ((index, line) in lines.withIndex()) {
            val lower = line.lowercase(Locale.ROOT)
            var baseScore = 0
            if (Regex("""\b(?:date|dated|dt|bill date|invoice date)\b""").containsMatchIn(lower)) {
                baseScore += 50
            }
            if (index < lines.size / 2) baseScore += 5

            dateYmdRegex.findAll(line).forEach { m ->
                parseNumericDate(
                    year = m.groupValues[1].toIntOrNull(),
                    month = m.groupValues[2].toIntOrNull(),
                    day = m.groupValues[3].toIntOrNull(),
                    today = today
                )?.let { candidates.add(DateCandidate(it, baseScore + 20)) }
            }

            dateDmyRegex.findAll(line).forEach { m ->
                val a = m.groupValues[1].toIntOrNull()
                val b = m.groupValues[2].toIntOrNull()
                val rawYear = m.groupValues[3].toIntOrNull()
                val year = expandYear(rawYear, today)
                // Prefer DD/MM/YYYY, fallback to MM/DD/YYYY if unambiguous
                val parsed = parseNumericDate(year, b, a, today)
                    ?: parseNumericDate(year, a, b, today)
                parsed?.let { candidates.add(DateCandidate(it, baseScore + 15)) }
            }

            dateDMonYRegex.findAll(line).forEach { m ->
                val day = m.groupValues[1].toIntOrNull()
                val month = parseMonthName(m.groupValues[2])
                val year = expandYear(m.groupValues[3].toIntOrNull(), today)
                parseNumericDate(year, month, day, today)
                    ?.let { candidates.add(DateCandidate(it, baseScore + 25)) }
            }

            dateMonDYRegex.findAll(line).forEach { m ->
                val month = parseMonthName(m.groupValues[1])
                val day = m.groupValues[2].toIntOrNull()
                val year = expandYear(m.groupValues[3].toIntOrNull(), today)
                parseNumericDate(year, month, day, today)
                    ?.let { candidates.add(DateCandidate(it, baseScore + 25)) }
            }
        }

        val bestDate = candidates.maxByOrNull { it.score }?.date ?: return null
        return bestDate.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    private fun expandYear(rawYear: Int?, today: LocalDate): Int? {
        rawYear ?: return null
        return when {
            rawYear >= 100 -> rawYear
            rawYear <= (today.year % 100) + 1 -> 2000 + rawYear
            else -> 1900 + rawYear
        }
    }

    private fun parseNumericDate(
        year: Int?,
        month: Int?,
        day: Int?,
        today: LocalDate
    ): LocalDate? {
        if (year == null || month == null || day == null) return null
        if (year !in 1946..today.year) return null
        return runCatching { LocalDate.of(year, month, day) }
            .getOrNull()
            ?.takeIf { !it.isAfter(today) }
    }

    private fun parseMonthName(token: String): Int? = when (token.lowercase(Locale.ROOT).take(3)) {
        "jan" -> Month.JANUARY.value
        "feb" -> Month.FEBRUARY.value
        "mar" -> Month.MARCH.value
        "apr" -> Month.APRIL.value
        "may" -> Month.MAY.value
        "jun" -> Month.JUNE.value
        "jul" -> Month.JULY.value
        "aug" -> Month.AUGUST.value
        "sep" -> Month.SEPTEMBER.value
        "oct" -> Month.OCTOBER.value
        "nov" -> Month.NOVEMBER.value
        "dec" -> Month.DECEMBER.value
        else -> null
    }

    private fun extractMerchantName(lines: List<String>): String? {
        val topLines = lines.take(7)
        val candidates = mutableListOf<Pair<String, Int>>()

        for ((index, rawLine) in topLines.withIndex()) {
            val cleaned = rawLine
                .replace(Regex("""^[^A-Za-z0-9]+|[^A-Za-z0-9)]+$"""), "")
                .trim()
            if (cleaned.length < 3) continue
            val letterCount = cleaned.count { it.isLetter() }
            if (letterCount < 3) continue

            val lower = cleaned.lowercase(Locale.ROOT)
            if (lower in genericHeaderSkip) continue
            if (nonMerchantLineKeywords.any { lower.contains(it) }) continue
            if (dateDmyRegex.containsMatchIn(cleaned) || dateYmdRegex.containsMatchIn(cleaned)) continue

            var score = 100 - (index * 10)
            if (sixDigitPinRegex.containsMatchIn(cleaned)) score -= 60
            val addressHits = addressWordsRegex.findAll(cleaned).count()
            if (addressHits >= 2 || (addressHits == 1 && cleaned.contains(','))) score -= 50
            if (cleaned.count { it.isDigit() } > letterCount) score -= 40
            if (cleaned.length in 4..36) score += 15

            if (score > 0) {
                candidates.add(formatMerchantName(cleaned) to score)
            }
        }

        return candidates.maxByOrNull { it.second }?.first
    }

    private fun formatMerchantName(raw: String): String {
        val letters = raw.filter { it.isLetter() }
        val formatted = if (letters.isNotEmpty() && letters.all { it.isUpperCase() }) {
            raw.lowercase(Locale.getDefault())
                .split(" ")
                .filter { it.isNotBlank() }
                .joinToString(" ") { word ->
                    word.replaceFirstChar {
                        if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
                    }
                }
        } else {
            raw
        }
        return formatted.take(50).trim()
    }

    private fun guessCategory(rawText: String, merchantName: String?): String? {
        val haystack = buildString {
            if (!merchantName.isNullOrBlank()) append(merchantName).append(' ')
            append(rawText)
        }.lowercase(Locale.ROOT)

        var bestCategory: String? = null
        var bestHits = 0

        for ((category, keywords) in categoryRules) {
            if (category !in Categories.expense) continue
            var hits = 0
            for (kw in keywords) {
                val pattern = Regex("""\b${Regex.escape(kw)}\b""")
                if (pattern.containsMatchIn(haystack)) {
                    hits += if (!merchantName.isNullOrBlank() &&
                        pattern.containsMatchIn(merchantName.lowercase(Locale.ROOT))
                    ) 2 else 1
                }
            }
            if (hits > bestHits) {
                bestHits = hits
                bestCategory = category
            }
        }
        return bestCategory
    }

    private fun extractNote(lines: List<String>): String? {
        for (line in lines.take(15)) {
            val match = invoiceNumberRegex.find(line) ?: continue
            val ref = match.groupValues[1].trim()
            if (ref.length >= 3) {
                return "Bill #$ref".take(60)
            }
        }
        return null
    }
}
