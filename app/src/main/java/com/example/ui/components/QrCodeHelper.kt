package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Standards-compliant ISO/IEC 18004 QR Code generator backed by ZXing.
 */
object QrCodeHelper {

    fun generateQrBitmap(content: String, size: Int = 512): Bitmap {
        val targetSize = size.coerceAtLeast(128)
        val safeContent = content.ifBlank { "http://localhost" }
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 2
        )

        val bitMatrix = QRCodeWriter().encode(
            safeContent,
            BarcodeFormat.QR_CODE,
            targetSize,
            targetSize,
            hints
        )

        val width = bitMatrix.width
        val height = bitMatrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                pixels[rowOffset + x] = if (bitMatrix[x, y]) Color.BLACK else Color.WHITE
            }
        }

        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }
}

@Composable
fun QrCodeView(url: String, modifier: Modifier = Modifier.size(220.dp)) {
    val bitmap = remember(url) {
        QrCodeHelper.generateQrBitmap(url, 512)
    }
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = "QR Code for $url",
        filterQuality = FilterQuality.None,
        modifier = modifier
    )
}
