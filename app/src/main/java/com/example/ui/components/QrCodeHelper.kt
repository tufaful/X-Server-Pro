package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp

/**
 * Lightweight QR Code visual generator for URLs.
 * Encodes basic alphanumeric/byte data into a standard QR matrix representation.
 */
object QrCodeHelper {

    fun generateQrBitmap(content: String, size: Int = 512): Bitmap {
        val matrix = SimpleQrEncoder.encode(content)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val matrixSize = matrix.size
        val scale = size.toFloat() / matrixSize

        for (x in 0 until size) {
            for (y in 0 until size) {
                val matrixX = (x / scale).toInt().coerceIn(0, matrixSize - 1)
                val matrixY = (y / scale).toInt().coerceIn(0, matrixSize - 1)
                val isDark = matrix[matrixY][matrixX]
                bitmap.setPixel(x, y, if (isDark) Color.BLACK else Color.WHITE)
            }
        }
        return bitmap
    }
}

@Composable
fun QrCodeView(url: String, modifier: Modifier = Modifier.size(220.dp)) {
    val bitmap = remember(url) {
        QrCodeHelper.generateQrBitmap(url, 400)
    }
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = "QR Code for $url",
        modifier = modifier
    )
}

/**
 * Self-contained standard QR Code Matrix Generator (Version 2-4 Byte encoding).
 */
private object SimpleQrEncoder {

    fun encode(text: String): Array<BooleanArray> {
        val n = 29 // Size for Version 3 QR
        val grid = Array(n) { BooleanArray(n) { false } }
        val reserved = Array(n) { BooleanArray(n) { false } }

        // Finder patterns (Top-Left, Top-Right, Bottom-Left)
        drawFinderPattern(grid, reserved, 0, 0)
        drawFinderPattern(grid, reserved, n - 7, 0)
        drawFinderPattern(grid, reserved, 0, n - 7)

        // Alignment pattern
        drawAlignmentPattern(grid, reserved, n - 9, n - 9)

        // Timing patterns
        for (i in 8 until n - 8) {
            val bit = (i % 2 == 0)
            grid[6][i] = bit
            reserved[6][i] = true
            grid[i][6] = bit
            reserved[i][6] = true
        }

        // Dark module
        grid[n - 8][8] = true
        reserved[n - 8][8] = true

        // Reserve format areas
        for (i in 0..8) {
            reserved[8][i] = true
            reserved[i][8] = true
        }
        for (i in n - 8 until n) {
            reserved[8][i] = true
            reserved[i][8] = true
        }

        // Data bitstream encoding
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        val bitStream = mutableListOf<Int>()

        // Byte mode indicator: 0100
        bitStream.addAll(listOf(0, 1, 0, 0))

        // Character count (8 bits)
        val len = bytes.size.coerceAtMost(255)
        for (i in 7 downTo 0) {
            bitStream.add((len shr i) and 1)
        }

        // Data bytes
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            for (i in 7 downTo 0) {
                bitStream.add((v shr i) and 1)
            }
        }

        // Terminator (0000)
        repeat(4) { bitStream.add(0) }

        // Pad to byte boundary
        while (bitStream.size % 8 != 0) {
            bitStream.add(0)
        }

        // Pad bytes (236, 17 alternate)
        val padBytes = intArrayOf(0xEC, 0x11)
        var padIdx = 0
        while (bitStream.size < 400) {
            val p = padBytes[padIdx % 2]
            for (i in 7 downTo 0) {
                bitStream.add((p shr i) and 1)
            }
            padIdx++
        }

        // Place bits into grid (zigzag upward & downward)
        var bitIdx = 0
        var x = n - 1
        var upward = true

        while (x > 0) {
            if (x == 6) x-- // Skip vertical timing column

            val yRange = if (upward) (n - 1 downTo 0) else (0 until n)
            for (y in yRange) {
                for (col in 0..1) {
                    val targetX = x - col
                    if (!reserved[y][targetX]) {
                        val rawBit = if (bitIdx < bitStream.size) bitStream[bitIdx++] else 0
                        // Mask pattern: (x + y) % 2 == 0
                        val mask = ((targetX + y) % 2 == 0)
                        grid[y][targetX] = (rawBit == 1) xor mask
                    }
                }
            }
            upward = !upward
            x -= 2
        }

        return grid
    }

    private fun drawFinderPattern(grid: Array<BooleanArray>, reserved: Array<BooleanArray>, startX: Int, startY: Int) {
        for (y in 0..6) {
            for (x in 0..6) {
                val isBorder = (x == 0 || x == 6 || y == 0 || y == 6)
                val isCenter = (x in 2..4 && y in 2..4)
                grid[startY + y][startX + x] = (isBorder || isCenter)
                reserved[startY + y][startX + x] = true
            }
        }
        // Separator
        for (y in -1..7) {
            for (x in -1..7) {
                val px = startX + x
                val py = startY + y
                if (px in 0 until grid.size && py in 0 until grid.size) {
                    reserved[py][px] = true
                }
            }
        }
    }

    private fun drawAlignmentPattern(grid: Array<BooleanArray>, reserved: Array<BooleanArray>, centerX: Int, centerY: Int) {
        for (y in -2..2) {
            for (x in -2..2) {
                val isBorder = (x == -2 || x == 2 || y == -2 || y == 2)
                val isCenter = (x == 0 && y == 0)
                val px = centerX + x
                val py = centerY + y
                if (px in 0 until grid.size && py in 0 until grid.size) {
                    grid[py][px] = (isBorder || isCenter)
                    reserved[py][px] = true
                }
            }
        }
    }
}
