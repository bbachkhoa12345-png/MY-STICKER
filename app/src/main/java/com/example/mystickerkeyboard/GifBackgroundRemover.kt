package com.example.mystickerkeyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

object GifBackgroundRemover {

    fun isValidGif(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val header = ByteArray(6)
                val read = input.read(header)
                if (read < 6) return false
                val sig = String(header, Charsets.US_ASCII)
                sig == "GIF87a" || sig == "GIF89a"
            } ?: false
        } catch (e: Exception) {
            false
        }
    }

    fun processTransparentGif(context: Context, gifUri: Uri, outputFile: File) {
        if (!isValidGif(context, gifUri)) {
            throw IllegalArgumentException("File bạn chọn không phải ảnh động GIF!")
        }

        val bytes = context.contentResolver.openInputStream(gifUri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Không đọc được file GIF")

        @Suppress("DEPRECATION")
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IllegalStateException("Không thể giải mã file GIF này")

        if (movie.width() <= 0 || movie.height() <= 0) {
            throw IllegalStateException("Kích thước file GIF không hợp lệ")
        }

        val totalDuration = if (movie.duration() > 0) movie.duration() else 1000
        val usableDuration = totalDuration.coerceAtMost(6000)
        val targetFrameCount = (usableDuration / 90).coerceIn(10, 40)
        val frameStepMs = (usableDuration / targetFrameCount).coerceAtLeast(60)

        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundBitmap()
            .build()
        val segmenter = SubjectSegmentation.getClient(options)

        val frames = mutableListOf<Bitmap>()

        try {
            var currentTime = 0
            var frameCount = 0

            while (currentTime < usableDuration && frameCount < targetFrameCount) {
                movie.setTime(currentTime)

                val rawFrame = Bitmap.createBitmap(
                    movie.width(),
                    movie.height(),
                    Bitmap.Config.ARGB_8888
                )
                val canvas = Canvas(rawFrame)
                canvas.drawColor(Color.TRANSPARENT)
                movie.draw(canvas, 0f, 0f)

                val scaledFrame = scaleDown(rawFrame, 320)
                val inputImage = InputImage.fromBitmap(scaledFrame, 0)
                val result = Tasks.await(segmenter.process(inputImage))
                val fgBitmap = result.foregroundBitmap ?: scaledFrame

                frames.add(fgBitmap)
                currentTime += frameStepMs
                frameCount++
            }
        } finally {
            segmenter.close()
        }

        if (frames.isEmpty()) {
            throw IllegalStateException("Không trích xuất được khung hình từ GIF")
        }

        val croppedFrames = cropFramesToUnionBounds(frames)

        val encoder = AdaptiveTransparentGifEncoder()
        encoder.buildSharedPalette(croppedFrames)

        FileOutputStream(outputFile).use { fos ->
            encoder.start(fos)
            encoder.setRepeat(0)
            encoder.setDelay(frameStepMs)
            encoder.setEnableAlphaTransparency(true)

            for (frame in croppedFrames) {
                encoder.addFrame(frame)
            }
            encoder.finish()
        }
    }

    private fun cropFramesToUnionBounds(frames: List<Bitmap>): List<Bitmap> {
        val w = frames[0].width
        val h = frames[0].height
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1

        val pixels = IntArray(w * h)
        for (frame in frames) {
            frame.getPixels(pixels, 0, w, 0, 0, w, h)
            for (y in 0 until h) {
                val rowOffset = y * w
                for (x in 0 until w) {
                    if (Color.alpha(pixels[rowOffset + x]) > 25) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
        }

        if (maxX < minX || maxY < minY) return frames

        val pad = (maxOf(maxX - minX + 1, maxY - minY + 1) * 0.04f).toInt().coerceIn(4, 14)
        val safeMinX = (minX - pad).coerceAtLeast(0)
        val safeMinY = (minY - pad).coerceAtLeast(0)
        val safeMaxX = (maxX + pad).coerceAtMost(w - 1)
        val safeMaxY = (maxY + pad).coerceAtMost(h - 1)

        val cropW = (safeMaxX - safeMinX + 1).coerceAtLeast(1)
        val cropH = (safeMaxY - safeMinY + 1).coerceAtLeast(1)
        return frames.map { Bitmap.createBitmap(it, safeMinX, safeMinY, cropW, cropH) }
    }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = w.toFloat() / h.toFloat()
        val newW = if (w > h) maxDim else (maxDim * ratio).toInt().coerceAtLeast(1)
        val newH = if (h >= w) maxDim else (maxDim / ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    private class AdaptiveTransparentGifEncoder {
        private var out: OutputStream? = null
        private var width = 0
        private var height = 0
        private var delay = 10
        private var repeat = 0
        private var enableAlphaTransparency = false
        private val transIndex = 0
        private var started = false
        private var firstFrame = true
        private lateinit var indexedPixels: ByteArray
        private val colorTab = ByteArray(256 * 3)
        private var paletteSize = 0
        private val paletteR = IntArray(256)
        private val paletteG = IntArray(256)
        private val paletteB = IntArray(256)

        fun setDelay(ms: Int) { delay = ms / 10 }
        fun setRepeat(iter: Int) { repeat = iter }
        fun setEnableAlphaTransparency(enable: Boolean) { enableAlphaTransparency = enable }

        fun buildSharedPalette(frames: List<Bitmap>) {
            val hist = IntArray(32768)
            val sumR = LongArray(32768)
            val sumG = LongArray(32768)
            val sumB = LongArray(32768)

            for (frame in frames) {
                val w = frame.width
                val h = frame.height
                val px = IntArray(w * h)
                frame.getPixels(px, 0, w, 0, 0, w, h)
                for (c in px) {
                    if (Color.alpha(c) < 80) continue
                    val r = Color.red(c)
                    val g = Color.green(c)
                    val b = Color.blue(c)
                    val bin = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
                    hist[bin]++
                    sumR[bin] += r.toLong()
                    sumG[bin] += g.toLong()
                    sumB[bin] += b.toLong()
                }
            }

            val topBins = (0 until 32768)
                .filter { hist[it] > 0 }
                .sortedByDescending { hist[it] }
                .take(255)

            paletteSize = topBins.size
            for ((i, bin) in topBins.withIndex()) {
                val idx = i + 1
                val count = hist[bin].coerceAtLeast(1)
                val r = (sumR[bin] / count).toInt().coerceIn(0, 255)
                val g = (sumG[bin] / count).toInt().coerceIn(0, 255)
                val b = (sumB[bin] / count).toInt().coerceIn(0, 255)
                paletteR[idx] = r
                paletteG[idx] = g
                paletteB[idx] = b
                colorTab[idx * 3] = r.toByte()
                colorTab[idx * 3 + 1] = g.toByte()
                colorTab[idx * 3 + 2] = b.toByte()
            }
        }

        fun start(os: OutputStream): Boolean {
            out = os
            return try {
                writeString("GIF89a")
                started = true
                true
            } catch (e: Exception) {
                false
            }
        }

        fun addFrame(im: Bitmap): Boolean {
            if (!started) return false
            return try {
                if (firstFrame) {
                    width = im.width
                    height = im.height
                    writeLSD()
                    writeNetscapeExt()
                }
                analyzePixels(im)
                if (firstFrame) {
                    writePalette()
                }
                writeGraphicCtrlExt()
                writeImageDesc()
                writePixels()
                firstFrame = false
                true
            } catch (e: Exception) {
                false
            }
        }

        fun finish(): Boolean {
            if (!started) return false
            started = false
            return try {
                out?.write(0x3b)
                out?.flush()
                true
            } catch (e: Exception) {
                false
            }
        }

        private fun analyzePixels(im: Bitmap) {
            val pixels = IntArray(width * height)
            im.getPixels(pixels, 0, width, 0, 0, width, height)
            indexedPixels = ByteArray(width * height)
            val cache = HashMap<Int, Byte>(512)

            for (i in pixels.indices) {
                val c = pixels[i]
                if (enableAlphaTransparency && Color.alpha(c) < 80) {
                    indexedPixels[i] = transIndex.toByte()
                } else if (paletteSize == 0) {
                    indexedPixels[i] = 1
                } else {
                    val r = Color.red(c)
                    val g = Color.green(c)
                    val b = Color.blue(c)
                    val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
                    val cached = cache[key]
                    if (cached != null) {
                        indexedPixels[i] = cached
                    } else {
                        var bestIdx = 1
                        var bestDist = Int.MAX_VALUE
                        for (idx in 1..paletteSize) {
                            val dr = r - paletteR[idx]
                            val dg = g - paletteG[idx]
                            val db = b - paletteB[idx]
                            val dist = dr * dr + dg * dg + db * db
                            if (dist < bestDist) {
                                bestDist = dist
                                bestIdx = idx
                                if (dist == 0) break
                            }
                        }
                        val bIdx = bestIdx.toByte()
                        cache[key] = bIdx
                        indexedPixels[i] = bIdx
                    }
                }
            }
        }

        private fun writeLSD() {
            writeShort(width)
            writeShort(height)
            out?.write(0x80 or 0x70 or 0x07)
            out?.write(0)
            out?.write(0)
        }

        private fun writeNetscapeExt() {
            out?.write(0x21)
            out?.write(0xff)
            out?.write(11)
            writeString("NETSCAPE2.0")
            out?.write(3)
            out?.write(1)
            writeShort(repeat)
            out?.write(0)
        }

        private fun writePalette() {
            out?.write(colorTab, 0, colorTab.size)
        }

        private fun writeGraphicCtrlExt() {
            out?.write(0x21)
            out?.write(0xf9)
            out?.write(4)
            val disp = if (enableAlphaTransparency) 2 else 0
            val transp = if (enableAlphaTransparency) 1 else 0
            out?.write((disp shl 2) or transp)
            writeShort(delay)
            out?.write(transIndex)
            out?.write(0)
        }

        private fun writeImageDesc() {
            out?.write(0x2c)
            writeShort(0)
            writeShort(0)
            writeShort(width)
            writeShort(height)
            out?.write(0)
        }

        private fun writePixels() {
            val encoder = LZWEncoder(width, height, indexedPixels, 8)
            encoder.encode(out!!)
        }

        private fun writeShort(value: Int) {
            out?.write(value and 0xff)
            out?.write((value shr 8) and 0xff)
        }

        private fun writeString(s: String) {
            for (c in s) out?.write(c.code)
        }
    }

    private class LZWEncoder(
        private val imgW: Int,
        private val imgH: Int,
        private val pixAry: ByteArray,
        private val initCodeSize: Int
    ) {
        private var remaining = 0
        private var curPixel = 0
        private var nBits = 0
        private var maxbits = 12
        private var maxcode = 0
        private var maxmaxcode = 1 shl 12
        private val htab = IntArray(5003)
        private val codetab = IntArray(5003)
        private var hsize = 5003
        private var freeEnt = 0
        private var clearFlg = false
        private var gInitBits = 0
        private var clearCode = 0
        private var eofCode = 0
        private var curAccum = 0
        private var curBits = 0
        private val masks = intArrayOf(
            0x0000, 0x0001, 0x0003, 0x0007, 0x000F, 0x001F, 0x003F, 0x007F, 0x00FF,
            0x01FF, 0x03FF, 0x07FF, 0x0FFF, 0x1FFF, 0x3FFF, 0x7FFF, 0xFFFF
        )
        private var aCount = 0
        private val accum = ByteArray(256)

        fun encode(os: OutputStream) {
            os.write(initCodeSize)
            remaining = imgW * imgH
            curPixel = 0
            compress(initCodeSize + 1, os)
            os.write(0)
        }

        private fun compress(initBits: Int, outs: OutputStream) {
            gInitBits = initBits
            clearFlg = false
            nBits = gInitBits
            maxcode = (1 shl nBits) - 1
            clearCode = 1 shl (initBits - 1)
            eofCode = clearCode + 1
            freeEnt = clearCode + 2
            aCount = 0

            var ent = nextPixel()
            var hshift = 0
            var fcode = hsize
            while (fcode < 65536) { hshift++; fcode *= 2 }
            hshift = 8 - hshift
            htab.fill(-1)
            output(clearCode, outs)

            var c: Int
            outer@ while (nextPixel().also { c = it } != -1) {
                fcode = (c shl maxbits) + ent
                var i = (c shl hshift) xor ent
                if (htab[i] == fcode) {
                    ent = codetab[i]
                    continue
                } else if (htab[i] >= 0) {
                    var disp = hsize - i
                    if (i == 0) disp = 1
                    do {
                        i -= disp
                        if (i < 0) i += hsize
                        if (htab[i] == fcode) {
                            ent = codetab[i]
                            continue@outer
                        }
                    } while (htab[i] >= 0)
                }
                output(ent, outs)
                ent = c
                if (freeEnt < maxmaxcode) {
                    codetab[i] = freeEnt++
                    htab[i] = fcode
                } else {
                    htab.fill(-1)
                    freeEnt = clearCode + 2
                    clearFlg = true
                    output(clearCode, outs)
                }
            }
            output(ent, outs)
            output(eofCode, outs)
        }

        private fun nextPixel(): Int {
            if (remaining == 0) return -1
            --remaining
            return pixAry[curPixel++].toInt() and 0xff
        }

        private fun output(code: Int, outs: OutputStream) {
            curAccum = curAccum and masks[curBits]
            if (curBits > 0) curAccum = curAccum or (code shl curBits) else curAccum = code
            curBits += nBits
            while (curBits >= 8) {
                charOut((curAccum and 0xff).toByte(), outs)
                curAccum = curAccum shr 8
                curBits -= 8
            }
            if (freeEnt > maxcode || clearFlg) {
                if (clearFlg) {
                    nBits = gInitBits
                    maxcode = (1 shl nBits) - 1
                    clearFlg = false
                } else {
                    ++nBits
                    maxcode = if (nBits == maxbits) maxmaxcode else (1 shl nBits) - 1
                }
            }
            if (code == eofCode) {
                while (curBits > 0) {
                    charOut((curAccum and 0xff).toByte(), outs)
                    curAccum = curAccum shr 8
                    curBits -= 8
                }
                flushChar(outs)
            }
        }

        private fun charOut(c: Byte, outs: OutputStream) {
            accum[aCount++] = c
            if (aCount >= 254) flushChar(outs)
        }

        private fun flushChar(outs: OutputStream) {
            if (aCount > 0) {
                outs.write(aCount)
                outs.write(accum, 0, aCount)
                aCount = 0
            }
        }
    }
}