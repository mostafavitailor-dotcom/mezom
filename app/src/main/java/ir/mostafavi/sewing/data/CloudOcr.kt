package ir.mostafavi.sewing.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Persian-capable OCR through Google Cloud Vision. Requires the user's own API key. */
object CloudOcr {
    suspend fun recognize(context: Context, imageUri: Uri, apiKey: String): String = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "کلید API وارد نشده است." }
        val bytes = context.contentResolver.openInputStream(imageUri)?.use { it.readBytes() }
            ?: error("خواندن تصویر ممکن نیست.")
        require(bytes.size <= 10 * 1024 * 1024) { "حجم تصویر بیشتر از ۱۰ مگابایت است." }
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val image = JSONObject().put("content", encoded)
        val feature = JSONObject().put("type", "DOCUMENT_TEXT_DETECTION")
        val contextJson = JSONObject().put("languageHints", org.json.JSONArray().put("fa").put("en"))
        val request = JSONObject().put("requests", org.json.JSONArray().put(
            JSONObject().put("image", image).put("features", org.json.JSONArray().put(feature)).put("imageContext", contextJson)
        ))
        val connection = (URL("https://vision.googleapis.com/v1/images:annotate?key=$apiKey").openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(request.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val response = requireNotNull(stream) { "پاسخی از سرویس تشخیص متن دریافت نشد." }.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(response)
            if (connection.responseCode !in 200..299) {
                val message = root.optJSONArray("error")?.optJSONObject(0)?.optString("message")
                    ?: root.optJSONObject("error")?.optString("message")
                    ?: "خطا در سرویس تشخیص متن (${connection.responseCode})"
                error(message)
            }
            val result = root.optJSONArray("responses")?.optJSONObject(0)
            val apiError = result?.optJSONObject("error")?.optString("message")
            if (!apiError.isNullOrBlank()) error(apiError)
            result?.optJSONObject("fullTextAnnotation")?.optString("text")
                ?.takeIf { it.isNotBlank() } ?: "متنی در تصویر تشخیص داده نشد."
        } finally { connection.disconnect() }
    }
}
