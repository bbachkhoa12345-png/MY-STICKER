package com.example.mystickerkeyboard

object VietnameseImeEngine {

    enum class InputMode(val label: String) {
        VI_TELEX("VI • Telex"),
        VI_VNI("VI • VNI"),
        ENGLISH("EN • Không dấu")
    }

    private val vowelTable = mapOf(
        'a' to charArrayOf('a', 'á', 'à', 'ả', 'ã', 'ạ'),
        'ă' to charArrayOf('ă', 'ắ', 'ằ', 'ẳ', 'ẵ', 'ặ'),
        'â' to charArrayOf('â', 'ấ', 'ầ', 'ẩ', 'ẫ', 'ậ'),
        'e' to charArrayOf('e', 'é', 'è', 'ẻ', 'ẽ', 'ẹ'),
        'ê' to charArrayOf('ê', 'ế', 'ề', 'ể', 'ễ', 'ệ'),
        'i' to charArrayOf('i', 'í', 'ì', 'ỉ', 'ĩ', 'ị'),
        'o' to charArrayOf('o', 'ó', 'ò', 'ỏ', 'õ', 'ọ'),
        'ô' to charArrayOf('ô', 'ố', 'ồ', 'ổ', 'ỗ', 'ộ'),
        'ơ' to charArrayOf('ơ', 'ớ', 'ờ', 'ở', 'ỡ', 'ợ'),
        'u' to charArrayOf('u', 'ú', 'ù', 'ủ', 'ũ', 'ụ'),
        'ư' to charArrayOf('ư', 'ứ', 'ừ', 'ử', 'ữ', 'ự'),
        'y' to charArrayOf('y', 'ý', 'ỳ', 'ỷ', 'ỹ', 'ỵ')
    )

    private fun decomposeChar(c: Char): Pair<Char, Int> {
        val isUpper = c.isUpperCase()
        val lower = c.lowercaseChar()
        for ((base, tones) in vowelTable) {
            val idx = tones.indexOf(lower)
            if (idx != -1) {
                return Pair(if (isUpper) base.uppercaseChar() else base, idx)
            }
        }
        return Pair(c, 0)
    }

    private fun composeChar(base: Char, tone: Int): Char {
        val isUpper = base.isUpperCase()
        val lower = base.lowercaseChar()
        val tones = vowelTable[lower] ?: return base
        val result = tones[tone.coerceIn(0, 5)]
        return if (isUpper) result.uppercaseChar() else result
    }

    private fun isVowel(c: Char): Boolean {
        val base = decomposeChar(c).first.lowercaseChar()
        return vowelTable.containsKey(base)
    }

    fun processInput(currentWord: String, keyChar: Char, mode: InputMode): String {
        if (mode == InputMode.ENGLISH) {
            return currentWord + keyChar
        }

        val lowerKey = keyChar.lowercaseChar()

        if (currentWord.isEmpty()) {
            if (mode == InputMode.VI_TELEX && lowerKey == 'w') {
                return if (keyChar.isUpperCase()) "Ư" else "ư"
            }
            return keyChar.toString()
        }

        if (mode == InputMode.VI_TELEX) {
            return processTelex(currentWord, keyChar, lowerKey)
        } else if (mode == InputMode.VI_VNI) {
            return processVni(currentWord, keyChar, lowerKey)
        }

        return currentWord + keyChar
    }

    private fun processTelex(word: String, rawChar: Char, key: Char): String {
        if (key == 'd') {
            val last = word.last()
            if (last == 'd') return word.dropLast(1) + 'đ'
            if (last == 'D') return word.dropLast(1) + 'Đ'
            if (last == 'đ') return word.dropLast(1) + "dd"
            if (last == 'Đ') return word.dropLast(1) + "Dd"
        }

        val toneMap = mapOf('s' to 1, 'f' to 2, 'r' to 3, 'x' to 4, 'j' to 5, 'z' to 0)
        if (key in toneMap && hasVowel(word)) {
            val targetTone = toneMap[key]!!
            val currentTone = getWordTone(word)
            if (targetTone != 0 && currentTone == targetTone) {
                return applyToneToWord(word, 0) + rawChar
            }
            return applyToneToWord(word, targetTone)
        }

        if (key in listOf('a', 'e', 'o', 'u', 'w')) {
            if (key == 'w' && word == "ư") return "w"
            if (key == 'w' && word == "Ư") return "W"
            val modified = applyTelexVowelModifier(word, rawChar, key)
            if (modified != null) return modified
        }

        return word + rawChar
    }

    private fun processVni(word: String, rawChar: Char, key: Char): String {
        val toneMap = mapOf('1' to 1, '2' to 2, '3' to 3, '4' to 4, '5' to 5, '0' to 0)
        if (key in toneMap && hasVowel(word)) {
            val targetTone = toneMap[key]!!
            val currentTone = getWordTone(word)
            if (targetTone != 0 && currentTone == targetTone) {
                return applyToneToWord(word, 0) + rawChar
            }
            return applyToneToWord(word, targetTone)
        }

        if (key == '9') {
            val chars = word.toCharArray()
            for (i in chars.indices.reversed()) {
                if (chars[i] == 'd') { chars[i] = 'đ'; return String(chars) }
                if (chars[i] == 'D') { chars[i] = 'Đ'; return String(chars) }
                if (chars[i] == 'đ') { chars[i] = 'd'; return String(chars) + rawChar }
                if (chars[i] == 'Đ') { chars[i] = 'D'; return String(chars) + rawChar }
            }
        }

        if (key in listOf('6', '7', '8')) {
            val chars = word.toCharArray()
            for (i in chars.indices.reversed()) {
                val (base, tone) = decomposeChar(chars[i])
                val lower = base.lowercaseChar()
                val isUpper = base.isUpperCase()

                if (key == '7' && lower == 'o' && i > 0) {
                    val (prevBase, prevTone) = decomposeChar(chars[i - 1])
                    if (prevBase.lowercaseChar() == 'u') {
                        val uHorn = if (prevBase.isUpperCase()) 'Ư' else 'ư'
                        val oHorn = if (isUpper) 'Ơ' else 'ơ'
                        chars[i - 1] = composeChar(uHorn, prevTone)
                        chars[i] = composeChar(oHorn, tone)
                        return String(chars)
                    }
                }

                val newBase: Char? = when (key) {
                    '6' -> when (lower) {
                        'a' -> 'â'; 'e' -> 'ê'; 'o' -> 'ô'
                        'â' -> 'a'; 'ê' -> 'e'; 'ô' -> 'o'
                        else -> null
                    }
                    '7' -> when (lower) {
                        'o' -> 'ơ'; 'u' -> 'ư'
                        'ơ' -> 'o'; 'ư' -> 'u'
                        else -> null
                    }
                    '8' -> when (lower) {
                        'a' -> 'ă'
                        'ă' -> 'a'
                        else -> null
                    }
                    else -> null
                }
                if (newBase != null) {
                    val casedBase = if (isUpper) newBase.uppercaseChar() else newBase
                    chars[i] = composeChar(casedBase, tone)
                    return String(chars)
                }
            }
        }

        return word + rawChar
    }

    private fun applyTelexVowelModifier(word: String, rawChar: Char, key: Char): String? {
        val chars = word.toCharArray()

        if (key == 'w' && !hasVowel(word)) {
            val uChar = if (rawChar.isUpperCase()) 'Ư' else 'ư'
            return word + uChar
        }

        for (i in chars.indices.reversed()) {
            val (base, tone) = decomposeChar(chars[i])
            val lower = base.lowercaseChar()
            val isUpper = base.isUpperCase()

            var newBase: Char? = null
            var reverted = false

            if (key == 'a' && (lower == 'a' || lower == 'â')) {
                newBase = if (lower == 'a') 'â' else 'a'
                reverted = (lower == 'â')
            } else if (key == 'e' && (lower == 'e' || lower == 'ê')) {
                newBase = if (lower == 'e') 'ê' else 'e'
                reverted = (lower == 'ê')
            } else if (key == 'o' && (lower == 'o' || lower == 'ô')) {
                newBase = if (lower == 'o') 'ô' else 'o'
                reverted = (lower == 'ô')
            } else if (key == 'w') {
                if (lower == 'o' && i > 0) {
                    val (prevBase, prevTone) = decomposeChar(chars[i - 1])
                    if (prevBase.lowercaseChar() == 'u') {
                        val uHorn = if (prevBase.isUpperCase()) 'Ư' else 'ư'
                        val oHorn = if (isUpper) 'Ơ' else 'ơ'
                        chars[i - 1] = composeChar(uHorn, prevTone)
                        chars[i] = composeChar(oHorn, tone)
                        return String(chars)
                    }
                }
                when (lower) {
                    'a' -> newBase = 'ă'
                    'ă' -> { newBase = 'a'; reverted = true }
                    'o' -> newBase = 'ơ'
                    'ơ' -> { newBase = 'o'; reverted = true }
                    'u' -> newBase = 'ư'
                    'ư' -> { newBase = 'u'; reverted = true }
                }
            }

            if (newBase != null) {
                val casedBase = if (isUpper) newBase.uppercaseChar() else newBase
                chars[i] = composeChar(casedBase, tone)
                val updatedWord = String(chars)
                return if (reverted) updatedWord + rawChar else updatedWord
            }
        }
        return null
    }

    private fun hasVowel(word: String): Boolean = word.any { isVowel(it) }

    private fun getWordTone(word: String): Int {
        for (c in word) {
            val tone = decomposeChar(c).second
            if (tone != 0) return tone
        }
        return 0
    }

    private fun applyToneToWord(word: String, newTone: Int): String {
        val chars = word.toCharArray()
        val vowelIndices = mutableListOf<Int>()

        for (i in chars.indices) {
            if (isVowel(chars[i])) {
                val lower = decomposeChar(chars[i]).first.lowercaseChar()
                if (lower == 'u' && i > 0 && chars[i - 1].lowercaseChar() == 'q' && i + 1 < chars.size && isVowel(chars[i + 1])) {
                    continue
                }
                if (lower == 'i' && i > 0 && chars[i - 1].lowercaseChar() == 'g' && i + 1 < chars.size && isVowel(chars[i + 1])) {
                    continue
                }
                vowelIndices.add(i)
            }
        }

        if (vowelIndices.isEmpty()) return word

        for (idx in vowelIndices) {
            val (base, _) = decomposeChar(chars[idx])
            chars[idx] = composeChar(base, 0)
        }

        if (newTone == 0) return String(chars)

        var targetIndex = vowelIndices.last()

        val specialVowelIdx = vowelIndices.lastOrNull { idx ->
            val b = decomposeChar(chars[idx]).first.lowercaseChar()
            b in listOf('â', 'ă', 'ê', 'ô', 'ơ', 'ư')
        }

        if (specialVowelIdx != null) {
            targetIndex = specialVowelIdx
        } else if (vowelIndices.size >= 2) {
            val lastVowelPos = vowelIndices.last()
            val hasEndingConsonant = lastVowelPos < chars.size - 1
            if (hasEndingConsonant) {
                targetIndex = vowelIndices.last()
            } else {
                val v1 = decomposeChar(chars[vowelIndices[vowelIndices.size - 2]]).first.lowercaseChar()
                val v2 = decomposeChar(chars[vowelIndices.last()]).first.lowercaseChar()
                val pairStr = "$v1$v2"
                targetIndex = if (pairStr in listOf("oa", "oe", "uy")) {
                    vowelIndices.last()
                } else {
                    vowelIndices[vowelIndices.size - 2]
                }
            }
        }

        val (targetBase, _) = decomposeChar(chars[targetIndex])
        chars[targetIndex] = composeChar(targetBase, newTone)
        return String(chars)
    }
}