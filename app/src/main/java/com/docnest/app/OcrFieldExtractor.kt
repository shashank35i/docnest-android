package com.docnest.app

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.max
import kotlin.math.min

object OcrFieldExtractor {

    private data class Pick<T>(val v: T?, val conf: Int)

    fun extract(rawText: String): OcrDetails {
        val text = rawText.replace("\u00A0", " ").trim()
        val lines = text.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .take(600)

        val joined = lines.joinToString("\n")
        val type = detectDocType(joined)

        val conf = linkedMapOf<String, Int>()

        val sellerPick = pickInstitutionOrMerchant(lines, type)
        conf["seller"] = sellerPick.conf

        val idPick = pickReceiptOrInvoiceNo(lines, type)
        conf["invoiceOrSerial"] = idPick.conf

        return when (type) {
            OcrDocType.EMI_STATEMENT -> {
                val emi = pickEmiAmount(lines)
                val due = pickDateByKeywords(
                    lines,
                    listOf("next due", "due date", "due on", "payment due", "due", "repayment date")
                ).fallbackIfBlank { pickAnyDate(lines) }

                val tenure = pickTenureMonths(lines)
                val remaining = pickRemainingMonths(lines)
                val plan = pickPlanOrLoanName(lines)

                conf["emiAmount"] = emi.conf
                conf["nextDueDate"] = due.conf
                conf["emiTenureMonths"] = tenure.conf
                conf["emiRemainingMonths"] = remaining.conf
                conf["productName"] = plan.conf

                val last4 = pickAccountLast4(lines)
                conf["accountLast4"] = if (!last4.v.isNullOrBlank()) 78 else 0

                OcrDetails(
                    docType = type.name,
                    seller = sellerPick.v,
                    invoiceOrSerial = idPick.v,
                    productName = plan.v,
                    emiAmount = emi.v,
                    nextDueDate = due.v,
                    emiTenureMonths = tenure.v,
                    emiRemainingMonths = remaining.v,
                    accountLast4 = last4.v,
                    rawText = rawText,
                    confidence = conf
                )
            }

            OcrDocType.CERTIFICATE -> {
                val docName = pickCertificateName(lines)
                val issue = pickDateByKeywords(
                    lines,
                    listOf("issue date", "issued on", "issued", "start date", "effective from", "valid from", "from")
                ).fallbackIfBlank { pickAnyDate(lines.take(120)) }

                val expiry = pickDateByKeywords(
                    lines,
                    listOf("expiry date", "expiry", "valid till", "valid until", "expires on", "expires", "validity till", "to")
                )

                val policy = pickPolicyOrCertNo(lines)

                conf["productName"] = docName.conf
                conf["issueDate"] = issue.conf
                conf["expiryDate"] = expiry.conf
                conf["policyNumber"] = policy.conf

                OcrDetails(
                    docType = type.name,
                    seller = sellerPick.v,
                    productName = docName.v,
                    issueDate = issue.v,
                    expiryDate = expiry.v,
                    policyNumber = policy.v,
                    invoiceOrSerial = policy.v ?: idPick.v,
                    rawText = rawText,
                    confidence = conf
                )
            }

            OcrDocType.COLLEGE_FEE -> {
                val total = pickTotalAmount(lines)
                val date = pickDateByKeywords(
                    lines,
                    listOf("payment date", "date of payment", "paid on", "receipt date", "dated", "date")
                ).fallbackIfBlank { pickAnyDate(lines.take(200)) }

                val purpose = pickCollegeFeePurpose(lines)

                conf["totalAmount"] = total.conf
                conf["purchaseDate"] = date.conf
                conf["productName"] = purpose.conf

                OcrDetails(
                    docType = type.name,
                    seller = sellerPick.v,
                    invoiceOrSerial = idPick.v,
                    purchaseDate = date.v,
                    productName = purpose.v,
                    totalAmount = total.v,
                    rawText = rawText,
                    confidence = conf
                )
            }

            else -> {
                val total = pickTotalAmount(lines)
                val date = pickDateByKeywords(
                    lines,
                    listOf("purchase date", "invoice date", "bill date", "receipt date", "dated", "date", "txn date", "transaction date")
                ).fallbackIfBlank { pickAnyDate(lines) }

                val item = pickItemOrPurpose(lines, sellerPick.v)

                conf["totalAmount"] = total.conf
                conf["purchaseDate"] = date.conf
                conf["productName"] = item.conf

                val warrantyMonths = pickWarrantyMonths(lines)
                conf["warrantyMonths"] = warrantyMonths.conf

                val expiry = computeExpiry(date.v, warrantyMonths.v)
                conf["warrantyExpiry"] = if (!expiry.isNullOrBlank()) min(95, max(date.conf, warrantyMonths.conf)) else 0

                OcrDetails(
                    docType = type.name,
                    seller = sellerPick.v,
                    invoiceOrSerial = idPick.v,
                    purchaseDate = date.v,
                    productName = item.v,
                    totalAmount = total.v,
                    warrantyMonths = warrantyMonths.v,
                    warrantyExpiry = expiry,
                    rawText = rawText,
                    confidence = conf
                )
            }
        }
    }

    // ---------------- DOC TYPE ----------------

    private fun detectDocType(t0: String): OcrDocType {
        val t = t0.lowercase(Locale.US)

        val emi = listOf("emi", "installment", "loan", "tenure", "repayment", "due date", "autopay", "ecs", "nach", "monthly installment")
        val cert = listOf("policy", "certificate", "license", "membership", "valid till", "valid until", "expires on", "expiry", "validity", "insured")
        val college = listOf("fee receipt", "fees receipt", "challan", "university", "college", "institute", "tuition", "semester", "student", "roll no", "reg no", "admission")

        val e = emi.count { t.contains(it) }
        val k = cert.count { t.contains(it) }
        val c = college.count { t.contains(it) }

        return when {
            e >= 2 -> OcrDocType.EMI_STATEMENT
            k >= 2 -> OcrDocType.CERTIFICATE
            c >= 2 -> OcrDocType.COLLEGE_FEE
            else -> OcrDocType.BILL_RECEIPT
        }
    }

    // ---------------- DATE ----------------

    private fun pickDateByKeywords(lines: List<String>, keywords: List<String>): Pick<String> {
        val key = Regex("(?i)\\b(" + keywords.joinToString("|") { Regex.escape(it) } + ")\\b")
        val candidates = ArrayList<Pair<Int, String>>()

        for ((idx, ln0) in lines.withIndex()) {
            val ln = ln0
            val hasKey = key.containsMatchIn(ln)
            val rawDates = extractDatesFromLine(ln)
            for (raw in rawDates) {
                val iso = toIsoDate(raw) ?: continue
                var score = if (hasKey) 92 else 62
                if (idx < 40) score += 2
                if (ln.contains("time", true)) score -= 10
                candidates.add(score to iso)
            }
        }

        if (candidates.isEmpty()) return Pick(null, 0)
        val best = candidates.maxBy { it.first }
        return Pick(best.second, best.first)
    }

    private fun pickAnyDate(lines: List<String>): Pick<String> {
        var bestIso: String? = null
        var bestScore = 0

        for ((idx, ln) in lines.withIndex()) {
            val rawDates = extractDatesFromLine(ln)
            for (raw in rawDates) {
                val iso = toIsoDate(raw) ?: continue
                var score = 55
                if (ln.contains("date", true) || ln.contains("dated", true)) score += 12
                if (idx in (lines.size - 80)..lines.size) score += 4
                if (idx < 50) score += 4
                if (score > bestScore) {
                    bestScore = score
                    bestIso = iso
                }
            }
        }
        return Pick(bestIso, bestScore)
    }

    private fun extractDatesFromLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val patterns = listOf(
            Pattern.compile("""\b(\d{4}[-/.]\d{1,2}[-/.]\d{1,2})\b"""),
            Pattern.compile("""\b(\d{1,2}[-/.]\d{1,2}[-/.]\d{2,4})\b"""),
            Pattern.compile("""\b(\d{1,2}\s+[A-Za-z]{3,9}\s+\d{2,4})\b"""),
            Pattern.compile("""\b([A-Za-z]{3,9}\s+\d{1,2},?\s+\d{2,4})\b""")
        )
        for (p in patterns) {
            val m = p.matcher(line)
            while (m.find()) out.add(m.group(1))
        }
        return out
    }

    private fun toIsoDate(raw: String): String? {
        val candidates = listOf(
            "yyyy-MM-dd", "yyyy/MM/dd", "yyyy.MM.dd",
            "dd-MM-yyyy", "dd/MM/yyyy", "dd.MM.yyyy",
            "dd-MM-yy", "dd/MM/yy", "dd.MM.yy",
            "d MMM yyyy", "d MMMM yyyy",
            "MMM d yyyy", "MMM d, yyyy",
            "MMMM d yyyy", "MMMM d, yyyy"
        )
        for (fmt in candidates) {
            try {
                val sdf = SimpleDateFormat(fmt, Locale.US).apply { isLenient = false }
                val d = sdf.parse(raw.trim()) ?: continue
                return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(d)
            } catch (_: Exception) {}
        }
        return null
    }

    private inline fun Pick<String>.fallbackIfBlank(fallback: () -> Pick<String>): Pick<String> {
        val v0 = this.v
        return if (v0.isNullOrBlank()) fallback() else this
    }

    // ---------------- TOTAL AMOUNT (your strict logic kept, improved phrases only) ----------------

    private fun pickTotalAmount(lines: List<String>): Pick<String> {

        val STRONG = Regex(
            "(?i)\\b(" +
                    "grand\\s*total|" +
                    "total\\s*amount|" +
                    "amount\\s*payable|" +
                    "net\\s*amount|" +
                    "net\\s*payable|" +
                    "amount\\s*paid|" +
                    "paid\\s*amount|" +
                    "total\\s*fee|" +
                    "fee\\s*paid|" +
                    "total\\s*charges?|" +
                    "total\\s*fare|" +
                    "total\\s*due|" +
                    "amount\\s*due|" +
                    "total\\s*payment|" +
                    "order\\s*total|" +
                    "invoice\\s*total" +
                    ")\\b"
        )

        val MED = Regex("(?i)\\b(total|amount|payable|paid|charge|charges|fare|due|balance|net)\\b")

        val NEG = Regex(
            "(?i)\\b(" +
                    "gstin|pan|cin|hsn|cgst|sgst|igst|tax\\b|" +
                    "receipt\\s*no|invoice\\s*no|bill\\s*no|challan\\s*no|" +
                    "reg\\s*no|roll\\s*no|student\\s*id|application\\s*no|" +
                    "txn\\s*id|transaction\\s*id|reference\\s*no|ref\\s*no|utr|rrn|" +
                    "phone|mobile|tel|email|www\\.|upi|card\\s*no|rrn" +
                    ")\\b"
        )

        val DATE_LIKE = Regex("""\b(\d{1,2}[-/]\d{1,2}[-/]\d{2,4}|\d{4}[-/]\d{1,2}[-/]\d{1,2})\b""")
        val TIME_LIKE = Regex("""\b(\d{1,2}:\d{2})\b""")
        val PERCENT = Regex("""\b\d+(\.\d+)?\s*%""")

        val AMT_RX = Regex("""(?i)(₹|rs\.?|inr)?\s*([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)""")

        fun parseNum(s: String): Double = s.replace(",", "").toDoubleOrNull() ?: -1.0

        fun formatMoney(numStr: String): String {
            val d = numStr.replace(",", "").toDoubleOrNull() ?: return numStr
            return if (d % 1.0 == 0.0) d.toLong().toString() else String.format(Locale.US, "%.2f", d)
        }

        fun looksLikeIdNumber(numRaw: String): Boolean {
            val n = numRaw.replace(",", "")
            if (n.length >= 10 && !n.contains(".")) return true
            if (n.length == 10 && n.all { it.isDigit() }) return true
            return false
        }

        data class Candidate(
            val amount: Double,
            val formatted: String,
            val lineIndex: Int,
            val keywordStrength: Int,
            val hasCurrency: Boolean,
            val score: Double
        )

        fun scoreLine(line: String, idx: Int, amount: Double, amountRaw: String, hasCurrency: Boolean, kw: Int): Double {
            var s = 0.0

            s += when (kw) {
                2 -> 1000.0
                1 -> 400.0
                else -> -999.0
            }

            s += min(300.0, amount)

            if (hasCurrency || line.contains("₹")) s += 80.0
            if (line.contains("rs", true) || line.contains("inr", true)) s += 40.0

            if (NEG.containsMatchIn(line)) s -= 800.0
            if (DATE_LIKE.containsMatchIn(line)) s -= 120.0
            if (TIME_LIKE.containsMatchIn(line)) s -= 60.0
            if (PERCENT.containsMatchIn(line)) s -= 120.0

            if (amount < 10) s -= 300.0

            if (looksLikeIdNumber(amountRaw) && !hasCurrency) s -= 500.0

            if (line.contains("paid", true) || line.contains("payable", true) || line.contains("due", true)) s += 90.0
            if (line.contains("grand", true) && line.contains("total", true)) s += 120.0

            s += min(30.0, idx * 0.8)

            return s
        }

        val candidates = ArrayList<Candidate>()

        for (i in lines.indices) {
            val ln = lines[i]
            val kw = when {
                STRONG.containsMatchIn(ln) -> 2
                MED.containsMatchIn(ln) -> 1
                else -> 0
            }
            if (kw == 0) continue

            val matches = AMT_RX.findAll(ln).toList()
            if (matches.isEmpty()) continue

            for (m in matches) {
                val rawNum = m.groupValues[2]
                val num = parseNum(rawNum)
                if (num <= 0) continue
                val cur = m.groupValues[1].isNotBlank() || ln.contains("₹")
                val sc = scoreLine(ln, i, num, rawNum, cur, kw)
                if (sc <= 0) continue
                candidates.add(
                    Candidate(
                        amount = num,
                        formatted = "₹" + formatMoney(rawNum),
                        lineIndex = i,
                        keywordStrength = kw,
                        hasCurrency = cur,
                        score = sc
                    )
                )
            }
        }

        for (i in lines.indices) {
            val ln = lines[i]
            val kw = when {
                STRONG.containsMatchIn(ln) -> 2
                MED.containsMatchIn(ln) -> 1
                else -> 0
            }
            if (kw == 0) continue
            if (AMT_RX.containsMatchIn(ln)) continue

            for (j in 1..2) {
                val k = i + j
                if (k >= lines.size) continue
                val ln2 = lines[k]

                if (NEG.containsMatchIn(ln2)) continue
                if (DATE_LIKE.containsMatchIn(ln2) || TIME_LIKE.containsMatchIn(ln2) || PERCENT.containsMatchIn(ln2)) continue

                val matches = AMT_RX.findAll(ln2).toList()
                if (matches.isEmpty()) continue

                var bestLocal: Candidate? = null
                for (m in matches) {
                    val rawNum = m.groupValues[2]
                    val num = parseNum(rawNum)
                    if (num <= 0) continue
                    val cur = m.groupValues[1].isNotBlank() || ln2.contains("₹") || ln.contains("₹")
                    val base = scoreLine(ln, i, num, rawNum, cur, kw) + (if (j == 1) 80 else 40)
                    if (base <= 0) continue
                    val cand = Candidate(num, "₹" + formatMoney(rawNum), k, kw, cur, base)
                    if (bestLocal == null || cand.score > bestLocal!!.score) bestLocal = cand
                }
                if (bestLocal != null) candidates.add(bestLocal!!)
            }
        }

        if (candidates.isNotEmpty()) {
            val best = candidates.maxBy { it.score }
            val c = when (best.keywordStrength) {
                2 -> 95
                1 -> 85
                else -> 70
            }
            return Pick(best.formatted, c)
        }

        var bestNum = -1.0
        var bestStr: String? = null
        var bestConf = 0

        for (ln in lines) {
            if (NEG.containsMatchIn(ln)) continue
            if (PERCENT.containsMatchIn(ln)) continue

            val matches = AMT_RX.findAll(ln).toList()
            for (m in matches) {
                val rawNum = m.groupValues[2]
                val num = parseNum(rawNum)
                if (num <= 0) continue
                val cur = m.groupValues[1].isNotBlank() || ln.contains("₹")

                if (!cur && looksLikeIdNumber(rawNum)) continue
                if (DATE_LIKE.containsMatchIn(ln) && !cur) continue
                if (num < 50) continue

                if (num > bestNum) {
                    bestNum = num
                    bestStr = "₹" + formatMoney(rawNum)
                    bestConf = if (cur) 55 else 40
                }
            }
        }

        return Pick(bestStr, bestConf)
    }

    // ---------------- EMI amount ----------------

    private fun pickEmiAmount(lines: List<String>): Pick<String> {
        val STRONG = Regex("(?i)\\b(emi|installment|monthly\\s*emi|monthly\\s*installment|per\\s*month|installment\\s*amount)\\b")
        val AMT_RX = Regex("""(?i)(₹|rs\.?|inr)?\s*([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)""")

        fun parseNum(s: String): Double = s.replace(",", "").toDoubleOrNull() ?: -1.0
        fun fmt(n: String): String {
            val d = n.replace(",", "").toDoubleOrNull() ?: return "₹" + n
            return if (d % 1.0 == 0.0) "₹" + d.toLong() else "₹" + String.format(Locale.US, "%.2f", d)
        }

        var bestScore = -1.0
        var best: String? = null

        for (ln in lines) {
            if (!STRONG.containsMatchIn(ln)) continue
            val ms = AMT_RX.findAll(ln).toList()
            for (m in ms) {
                val raw = m.groupValues[2]
                val v = parseNum(raw)
                if (v <= 0) continue
                var score = 0.0
                score += 500
                score += min(200.0, v)
                if (ln.contains("₹")) score += 50
                if (ln.contains("per month", true) || ln.contains("monthly", true)) score += 80
                if (score > bestScore) {
                    bestScore = score
                    best = fmt(raw)
                }
            }
        }

        return if (best != null) Pick(best, 90) else Pick(null, 0)
    }

    private fun pickTenureMonths(lines: List<String>): Pick<Int> {
        val key = Regex("(?i)\\b(tenure|duration|term)\\b")
        val rx = Regex("(?i)\\b(\\d{1,3})\\s*(months|month|mo)\\b")
        for (ln in lines) {
            if (!key.containsMatchIn(ln)) continue
            rx.find(ln)?.let {
                val m = it.groupValues[1].toIntOrNull()
                if (m != null && m in 1..360) return Pick(m, 85)
            }
        }
        return Pick(null, 0)
    }

    private fun pickRemainingMonths(lines: List<String>): Pick<Int> {
        val key = Regex("(?i)\\b(remaining|balance)\\b")
        val rx = Regex("(?i)\\b(\\d{1,3})\\s*(months|month|mo)\\b")
        for (ln in lines) {
            if (!key.containsMatchIn(ln)) continue
            rx.find(ln)?.let {
                val m = it.groupValues[1].toIntOrNull()
                if (m != null && m in 0..360) return Pick(m, 88)
            }
        }
        return Pick(null, 0)
    }

    private fun pickPlanOrLoanName(lines: List<String>): Pick<String> {
        val key = Regex("(?i)\\b(plan|loan|product|scheme|subscription)\\b")
        val bad = Regex("(?i)\\b(date|amount|emi|tenure|due|account|statement|interest|rate)\\b")
        for (ln in lines.take(80)) {
            if (!key.containsMatchIn(ln)) continue
            val cleaned = ln.replace(Regex("(?i)(plan|loan|product|scheme|subscription)\\s*[:\\-]?"), "").trim()
            if (cleaned.length in 4..60 && !bad.containsMatchIn(cleaned)) return Pick(cleaned, 80)
        }
        return Pick(null, 0)
    }

    private fun pickAccountLast4(lines: List<String>): Pick<String> {
        val key = Regex("(?i)\\b(account|a/c|card|loan\\s*no|policy\\s*no|reference|ref)\\b")
        val last4 = Regex("""\b(\d{4})\b""")
        for (ln in lines) {
            if (!key.containsMatchIn(ln)) continue
            val m = last4.findAll(ln).map { it.groupValues[1] }.toList()
            val pick = m.lastOrNull()
            if (!pick.isNullOrBlank()) return Pick(pick, 78)
        }
        return Pick(null, 0)
    }

    // ---------------- CERTIFICATE picks ----------------

    private fun pickCertificateName(lines: List<String>): Pick<String> {
        val key = Regex("(?i)\\b(policy|certificate|license|membership|insurance)\\b")
        val bad = Regex("(?i)\\b(date|valid|expiry|amount|premium|number|no\\b)\\b")
        for (ln in lines.take(40)) {
            if (key.containsMatchIn(ln) && ln.length in 6..70 && !bad.containsMatchIn(ln)) {
                return Pick(ln.take(70), 78)
            }
        }
        for (ln in lines.take(30)) {
            val letters = ln.count { it.isLetter() }
            if (letters >= 10 && ln.length in 8..70) return Pick(ln.take(70), 55)
        }
        return Pick(null, 0)
    }

    private fun pickPolicyOrCertNo(lines: List<String>): Pick<String> {
        val key = Regex("(?i)\\b(policy\\s*no|policy\\s*number|certificate\\s*no|license\\s*no|member\\s*id|membership\\s*no)\\b")
        val token = Regex("""(?i)\b([A-Z0-9][A-Z0-9\-\/]{3,})\b""")
        for (ln in lines) {
            if (!key.containsMatchIn(ln)) continue
            val t = token.findAll(ln).map { it.groupValues[1] }.toList()
            val pick = t.firstOrNull { it.length in 5..28 }
            if (pick != null) return Pick(pick, 90)
        }
        return Pick(null, 0)
    }

    // ---------------- RECEIPT/INVOICE NO ----------------

    private fun pickReceiptOrInvoiceNo(lines: List<String>, type: OcrDocType): Pick<String> {
        val key = Regex("(?i)\\b(receipt\\s*no|receipt\\s*#|invoice\\s*no|invoice\\s*#|inv\\b|bill\\s*no|order\\s*id|order\\s*no|reference\\s*no|ref\\s*no|utr|rrn|txn\\s*id|transaction\\s*id|payment\\s*id)\\b")
        val token = Regex("""(?i)\b([A-Z0-9][A-Z0-9\-\/]{3,})\b""")

        for (ln in lines) {
            if (!key.containsMatchIn(ln)) continue
            val t = token.findAll(ln).map { it.groupValues[1] }.toList()
            val pick = t.firstOrNull { it.length in 4..28 }
            if (pick != null) return Pick(pick, 90)
        }

        if (type == OcrDocType.COLLEGE_FEE) {
            for (ln in lines.take(80)) {
                val t = token.findAll(ln).map { it.groupValues[1] }.toList()
                val pick = t.firstOrNull { it.length in 6..20 && it.any { ch -> ch.isDigit() } }
                if (pick != null) return Pick(pick, 55)
            }
        }
        return Pick(null, 0)
    }

    // ---------------- ORG / MERCHANT ----------------

    private fun pickInstitutionOrMerchant(lines: List<String>, type: OcrDocType): Pick<String> {
        val collegeKey = Regex("(?i)(college|university|institute|school|academy|polytechnic)")
        val hardNoise = Regex("(?i)\\b(gstin|pan|cin|date|receipt|invoice|total|amount|phone|mobile|email|www\\.|upi|statement|tax|cgst|sgst|igst)\\b")
        val softNoise = Regex("(?i)\\b(thank\\s*you|visit\\s*again|customer\\s*care|help\\s*line|terms)\\b")

        val top = lines.take(22)

        if (type == OcrDocType.COLLEGE_FEE) {
            for (ln in top) {
                if (collegeKey.containsMatchIn(ln) && ln.length >= 6) return Pick(cleanName(ln), 92)
            }
        }

        data class Cand(val v: String, val s: Int)

        val cands = ArrayList<Cand>()

        for ((idx, ln0) in top.withIndex()) {
            val ln = ln0.trim()
            if (ln.length < 4) continue
            if (softNoise.containsMatchIn(ln)) continue

            val letters = ln.count { it.isLetter() }
            val digits = ln.count { it.isDigit() }
            val upperLetters = ln.count { it.isUpperCase() }
            val mostlyUpper = letters >= 6 && upperLetters >= (letters * 0.6)

            if (hardNoise.containsMatchIn(ln) && ln.length < 16) continue
            if (digits >= 10 && letters < 6) continue

            var score = 0
            score += min(50, letters * 3)
            score -= min(25, digits * 3)
            if (mostlyUpper) score += 18
            if (idx <= 3) score += 10
            if (collegeKey.containsMatchIn(ln)) score += 30
            if (ln.contains("&") || ln.contains("PVT", true) || ln.contains("LTD", true) || ln.contains("LLP", true)) score += 10
            if (ln.length in 6..55) score += 10 else score -= 10

            val cleaned = cleanName(ln)
            if (cleaned.length in 4..60) cands.add(Cand(cleaned, score))
        }

        val best = cands.maxByOrNull { it.s }
        if (best != null && best.s >= 40) return Pick(best.v, min(92, 70 + min(22, best.s / 3)))

        for (ln in top) {
            val cleaned = cleanName(ln)
            val letters = cleaned.count { it.isLetter() }
            if (letters >= 8 && cleaned.length in 6..60 && !hardNoise.containsMatchIn(cleaned)) {
                return Pick(cleaned, 55)
            }
        }

        return Pick(null, 0)
    }

    private fun cleanName(s: String): String =
        s.replace(Regex("""[\|\[\]\(\)]+"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()

    // ---------------- PURPOSE / ITEM ----------------

    private fun pickCollegeFeePurpose(lines: List<String>): Pick<String> {
        val key = Regex("(?i)(towards|purpose|particulars|fee\\s*type|description|payment\\s*for|fees\\s*for)")
        val bad = Regex("(?i)(date|receipt\\s*no|total|amount|student|reg\\s*no|roll\\s*no|txn|transaction|utr|reference|gst|pan)")
        for (ln in lines) {
            if (!key.containsMatchIn(ln)) continue
            val cleaned = ln.replace(Regex("(?i)(towards|purpose|particulars|fee\\s*type|description|payment\\s*for|fees\\s*for)[:\\-]?"), "")
                .trim()
            if (cleaned.length >= 4 && !bad.containsMatchIn(cleaned)) return Pick(cleaned.take(60), 85)
        }
        for (ln in lines) {
            if (ln.contains("fee", true) && ln.length in 5..70 && !bad.containsMatchIn(ln)) return Pick(ln.take(60), 55)
        }
        return Pick(null, 0)
    }

    private fun pickItemOrPurpose(lines: List<String>, sellerName: String?): Pick<String> {
        val key = Regex("(?i)(description|item\\s*name|product\\s*name|model|particulars|service|details)\\b")
        val bad = Regex("(?i)(qty|rate|amount|hsn|gst|cgst|sgst|igst|total|subtotal|discount|tax)\\b")

        for (i in lines.indices) {
            val ln = lines[i]
            if (!key.containsMatchIn(ln)) continue
            for (j in i + 1 until min(lines.size, i + 7)) {
                val cand = lines[j]
                if (cand.length < 3) continue
                if (bad.containsMatchIn(cand)) continue
                val letters = cand.count { it.isLetter() }
                if (letters < 4) continue
                return Pick(cand.take(60), 82)
            }
        }

        for (ln in lines.take(30)) {
            if (!sellerName.isNullOrBlank() && ln.equals(sellerName, true)) continue
            if (bad.containsMatchIn(ln)) continue
            if (ln.contains("invoice", true) || ln.contains("receipt", true) || ln.contains("bill", true)) continue
            val letters = ln.count { it.isLetter() }
            val digits = ln.count { it.isDigit() }
            if (letters >= 8 && digits <= 8 && ln.length in 6..70) {
                return Pick(ln.take(60), 55)
            }
        }
        return Pick(null, 0)
    }

    // ---------------- WARRANTY ----------------

    private fun pickWarrantyMonths(lines: List<String>): Pick<Int> {
        val key = Regex("(?i)\\b(warranty|guarantee)\\b")
        val monthsRx = Regex("(?i)\\b(\\d{1,2})\\s*(month|months|mo)\\b")
        val yearsRx = Regex("(?i)\\b(\\d{1,2})\\s*(year|years|yr|yrs)\\b")
        for (ln in lines) {
            if (!key.containsMatchIn(ln)) continue
            monthsRx.find(ln)?.let {
                val m = it.groupValues[1].toIntOrNull()
                if (m != null && m in 1..60) return Pick(m, 85)
            }
            yearsRx.find(ln)?.let {
                val y = it.groupValues[1].toIntOrNull()
                if (y != null && y in 1..10) return Pick(y * 12, 85)
            }
        }
        return Pick(null, 0)
    }

    fun computeExpiry(purchaseDateIso: String?, warrantyMonths: Int?): String? {
        if (purchaseDateIso.isNullOrBlank() || warrantyMonths == null || warrantyMonths <= 0) return null
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            val d = sdf.parse(purchaseDateIso) ?: return null
            val cal = java.util.Calendar.getInstance().apply { time = d }
            cal.add(java.util.Calendar.MONTH, warrantyMonths)
            sdf.format(cal.time)
        } catch (_: Exception) {
            null
        }
    }
}
