package com.example.mystickerkeyboard

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

class StickerKeyboardService : InputMethodService() {

    private var adapter: StickerAdapter? = null
    private lateinit var btnTabKeyboard: Button
    private lateinit var btnTabSticker: Button
    private lateinit var containerQwerty: LinearLayout
    private lateinit var containerStickerGrid: FrameLayout
    private lateinit var rvKeyboardStickers: RecyclerView
    private lateinit var tvEmptyKeyboard: TextView
    private lateinit var tvKeyboardStatus: TextView
    private lateinit var btnInputMode: Button

    private var currentInputMode = VietnameseImeEngine.InputMode.VI_TELEX
    private var shiftState = 0
    private var lastShiftClickTime = 0L
    private var isSymbols = false

    private val composingWord = StringBuilder()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val statusClearRunnable = Runnable {
        tvKeyboardStatus.text = ""
    }

    private val deleteRepeatRunnable = object : Runnable {
        override fun run() {
            performBackspace()
            mainHandler.postDelayed(this, 55L)
        }
    }

    override fun onCreateInputView(): View {
        val themedContext = ContextThemeWrapper(
            this,
            com.google.android.material.R.style.Theme_Material3_Light_NoActionBar
        )
        val view = LayoutInflater.from(themedContext).inflate(R.layout.keyboard_view, null)

        btnTabKeyboard = view.findViewById(R.id.btnTabKeyboard)
        btnTabSticker = view.findViewById(R.id.btnTabSticker)
        val btnSwitchKeyboard: Button = view.findViewById(R.id.btnSwitchKeyboard)
        btnInputMode = view.findViewById(R.id.btnInputMode)
        tvKeyboardStatus = view.findViewById(R.id.tvKeyboardStatus)
        containerQwerty = view.findViewById(R.id.containerQwerty)
        containerStickerGrid = view.findViewById(R.id.containerStickerGrid)
        rvKeyboardStickers = view.findViewById(R.id.rvKeyboardStickers)
        tvEmptyKeyboard = view.findViewById(R.id.tvEmptyKeyboard)

        btnTabKeyboard.setOnClickListener {
            switchTab(isStickerTab = false)
        }

        btnTabSticker.setOnClickListener {
            commitCurrentComposingWord()
            refreshKeyboardStickers()
            switchTab(isStickerTab = true)
        }

        btnSwitchKeyboard.setOnClickListener {
            commitCurrentComposingWord()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        btnInputMode.setOnClickListener {
            commitCurrentComposingWord()
            currentInputMode = when (currentInputMode) {
                VietnameseImeEngine.InputMode.VI_TELEX -> VietnameseImeEngine.InputMode.VI_VNI
                VietnameseImeEngine.InputMode.VI_VNI -> VietnameseImeEngine.InputMode.ENGLISH
                VietnameseImeEngine.InputMode.ENGLISH -> VietnameseImeEngine.InputMode.VI_TELEX
            }
            btnInputMode.text = currentInputMode.label
            buildQwertyLayout()
        }

        switchTab(isStickerTab = false)
        buildQwertyLayout()

        adapter = StickerAdapter(
            stickerFiles = emptyList(),
            onStickerClick = { file -> sendStickerToChat(file) }
        )
        rvKeyboardStickers.layoutManager = GridLayoutManager(this, 4)
        rvKeyboardStickers.adapter = adapter
        refreshKeyboardStickers()

        return view
    }

    private fun switchTab(isStickerTab: Boolean) {
        if (isStickerTab) {
            containerQwerty.visibility = View.GONE
            containerStickerGrid.visibility = View.VISIBLE
            btnInputMode.visibility = View.GONE
            btnTabSticker.setBackgroundColor(Color.parseColor("#DBEAFE"))
            btnTabSticker.setTextColor(Color.parseColor("#1D4ED8"))
            btnTabKeyboard.setBackgroundColor(Color.TRANSPARENT)
            btnTabKeyboard.setTextColor(Color.parseColor("#475569"))
        } else {
            containerQwerty.visibility = View.VISIBLE
            containerStickerGrid.visibility = View.GONE
            btnInputMode.visibility = View.VISIBLE
            btnTabKeyboard.setBackgroundColor(Color.parseColor("#DBEAFE"))
            btnTabKeyboard.setTextColor(Color.parseColor("#1D4ED8"))
            btnTabSticker.setBackgroundColor(Color.TRANSPARENT)
            btnTabSticker.setTextColor(Color.parseColor("#475569"))
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        composingWord.clear()
        refreshKeyboardStickers()
        checkAndApplyAutoCapitalize()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (composingWord.isNotEmpty() && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            composingWord.clear()
            currentInputConnection?.finishComposingText()
        }
    }

    override fun onFinishInput() {
        super.onFinishInput()
        mainHandler.removeCallbacks(deleteRepeatRunnable)
        mainHandler.removeCallbacks(statusClearRunnable)
        composingWord.clear()
    }

    private fun checkAndApplyAutoCapitalize() {
        if (shiftState == 2 || isSymbols) return
        val editorInfo = currentInputEditorInfo ?: return
        val inputType = editorInfo.inputType
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        if (variation in listOf(
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_URI,
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            )
        ) {
            return
        }

        val ic = currentInputConnection ?: return
        val textBefore = ic.getTextBeforeCursor(10, 0)?.toString() ?: ""
        val shouldCap = textBefore.isEmpty() ||
                textBefore.endsWith("\n") ||
                textBefore.trimEnd().let { trimmed ->
                    trimmed.isNotEmpty() &&
                            textBefore.last() == ' ' &&
                            trimmed.last() in listOf('.', '!', '?')
                }

        val targetShift = if (shouldCap) 1 else 0
        if (shiftState != targetShift) {
            shiftState = targetShift
            if (::containerQwerty.isInitialized) {
                buildQwertyLayout()
            }
        }
    }

    private fun refreshKeyboardStickers() {
        val list = loadStickers()
        adapter?.updateData(list)
        tvEmptyKeyboard.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showKeyboardStatus(text: String, isWarning: Boolean = false) {
        tvKeyboardStatus.text = text
        tvKeyboardStatus.setTextColor(
            Color.parseColor(if (isWarning) "#2563EB" else "#16A34A")
        )
        mainHandler.removeCallbacks(statusClearRunnable)
        mainHandler.postDelayed(statusClearRunnable, 2200L)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildQwertyLayout() {
        containerQwerty.removeAllViews()

        val showVniNumberRow = !isSymbols && currentInputMode == VietnameseImeEngine.InputMode.VI_VNI
        val density = resources.displayMetrics.density
        val targetHeightDp = if (showVniNumberRow) 256 else 220
        containerQwerty.layoutParams = containerQwerty.layoutParams.apply {
            height = (targetHeightDp * density).toInt()
        }

        val rows = if (!isSymbols) {
            buildList {
                if (showVniNumberRow) {
                    add(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"))
                }
                add(listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"))
                add(listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"))
                add(listOf("SHIFT", "z", "x", "c", "v", "b", "n", "m", "DEL"))
                add(listOf("?123", ",", "SPACE", ".", "ENTER"))
            }
        } else {
            listOf(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
                listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/"),
                listOf("ABC", "*", "\"", "'", ":", ";", "!", "?", "DEL"),
                listOf("ABC", ",", "SPACE", ".", "ENTER")
            )
        }

        val homeRowIndex = if (showVniNumberRow) 2 else 1

        for ((rowIndex, keys) in rows.withIndex()) {
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ).apply {
                    setMargins(0, 3, 0, 3)
                }
            }

            if (rowIndex == homeRowIndex && !isSymbols) {
                rowLayout.setPadding(24, 0, 24, 0)
            }

            for (key in keys) {
                val weight = when (key) {
                    "SPACE" -> 4.2f
                    "SHIFT", "DEL", "?123", "ABC", "ENTER" -> 1.5f
                    else -> 1f
                }

                val isSpecial = key in listOf("SHIFT", "DEL", "?123", "ABC", "ENTER")
                val isShiftActive = (key == "SHIFT" && shiftState > 0)
                val displayLabel = when (key) {
                    "SHIFT" -> when (shiftState) {
                        1 -> "⬆"
                        2 -> "⇪"
                        else -> "⇧"
                    }
                    "DEL" -> "⌫"
                    "ENTER" -> "↵"
                    "SPACE" -> currentInputMode.label
                    else -> if (!isSymbols && shiftState > 0) key.uppercase() else key
                }

                val keyBtn = TextView(this).apply {
                    text = displayLabel
                    gravity = Gravity.CENTER
                    textSize = when {
                        key == "SPACE" -> 13f
                        showVniNumberRow && rowIndex == 0 -> 15f
                        else -> 18f
                    }
                    setTypeface(null, if (key == "SPACE") Typeface.NORMAL else Typeface.BOLD)
                    setTextColor(Color.parseColor("#0F172A"))
                    background = createKeyBackground(isSpecial, isShiftActive, false)

                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        weight
                    ).apply {
                        setMargins(3, 0, 3, 0)
                    }

                    if (key == "DEL") {
                        setOnTouchListener { v, event ->
                            when (event.action) {
                                MotionEvent.ACTION_DOWN -> {
                                    v.background = createKeyBackground(isSpecial, false, true)
                                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    performBackspace()
                                    mainHandler.postDelayed(deleteRepeatRunnable, 380L)
                                    true
                                }
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                    v.background = createKeyBackground(isSpecial, false, false)
                                    mainHandler.removeCallbacks(deleteRepeatRunnable)
                                    true
                                }
                                else -> false
                            }
                        }
                    } else {
                        setOnTouchListener { v, event ->
                            when (event.action) {
                                MotionEvent.ACTION_DOWN -> {
                                    v.background = createKeyBackground(isSpecial, isShiftActive, true)
                                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                }
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                    v.background = createKeyBackground(isSpecial, isShiftActive, false)
                                }
                            }
                            false
                        }
                        setOnClickListener { handleKeyClick(key) }
                    }
                }

                rowLayout.addView(keyBtn)
            }

            containerQwerty.addView(rowLayout)
        }
    }

    private fun createKeyBackground(isSpecial: Boolean, isActive: Boolean, isPressed: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14f
            val bgColor = when {
                isPressed -> "#94A3B8"
                isActive -> "#93C5FD"
                isSpecial -> "#94A3B8"
                else -> "#FFFFFF"
            }
            setColor(Color.parseColor(bgColor))
        }
    }

    private fun performBackspace() {
        val ic = currentInputConnection ?: return
        if (composingWord.isNotEmpty()) {
            composingWord.deleteCharAt(composingWord.length - 1)
            if (composingWord.isEmpty()) {
                ic.commitText("", 1)
                checkAndApplyAutoCapitalize()
            } else {
                ic.setComposingText(composingWord.toString(), 1)
            }
        } else {
            ic.deleteSurroundingText(1, 0)
            checkAndApplyAutoCapitalize()
        }
    }

    private fun handleKeyClick(key: String) {
        val ic = currentInputConnection ?: return

        when (key) {
            "SHIFT" -> {
                val now = System.currentTimeMillis()
                shiftState = when {
                    shiftState == 2 -> 0
                    shiftState == 1 && (now - lastShiftClickTime) < 350L -> 2
                    shiftState == 1 -> 0
                    else -> 1
                }
                lastShiftClickTime = now
                buildQwertyLayout()
            }
            "?123", "ABC" -> {
                commitCurrentComposingWord()
                isSymbols = !isSymbols
                buildQwertyLayout()
            }
            "SPACE" -> {
                commitCurrentComposingWord()
                ic.commitText(" ", 1)
                checkAndApplyAutoCapitalize()
            }
            "ENTER" -> {
                commitCurrentComposingWord()
                val editorInfo = currentInputEditorInfo
                val actionId = (editorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
                val isMultiLine = ((editorInfo?.inputType ?: 0) and EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0
                if (!isMultiLine && actionId in listOf(
                        EditorInfo.IME_ACTION_SEARCH,
                        EditorInfo.IME_ACTION_GO,
                        EditorInfo.IME_ACTION_SEND,
                        EditorInfo.IME_ACTION_DONE
                    )
                ) {
                    ic.performEditorAction(actionId)
                } else {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                    checkAndApplyAutoCapitalize()
                }
            }
            else -> {
                val charToInsert = if (!isSymbols && shiftState > 0) key.uppercase()[0] else key[0]

                if (charToInsert in listOf(',', '.', '!', '?', '@', '#', '$', '_', '&', '-', '+', '(', ')', '/', '*', '"', '\'', ':', ';')) {
                    commitCurrentComposingWord()
                    ic.commitText(charToInsert.toString(), 1)
                    return
                }

                if (currentInputMode == VietnameseImeEngine.InputMode.ENGLISH) {
                    commitCurrentComposingWord()
                    ic.commitText(charToInsert.toString(), 1)
                } else {
                    val updatedWord = VietnameseImeEngine.processInput(
                        composingWord.toString(),
                        charToInsert,
                        currentInputMode
                    )
                    composingWord.clear()
                    composingWord.append(updatedWord)
                    ic.setComposingText(composingWord.toString(), 1)
                }

                if (shiftState == 1) {
                    shiftState = 0
                    buildQwertyLayout()
                }
            }
        }
    }

    private fun commitCurrentComposingWord() {
        val ic = currentInputConnection ?: return
        if (composingWord.isNotEmpty()) {
            ic.commitText(composingWord.toString(), 1)
            composingWord.clear()
        }
    }

    private fun loadStickers(): List<File> {
        val stickerDir = File(filesDir, "stickers")
        if (!stickerDir.exists()) return emptyList()
        return stickerDir.listFiles()
            ?.filter { it.extension.lowercase() in listOf("png", "gif", "webp") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    private fun sendStickerToChat(stickerFile: File) {
        val editorInfo = currentInputEditorInfo ?: return
        val inputConnection = currentInputConnection ?: return

        val mimeType = when (stickerFile.extension.lowercase()) {
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            else -> "image/png"
        }

        val contentUri = FileProvider.getUriForFile(
            this,
            "${packageName}.fileprovider",
            stickerFile
        )

        val supportedMimeTypes = EditorInfoCompat.getContentMimeTypes(editorInfo)
        val isSupported = supportedMimeTypes.any {
            ClipDescription.compareMimeTypes(mimeType, it)
        }

        if (isSupported) {
            val inputContentInfo = InputContentInfoCompat(
                contentUri,
                ClipDescription("Sticker", arrayOf(mimeType)),
                null
            )
            val flags = InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
            val success = InputConnectionCompat.commitContent(
                inputConnection,
                editorInfo,
                inputContentInfo,
                flags,
                null
            )
            if (success) {
                showKeyboardStatus("✅ Đã gửi!")
                return
            }
        }

        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newUri(contentResolver, "Sticker", contentUri)
        clipboard.setPrimaryClip(clip)
        showKeyboardStatus("📋 Đã copy! Chạm ô chat → Dán", isWarning = true)
    }
}