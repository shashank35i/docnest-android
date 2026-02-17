package com.docnest.app

import org.json.JSONObject

data class OcrDetails(
    val docType: String? = null,

    val seller: String? = null,            // merchant / institution / provider
    val invoiceOrSerial: String? = null,   // invoice/receipt/utr/policy/cert no

    val productName: String? = null,       // item/purpose/plan/doc name
    val purchaseDate: String? = null,      // purchase/payment/issue date (ISO)
    val totalAmount: String? = null,       // total/amount paid (₹...)

    val warrantyMonths: Int? = null,
    val warrantyExpiry: String? = null,    // computed ISO if possible

    // EMI / Loan
    val emiAmount: String? = null,         // ₹... per month
    val emiTenureMonths: Int? = null,
    val emiRemainingMonths: Int? = null,
    val nextDueDate: String? = null,       // ISO
    val accountLast4: String? = null,

    // Certificate validity
    val issueDate: String? = null,         // ISO
    val expiryDate: String? = null,        // ISO
    val policyNumber: String? = null,

    val rawText: String? = null,

    val confidence: Map<String, Int> = emptyMap()
) {
    fun docTypeEnum(): OcrDocType {
        return try {
            OcrDocType.valueOf(docType ?: OcrDocType.GENERIC.name)
        } catch (_: Exception) {
            OcrDocType.GENERIC
        }
    }

    fun toJson(): String {
        val o = JSONObject()
        o.put("docType", docType)

        o.put("seller", seller)
        o.put("invoiceOrSerial", invoiceOrSerial)

        o.put("productName", productName)
        o.put("purchaseDate", purchaseDate)
        o.put("totalAmount", totalAmount)

        o.put("warrantyMonths", warrantyMonths)
        o.put("warrantyExpiry", warrantyExpiry)

        o.put("emiAmount", emiAmount)
        o.put("emiTenureMonths", emiTenureMonths)
        o.put("emiRemainingMonths", emiRemainingMonths)
        o.put("nextDueDate", nextDueDate)
        o.put("accountLast4", accountLast4)

        o.put("issueDate", issueDate)
        o.put("expiryDate", expiryDate)
        o.put("policyNumber", policyNumber)

        o.put("rawText", rawText)

        val c = JSONObject()
        confidence.forEach { (k, v) -> c.put(k, v) }
        o.put("confidence", c)

        return o.toString()
    }

    companion object {
        fun fromJson(json: String?): OcrDetails {
            if (json.isNullOrBlank()) return OcrDetails()
            return try {
                val o = JSONObject(json)

                val cObj = o.optJSONObject("confidence")
                val conf = mutableMapOf<String, Int>()
                if (cObj != null) {
                    val it = cObj.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        conf[k] = cObj.optInt(k, 0)
                    }
                }

                OcrDetails(
                    docType = o.optString("docType", null),

                    seller = o.optString("seller", null),
                    invoiceOrSerial = o.optString("invoiceOrSerial", null),

                    productName = o.optString("productName", null),
                    purchaseDate = o.optString("purchaseDate", null),
                    totalAmount = o.optString("totalAmount", null),

                    warrantyMonths = if (o.has("warrantyMonths")) o.optInt("warrantyMonths") else null,
                    warrantyExpiry = o.optString("warrantyExpiry", null),

                    emiAmount = o.optString("emiAmount", null),
                    emiTenureMonths = if (o.has("emiTenureMonths")) o.optInt("emiTenureMonths") else null,
                    emiRemainingMonths = if (o.has("emiRemainingMonths")) o.optInt("emiRemainingMonths") else null,
                    nextDueDate = o.optString("nextDueDate", null),
                    accountLast4 = o.optString("accountLast4", null),

                    issueDate = o.optString("issueDate", null),
                    expiryDate = o.optString("expiryDate", null),
                    policyNumber = o.optString("policyNumber", null),

                    rawText = o.optString("rawText", null),

                    confidence = conf
                )
            } catch (_: Exception) {
                OcrDetails()
            }
        }
    }
}
