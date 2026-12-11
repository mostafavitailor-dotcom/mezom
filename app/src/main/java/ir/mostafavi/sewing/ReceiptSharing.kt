package ir.mostafavi.sewing

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/** Creates a Persian/RTL PDF receipt and shares it through Android Sharesheet. */
fun shareReceiptPdf(context: Context, subject: String, receiptText: String) {
    try {
        val directory = File(context.cacheDir, "shared_receipts").apply { mkdirs() }
        val safeName = subject.replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(50).ifBlank { "receipt" }
        val output = File(directory, "$safeName-${System.currentTimeMillis()}.pdf")
        val pageWidth = 595
        val pageHeight = 842
        val margin = 42f
        val bodyWidth = (pageWidth - margin * 2).toInt()
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 15f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 22f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val layout = StaticLayout.Builder.obtain(receiptText, 0, receiptText.length, bodyPaint, bodyWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setIncludePad(true)
            .setLineSpacing(8f, 1.15f)
            .build()
        val contentTop = 112f
        val contentHeight = 670f
        val pageCount = maxOf(1, kotlin.math.ceil(layout.height / contentHeight).toInt())
        val document = PdfDocument()
        try {
            for (pageIndex in 0 until pageCount) {
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex + 1).create()
                val page = document.startPage(pageInfo)
                val canvas = page.canvas
                if (pageIndex == 0) {
                    canvas.drawText("مزون مصطفوی", pageWidth / 2f - 58f, 48f, titlePaint)
                    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.LTGRAY
                        strokeWidth = 1f
                    }
                    canvas.drawLine(margin, 68f, pageWidth - margin, 68f, linePaint)
                }
                canvas.save()
                canvas.translate(margin, contentTop - pageIndex * contentHeight)
                layout.draw(canvas)
                canvas.restore()
                document.finishPage(page)
            }
            FileOutputStream(output).use { document.writeTo(it) }
        } finally {
            document.close()
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", output)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "رسید PDF", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "ارسال فایل PDF رسید"))
    } catch (error: Exception) {
        Toast.makeText(context, "ساخت یا ارسال رسید PDF انجام نشد: ${error.localizedMessage ?: "خطای نامشخص"}", Toast.LENGTH_LONG).show()
    }
}
