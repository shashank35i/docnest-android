package com.docnest.app

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit




object OpenAiOcrMapper {

    // Cheap + accurate for extraction mapping
    private const val MODEL = "gpt-4o-mini"
    private const val URL = "https://api.openai.com/v1/chat/completions"

    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(50, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Token-saver snippet:
     * - head lines + tail lines + keyword-near lines.
     */
    fun buildSmartSnippet(rawText: String): String {
        val lines = rawText.replace("\u00A0", " ")
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .take(900)

        if (lines.isEmpty()) return rawText.take(8000)

        val head = lines.take(140)
        val tail = lines.takeLast(140)

        val keys = listOf(
            "grand total","total","total due","amount payable","amount paid","net amount","subtotal",
            "invoice","invoice no","invoice number","receipt","receipt no","order id","reference","utr","rrn","txn",
            "gstin","cgst","sgst","igst","hsn",
            "emi","installment","loan","tenure","due date","next due","account","a/c","loan account",
            "policy","certificate","expiry","expires","valid till","valid until","issue date",
            "fee","tuition","semester","college","university","challan","student","roll","reg no"
        )

        val hitIdx = HashSet<Int>()
        for (i in lines.indices) {
            val ln = lines[i].lowercase(Locale.US)
            if (keys.any { ln.contains(it) }) {
                for (j in (i - 2)..(i + 2)) {
                    if (j in lines.indices) hitIdx.add(j)
                }
            }
        }

        val mid = hitIdx.toList().sorted().map { lines[it] }.take(240)

        // Remove duplicates, keep order
        val out = ArrayList<String>()
        fun addAll(xs: List<String>) {
            for (x in xs) if (!out.contains(x)) out.add(x)
        }
        addAll(head); addAll(mid); addAll(tail)

        return out.joinToString("\n").take(12000)
    }

    /**
     * Calls OpenAI and returns an OcrDetails built from strict schema JSON.
     * NOTE: This expects OcrDetails.fromJson(jsonString) to exist.
     */
    fun mapToDetails(apiKey: String, snippet: String, typeHint: String?): OcrDetails? {
        return try {
            val system = """
                You extract structured fields from OCR text of Indian bills/invoices/EMI receipts/certificates.
                Output must match the JSON schema exactly.
                Rules:
                - Dates must be ISO yyyy-MM-dd when possible.
                - Amounts must be prefixed with ₹ and be the final payable/paid total (NOT GSTIN, PAN, phone, IDs).
                - For EMI: emiAmount should be the monthly installment (₹...), nextDueDate should be next due (ISO).
                - If not found, set null.
            """.trimIndent()

            val user = buildString {
                if (!typeHint.isNullOrBlank()) append("DocTypeHint: ").append(typeHint).append("\n\n")
                append("OCR_TEXT:\n").append(snippet)
            }

            val schema = JSONObject().apply {
                put("type", "object")
                put("additionalProperties", false)
                put("properties", JSONObject().apply {
                    put("docType", JSONObject().apply {
                        put("type", "string")
                        put("enum", listOf("EMI_STATEMENT","BILL_RECEIPT","COLLEGE_FEE","CERTIFICATE","GENERIC"))
                    })
                    put("seller", JSONObject().apply { put("type", listOf("string","null")) })
                    put("invoiceOrSerial", JSONObject().apply { put("type", listOf("string","null")) })
                    put("purchaseDate", JSONObject().apply { put("type", listOf("string","null")) })
                    put("totalAmount", JSONObject().apply { put("type", listOf("string","null")) })
                    put("productName", JSONObject().apply { put("type", listOf("string","null")) })

                    // EMI
                    put("emiAmount", JSONObject().apply { put("type", listOf("string","null")) })
                    put("nextDueDate", JSONObject().apply { put("type", listOf("string","null")) })
                    put("emiTenureMonths", JSONObject().apply { put("type", listOf("integer","null")) })
                    put("emiRemainingMonths", JSONObject().apply { put("type", listOf("integer","null")) })
                    put("accountLast4", JSONObject().apply { put("type", listOf("string","null")) })

                    // Certificate
                    put("policyNumber", JSONObject().apply { put("type", listOf("string","null")) })
                    put("issueDate", JSONObject().apply { put("type", listOf("string","null")) })
                    put("expiryDate", JSONObject().apply { put("type", listOf("string","null")) })

                    // Optional confidence map
                    put("confidence", JSONObject().apply {
                        put("type", "object")
                        put("additionalProperties", JSONObject().apply { put("type", "integer") })
                    })
                })
                put("required", listOf(
                    "docType",
                    "seller","invoiceOrSerial","purchaseDate","totalAmount","productName",
                    "emiAmount","nextDueDate","emiTenureMonths","emiRemainingMonths","accountLast4",
                    "policyNumber","issueDate","expiryDate",
                    "confidence"
                ))
            }

            val body = JSONObject().apply {
                put("model", MODEL)
                put("temperature", 0)
                put("max_tokens", 550)

                put("messages", org.json.JSONArray().apply {
                    put(JSONObject().apply { put("role","system"); put("content", system) })
                    put(JSONObject().apply { put("role","user"); put("content", user) })
                })

                // JSON schema response format
                put("response_format", JSONObject().apply {
                    put("type", "json_schema")
                    put("json_schema", JSONObject().apply {
                        put("name", "ocr_fields")
                        put("strict", true)
                        put("schema", schema)
                    })
                })
            }.toString()

            val req = Request.Builder()
                .url(URL)
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Content-Type", "application/json")
                .post(body.toRequestBody(JSON))
                .build()

            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val str = res.body?.string().orEmpty()
                if (str.isBlank()) return null

                val root = JSONObject(str)
                val content = root.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")

                OcrDetails.fromJson(content)
            }
        } catch (_: Exception) {
            null
        }
    }
}
