package com.example.mystickerkeyboard

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.load
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private enum class PickAction {
        IMAGE_REMOVE_BG,
        IMAGE_KEEP_BG,
        GIF_REMOVE_BG,
        GIF_KEEP_BG
    }

    private var currentAction = PickAction.IMAGE_REMOVE_BG
    private lateinit var tvSetupStatus: TextView
    private lateinit var layoutLoading: LinearLayout
    private lateinit var tvLoadingStatus: TextView
    private lateinit var tvEmptyMain: TextView
    private lateinit var adapter: StickerAdapter

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { handleSelectedMedia(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        @Suppress("DEPRECATION")
        window.statusBarColor = Color.parseColor("#F8FAFC")
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true

        tvSetupStatus = findViewById(R.id.tvSetupStatus)
        layoutLoading = findViewById(R.id.layoutLoading)
        tvLoadingStatus = findViewById(R.id.tvLoadingStatus)
        tvEmptyMain = findViewById(R.id.tvEmptyMain)

        val btnEnableKeyboard: Button = findViewById(R.id.btnEnableKeyboard)
        val btnSelectKeyboard: Button = findViewById(R.id.btnSelectKeyboard)
        val tvXiaomiTip: TextView = findViewById(R.id.tvXiaomiTip)
        val btnImageRemoveBg: Button = findViewById(R.id.btnImageRemoveBg)
        val btnImageKeepBg: Button = findViewById(R.id.btnImageKeepBg)
        val btnGifRemoveBg: Button = findViewById(R.id.btnGifRemoveBg)
        val btnGifKeepBg: Button = findViewById(R.id.btnGifKeepBg)
        val rvMainStickers: RecyclerView = findViewById(R.id.rvMainStickers)

        btnEnableKeyboard.setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }

        btnSelectKeyboard.setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        tvXiaomiTip.setOnClickListener {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
            startActivity(intent)
        }

        btnImageRemoveBg.setOnClickListener {
            currentAction = PickAction.IMAGE_REMOVE_BG
            pickMediaLauncher.launch("image/*")
        }

        btnImageKeepBg.setOnClickListener {
            currentAction = PickAction.IMAGE_KEEP_BG
            pickMediaLauncher.launch("image/*")
        }

        btnGifRemoveBg.setOnClickListener {
            currentAction = PickAction.GIF_REMOVE_BG
            pickMediaLauncher.launch("image/gif")
        }

        btnGifKeepBg.setOnClickListener {
            currentAction = PickAction.GIF_KEEP_BG
            pickMediaLauncher.launch("image/gif")
        }

        adapter = StickerAdapter(
            stickerFiles = emptyList(),
            onStickerClick = { file -> showPreviewDialog(file) },
            onStickerLongClick = { file -> deleteStickerFile(file) }
        )
        rvMainStickers.layoutManager = GridLayoutManager(this, 4)
        rvMainStickers.adapter = adapter

        refreshStickerList()
    }

    override fun onResume() {
        super.onResume()
        updateKeyboardSetupStatus()
    }

    private fun updateKeyboardSetupStatus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val isEnabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val defaultIme = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val isSelected = defaultIme?.startsWith(packageName) == true

        when {
            isEnabled && isSelected -> {
                tvSetupStatus.text = "✅ Bàn phím đã sẵn sàng!"
                tvSetupStatus.setTextColor(Color.parseColor("#16A34A"))
            }
            isEnabled -> {
                tvSetupStatus.text = "👉 Đã bật! Hãy bấm '2. Chọn'"
                tvSetupStatus.setTextColor(Color.parseColor("#2563EB"))
            }
            else -> {
                tvSetupStatus.text = "⚠️ Bấm '1. Bật' để kích hoạt"
                tvSetupStatus.setTextColor(Color.parseColor("#DC2626"))
            }
        }
    }

    private fun showPreviewDialog(file: File) {
        val previewImage = ImageView(this).apply {
            setPadding(32, 32, 32, 32)
            adjustViewBounds = true
            maxHeight = 600
        }
        val loader = ImageLoader.Builder(this)
            .components {
                if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory())
                else add(GifDecoder.Factory())
            }
            .build()
        previewImage.load(file, loader)

        AlertDialog.Builder(this)
            .setTitle(if (file.extension.equals("gif", true)) "Xem trước GIF" else "Xem trước Sticker")
            .setView(previewImage)
            .setPositiveButton("Đóng", null)
            .setNegativeButton("🗑️ Xóa") { _, _ ->
                deleteStickerFile(file)
            }
            .show()
    }

    private fun deleteStickerFile(file: File) {
        if (file.delete()) {
            Toast.makeText(this, "Đã xóa!", Toast.LENGTH_SHORT).show()
            refreshStickerList()
        }
    }

    private fun handleSelectedMedia(uri: Uri) {
        when (currentAction) {
            PickAction.IMAGE_REMOVE_BG -> processImageRemoveBg(uri)
            PickAction.IMAGE_KEEP_BG -> processImageKeepBg(uri)
            PickAction.GIF_REMOVE_BG -> processGifRemoveBg(uri)
            PickAction.GIF_KEEP_BG -> processGifKeepBg(uri)
        }
    }

    private fun processImageRemoveBg(uri: Uri) {
        showLoading("Đang tách nền & cắt sát viền ảnh...")
        try {
            val originalBitmap = uriToBitmapSafe(uri, 1024)
            val inputImage = InputImage.fromBitmap(originalBitmap, 0)
            val options = SubjectSegmenterOptions.Builder().enableForegroundBitmap().build()
            val segmenter = SubjectSegmentation.getClient(options)

            segmenter.process(inputImage)
                .addOnSuccessListener { result ->
                    val fg = result.foregroundBitmap
                    if (fg != null) {
                        val cropped = cropTransparentBounds(fg)
                        val scaled = scaleBitmapDown(cropped, 512)
                        savePngFile(scaled, "sticker_nobg")
                        refreshStickerList()
                        Toast.makeText(this, "Đã tạo Sticker tách nền!", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "Không nhận diện được chủ thể!", Toast.LENGTH_SHORT).show()
                    }
                    segmenter.close()
                    hideLoading()
                }
                .addOnFailureListener { e ->
                    segmenter.close()
                    hideLoading()
                    val msg = if (e.message?.contains("optional module", ignoreCase = true) == true) {
                        "Google đang tải gói AI tách nền (~10MB cho lần đầu). Hãy bật mạng và thử lại sau 10 giây nhé!"
                    } else {
                        "Lỗi tách nền: ${e.message}"
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
        } catch (e: Exception) {
            hideLoading()
            Toast.makeText(this, "Lỗi đọc ảnh: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun processImageKeepBg(uri: Uri) {
        showLoading("Đang lưu ảnh nguyên bản...")
        try {
            val originalBitmap = uriToBitmapSafe(uri, 1024)
            val scaled = scaleBitmapDown(originalBitmap, 512)
            savePngFile(scaled, "sticker_fullbg")
            refreshStickerList()
            Toast.makeText(this, "Đã thêm Ảnh giữ nguyên nền!", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Lỗi lưu ảnh: ${e.message}", Toast.LENGTH_SHORT).show()
        } finally {
            hideLoading()
        }
    }

    private fun processGifKeepBg(uri: Uri) {
        if (!GifBackgroundRemover.isValidGif(this, uri)) {
            Toast.makeText(this, "File bạn chọn không phải ảnh động GIF!", Toast.LENGTH_SHORT).show()
            return
        }
        showLoading("Đang lưu GIF nguyên bản...")
        try {
            val dir = getStickerDir()
            val destFile = File(dir, "gif_fullbg_${System.currentTimeMillis()}.gif")
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output -> input.copyTo(output) }
            }
            refreshStickerList()
            Toast.makeText(this, "Đã thêm GIF giữ nguyên nền!", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Lỗi lưu GIF: ${e.message}", Toast.LENGTH_SHORT).show()
        } finally {
            hideLoading()
        }
    }

    private fun processGifRemoveBg(uri: Uri) {
        showLoading("AI đang tách nền & cắt viền GIF (vui lòng đợi vài giây)...")
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val dir = getStickerDir()
                val destFile = File(dir, "gif_nobg_${System.currentTimeMillis()}.gif")
                GifBackgroundRemover.processTransparentGif(this@MainActivity, uri, destFile)
                withContext(Dispatchers.Main) {
                    hideLoading()
                    refreshStickerList()
                    Toast.makeText(this@MainActivity, "Đã tạo GIF tách nền động!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    hideLoading()
                    val msg = if (e.message?.contains("optional module", ignoreCase = true) == true) {
                        "Google đang tải gói AI tách nền (~10MB cho lần đầu). Hãy bật mạng và thử lại sau 10 giây nhé!"
                    } else {
                        "Lỗi tách nền GIF: ${e.message}"
                    }
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showLoading(msg: String) {
        tvLoadingStatus.text = msg
        layoutLoading.visibility = View.VISIBLE
    }

    private fun hideLoading() {
        layoutLoading.visibility = View.GONE
    }

    private fun cropTransparentBounds(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                if (Color.alpha(pixels[rowOffset + x]) > 15) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return source

        val pad = (maxOf(maxX - minX + 1, maxY - minY + 1) * 0.04f).toInt().coerceIn(6, 20)
        val safeMinX = (minX - pad).coerceAtLeast(0)
        val safeMinY = (minY - pad).coerceAtLeast(0)
        val safeMaxX = (maxX + pad).coerceAtMost(width - 1)
        val safeMaxY = (maxY + pad).coerceAtMost(height - 1)

        return Bitmap.createBitmap(
            source,
            safeMinX,
            safeMinY,
            safeMaxX - safeMinX + 1,
            safeMaxY - safeMinY + 1
        )
    }

    private fun uriToBitmapSafe(uri: Uri, maxDim: Int): Bitmap {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                if (w > maxDim || h > maxDim) {
                    val ratio = w.toFloat() / h.toFloat()
                    val targetW = if (w > h) maxDim else (maxDim * ratio).toInt().coerceAtLeast(1)
                    val targetH = if (h >= w) maxDim else (maxDim / ratio).toInt().coerceAtLeast(1)
                    decoder.setTargetSize(targetW, targetH)
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
            }
        } else {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            var sampleSize = 1
            while (boundsOpts.outWidth / sampleSize > maxDim || boundsOpts.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                ?: throw IllegalStateException("Không mở được ảnh")
        }
    }

    private fun scaleBitmapDown(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDimension && h <= maxDimension) return bitmap
        val ratio = w.toFloat() / h.toFloat()
        val newW = if (w > h) maxDimension else (maxDimension * ratio).toInt().coerceAtLeast(1)
        val newH = if (h >= w) maxDimension else (maxDimension / ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    private fun getStickerDir(): File {
        val dir = File(filesDir, "stickers")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun savePngFile(bitmap: Bitmap, prefix: String) {
        val file = File(getStickerDir(), "${prefix}_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
    }

    private fun loadSavedStickers(): List<File> {
        return getStickerDir().listFiles()
            ?.filter { it.extension.lowercase() in listOf("png", "gif", "webp") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    private fun refreshStickerList() {
        val list = loadSavedStickers()
        adapter.updateData(list)
        tvEmptyMain.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }
}