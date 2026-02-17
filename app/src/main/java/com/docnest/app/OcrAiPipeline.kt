package com.docnest.app

import kotlin.math.max

object OcrAiPipeline {

    /**
     * Always:
     * 1) rule-based extract
     * 2) AI mapping (smart snippet)
     * 3) merge (AI overrides when it provides value)
     */
    fun extractAlwaysWithAi(rawText: String, apiKey: String): OcrDetails {
        android.util.Log.d("OcrAiPipeline", "extractAlwaysWithAi() called. rawLen=${rawText.length} keyLen=${apiKey.length}")
        val base = OcrFieldExtractor.extract(rawText)

        val snippet = OpenAiOcrMapper.buildSmartSnippet(rawText)
        android.util.Log.d("OcrAiPipeline", "snippetLen=${snippet.length} typeHint=${base.docType}")

        val ai = OpenAiOcrMapper.mapToDetails(
            apiKey = apiKey,
            snippet = snippet,
            typeHint = base.docType
        )

        android.util.Log.d("OcrAiPipeline", "aiResult=${ai != null}")
        return if (ai == null) base else merge(base, ai, rawText)
    }


    private fun merge(base: OcrDetails, ai: OcrDetails, rawText: String): OcrDetails {
        fun pickStr(a: String?, b: String?) = a?.takeIf { it.isNotBlank() } ?: b
        fun pickInt(a: Int?, b: Int?) = a ?: b

        val mergedConf = HashMap<String, Int>()
        for ((k, v) in base.confidence) mergedConf[k] = max(mergedConf[k] ?: 0, v)
        for ((k, v) in ai.confidence) mergedConf[k] = max(mergedConf[k] ?: 0, v)

        fun bumpIfPresent(key: String, value: String?) {
            if (!value.isNullOrBlank() && (mergedConf[key] ?: 0) == 0) mergedConf[key] = 80
        }
        fun bumpIfPresentInt(key: String, value: Int?) {
            if (value != null && (mergedConf[key] ?: 0) == 0) mergedConf[key] = 80
        }

        val out = OcrDetails(
            docType = pickStr(ai.docType, base.docType),
            seller = pickStr(ai.seller, base.seller),
            invoiceOrSerial = pickStr(ai.invoiceOrSerial, base.invoiceOrSerial),
            productName = pickStr(ai.productName, base.productName),

            purchaseDate = pickStr(ai.purchaseDate, base.purchaseDate),
            totalAmount = pickStr(ai.totalAmount, base.totalAmount),

            emiAmount = pickStr(ai.emiAmount, base.emiAmount),
            nextDueDate = pickStr(ai.nextDueDate, base.nextDueDate),
            emiTenureMonths = pickInt(ai.emiTenureMonths, base.emiTenureMonths),
            emiRemainingMonths = pickInt(ai.emiRemainingMonths, base.emiRemainingMonths),
            accountLast4 = pickStr(ai.accountLast4, base.accountLast4),

            policyNumber = pickStr(ai.policyNumber, base.policyNumber),
            issueDate = pickStr(ai.issueDate, base.issueDate),
            expiryDate = pickStr(ai.expiryDate, base.expiryDate),

            // If your OcrDetails doesn't have these, remove the next 2 lines:
            warrantyMonths = pickInt(ai.warrantyMonths, base.warrantyMonths),
            warrantyExpiry = pickStr(ai.warrantyExpiry, base.warrantyExpiry),

            rawText = rawText,
            confidence = mergedConf
        )

        bumpIfPresent("seller", out.seller)
        bumpIfPresent("invoiceOrSerial", out.invoiceOrSerial)
        bumpIfPresent("productName", out.productName)
        bumpIfPresent("purchaseDate", out.purchaseDate)
        bumpIfPresent("totalAmount", out.totalAmount)
        bumpIfPresent("emiAmount", out.emiAmount)
        bumpIfPresent("nextDueDate", out.nextDueDate)
        bumpIfPresentInt("emiTenureMonths", out.emiTenureMonths)
        bumpIfPresentInt("emiRemainingMonths", out.emiRemainingMonths)
        bumpIfPresent("accountLast4", out.accountLast4)
        bumpIfPresent("policyNumber", out.policyNumber)
        bumpIfPresent("issueDate", out.issueDate)
        bumpIfPresent("expiryDate", out.expiryDate)

        return out
    }
}
