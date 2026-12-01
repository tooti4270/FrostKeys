/*
 * Parwani: Google Translate panel for the toolbar.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package helium314.keyboard.keyboard

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.utils.prefs
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Shared translation engine: the free Google Translate endpoint.
 *  Only the newest request matters: queued (not yet running) requests are
 *  cancelled when a newer one arrives, so live typing cannot build a backlog. */
object TranslateEngine {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pending: Future<*>? = null

    fun translate(text: String, sourceLang: String, targetLang: String, callback: (String?) -> Unit) {
        pending?.cancel(false)
        pending = executor.submit {
            var translated: String? = null
            try {
                val url = URL(
                    "https://translate.googleapis.com/translate_a/single?client=gtx&sl=" + sourceLang +
                        "&tl=" + targetLang + "&dt=t&q=" + URLEncoder.encode(text, "UTF-8")
                )
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.setRequestProperty("User-Agent", "ParWani Type")
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val segments = JSONArray(body).getJSONArray(0)
                val builder = StringBuilder()
                for (i in 0 until segments.length()) {
                    val segment = segments.getJSONArray(i)
                    if (!segment.isNull(0)) builder.append(segment.getString(0))
                }
                translated = builder.toString()
            } catch (e: Exception) {
                translated = null
            }
            val result = translated
            mainHandler.post { callback(result) }
        }
    }
}

/** Language choices + the stored pair. "auto" source = detect from the text. */
object TranslateLangs {
    val codes = listOf("fa", "en", "ar", "tr", "de", "ru", "fr", "es")

    /** Hard cap so the GET request stays well below URL length limits. */
    const val MAX_TEXT = 450

    fun nameRes(code: String) = when (code) {
        "auto" -> R.string.translate_lang_auto
        "fa" -> R.string.translate_lang_fa
        "en" -> R.string.translate_lang_en
        "ar" -> R.string.translate_lang_ar
        "tr" -> R.string.translate_lang_tr
        "de" -> R.string.translate_lang_de
        "ru" -> R.string.translate_lang_ru
        "fr" -> R.string.translate_lang_fr
        "es" -> R.string.translate_lang_es
        else -> R.string.translate_lang_en
    }

    fun storedSource(prefs: SharedPreferences) = prefs.getString("translate_src_lang", "auto") ?: "auto"

    fun storedTarget(prefs: SharedPreferences) = prefs.getString("translate_dst_lang", "") ?: ""

    /** Arabic-script detection that separates Arabic from Persian by their
     *  distinctive letters (Arabic ي ك ة ى vs Persian گ چ پ ژ ی ک). */
    fun detect(text: String): String {
        var arabic = false
        var persian = false
        var arabicScript = false
        for (c in text) {
            when (c) {
                'ي', 'ك', 'ة', 'ى', 'إ', 'ؤ' -> arabic = true
                'گ', 'چ', 'پ', 'ژ', 'ی', 'ک' -> persian = true
            }
            if (c in '؀'..'ۿ') arabicScript = true
        }
        return when {
            persian && !arabic -> "fa"
            arabic && !persian -> "ar"
            arabicScript -> "fa"
            else -> "en"
        }
    }

    /** Resolves the effective (source, target) pair for [text]. */
    fun resolve(prefs: SharedPreferences, text: String): Pair<String, String> {
        val storedSrc = storedSource(prefs)
        val src = if (storedSrc == "auto") detect(text) else storedSrc
        val storedDst = storedTarget(prefs)
        val dst = if (storedDst.isNotEmpty() && storedDst != src) storedDst
            else if (src == "fa") "en" else "fa"
        return src to dst
    }

    /** Languages ordered with the most-used ones first (Ali's idea 2). */
    fun orderedCodes(context: Context, includeAuto: Boolean): List<String> {
        val usage = TranslateUsage.map(context)
        val sorted = codes.sortedByDescending { usage[it] ?: 0 }
        return if (includeAuto) listOf("auto") + sorted else sorted
    }

    fun localeTag(code: String) = when (code) {
        "fa" -> "fa-IR"
        "en" -> "en-US"
        "ar" -> "ar-SA"
        "tr" -> "tr-TR"
        "de" -> "de-DE"
        "ru" -> "ru-RU"
        "fr" -> "fr-FR"
        "es" -> "es-ES"
        else -> "en-US"
    }
}

/** Per-language use counts, so frequent languages float to the top. */
object TranslateUsage {
    fun map(context: Context): Map<String, Int> {
        return try {
            val raw = context.prefs().getString("translate_lang_usage", null) ?: return emptyMap()
            val obj = JSONObject(raw)
            val out = HashMap<String, Int>()
            for (key in obj.keys()) out[key] = obj.optInt(key, 0)
            out
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun bump(context: Context, vararg codes: String) {
        try {
            val current = map(context).toMutableMap()
            for (code in codes) current[code] = (current[code] ?: 0) + 1
            val obj = JSONObject()
            for ((k, v) in current) obj.put(k, v)
            context.prefs().edit().putString("translate_lang_usage", obj.toString()).apply()
        } catch (e: Exception) {
            // Usage ordering is a nicety only.
        }
    }
}

/** The last translations, newest first, kept in prefs (max 50). */
object TranslateHistory {
    data class Entry(val source: String, val result: String, val sourceLang: String, val targetLang: String)

    fun add(context: Context, entry: Entry) {
        try {
            val prefs = context.prefs()
            val list = list(context).toMutableList()
            list.removeAll { it.source == entry.source && it.targetLang == entry.targetLang }
            list.add(0, entry)
            val array = JSONArray()
            list.take(50).forEach {
                array.put(JSONObject()
                    .put("s", it.source).put("r", it.result)
                    .put("sl", it.sourceLang).put("tl", it.targetLang))
            }
            prefs.edit().putString("translate_history", array.toString()).apply()
        } catch (e: Exception) {
            // History is a nicety; never break translation over it.
        }
    }

    fun list(context: Context): List<Entry> {
        return try {
            val raw = context.prefs().getString("translate_history", null) ?: return emptyList()
            val array = JSONArray(raw)
            (0 until array.length()).map {
                val o = array.getJSONObject(it)
                Entry(o.getString("s"), o.getString("r"), o.getString("sl"), o.getString("tl"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}

/** User-saved phrases for one-tap translation (Ali's idea 6). */
object TranslatePhrases {
    fun list(context: Context): List<String> {
        return try {
            val raw = context.prefs().getString("translate_phrases", null) ?: return emptyList()
            val array = JSONArray(raw)
            (0 until array.length()).map { array.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun add(context: Context, phrase: String) {
        try {
            val list = list(context).toMutableList()
            list.remove(phrase)
            list.add(0, phrase)
            save(context, list.take(30))
        } catch (e: Exception) {
            // nicety only
        }
    }

    fun remove(context: Context, phrase: String) {
        try {
            save(context, list(context).filter { it != phrase })
        } catch (e: Exception) {
            // nicety only
        }
    }

    private fun save(context: Context, phrases: List<String>) {
        val array = JSONArray()
        phrases.forEach { array.put(it) }
        context.prefs().edit().putString("translate_phrases", array.toString()).apply()
    }
}

/** Text-to-speech for the translation result (Ali's idea 4). */
object TranslateSpeech {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Pair<String, String>? = null

    fun speak(context: Context, text: String, langCode: String): Boolean {
        val engine = tts
        if (engine == null) {
            pending = text to langCode
            tts = TextToSpeech(context.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                val p = pending
                pending = null
                if (ready && p != null) speakNow(p.first, p.second)
            }
            return true
        }
        if (!ready) return false
        return speakNow(text, langCode)
    }

    private fun speakNow(text: String, langCode: String): Boolean {
        val engine = tts ?: return false
        val locale = Locale.forLanguageTag(TranslateLangs.localeTag(langCode))
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED)
            return false
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "parwani_translate")
        return true
    }
}

fun Context.copyToClipboard(label: String, text: String) {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

/**
 * Panel shown above the keyboard when the Translate toolbar key is tapped.
 * v3 (Ali approved all 9 ideas, 2026-12-01): tidy card layout, frequent
 * languages first, direct Replace, read-aloud (TTS), voice input, saved
 * phrases, conversation mode, full searchable history, quick pair presets.
 * Insert commits at the cursor; Replace re-reads the current selection /
 * sentence at tap time, so it can never splice into the wrong span.
 */
class TranslatePanelView(context: Context) : LinearLayout(context) {
    private val mainHandler = Handler(Looper.getMainLooper())

    private val sourceChip: Button
    private val targetChip: Button
    private val sourceView: TextView
    private val resultView: TextView
    private val statusView: TextView
    private val retryButton: Button
    private val insertButton: Button
    private val replaceButton: Button
    private val liveCheck: CheckBox
    private val conversationCheck: CheckBox
    private val phrasesContainer: LinearLayout
    private val historyContainer: LinearLayout
    private val historySearch: EditText

    private var sourceText = ""
    private var resultText = ""
    private var sourceLang = "en"
    private var targetLang = "fa"
    private var generation = 0
    private var liveRunnable: Runnable? = null
    private var autoCopyForRun = true

    private var recognizer: SpeechRecognizer? = null
    private var listening = false

    var onInsert: ((String) -> Unit)? = null
    var onReplace: ((String) -> Unit)? = null
    var onClose: (() -> Unit)? = null

    val liveEnabled get() = liveCheck.isChecked

    init {
        orientation = VERTICAL
        val pad = dp(14)
        setPadding(pad, dp(10), pad, pad)
        val prefs = context.prefs()

        // header: title + close
        val header = LinearLayout(context)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(context)
        title.text = context.getString(R.string.translate_google)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        title.setTypeface(title.typeface, Typeface.BOLD)
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val closeButton = Button(context)
        closeButton.text = "×"
        closeButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        closeButton.setOnClickListener { onClose?.invoke() }
        header.addView(closeButton)
        addView(header)

        // language row: big chips + swap
        val langRow = LinearLayout(context)
        langRow.orientation = HORIZONTAL
        langRow.gravity = Gravity.CENTER_VERTICAL
        val langRowParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        langRowParams.topMargin = dp(8)
        sourceChip = Button(context)
        sourceChip.setOnClickListener { showLanguageMenu(sourceChip, true) }
        langRow.addView(sourceChip, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val swapButton = Button(context)
        swapButton.text = "⇄"
        swapButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        swapButton.setOnClickListener { swapLanguages() }
        langRow.addView(swapButton)
        targetChip = Button(context)
        targetChip.setOnClickListener { showLanguageMenu(targetChip, false) }
        langRow.addView(targetChip, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(langRow, langRowParams)

        // quick pair presets (idea 9)
        val presetsLabel = smallLabel(R.string.translate_presets)
        addView(presetsLabel)
        val presetsRow = LinearLayout(context)
        presetsRow.orientation = HORIZONTAL
        for ((src, dst) in listOf("fa" to "en", "fa" to "ar", "en" to "fa", "fa" to "tr")) {
            val b = Button(context)
            b.text = "${src.uppercase()} → ${dst.uppercase()}"
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            b.setOnClickListener { applyPreset(src, dst) }
            presetsRow.addView(b, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        addView(presetsRow)

        // source card: label + text + voice/save row
        addView(smallLabel(R.string.translate_source_label))
        sourceView = TextView(context)
        sourceView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        sourceView.maxLines = 3
        sourceView.setPadding(dp(10), dp(8), dp(10), dp(8))
        addView(sourceView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val sourceActions = LinearLayout(context)
        sourceActions.orientation = HORIZONTAL
        val voiceButton = Button(context)
        voiceButton.text = "🎤 " + context.getString(R.string.translate_voice)
        voiceButton.setOnClickListener { toggleVoiceInput() }
        sourceActions.addView(voiceButton)
        val savePhraseButton = Button(context)
        savePhraseButton.text = "＋ " + context.getString(R.string.translate_add_phrase)
        savePhraseButton.setOnClickListener {
            val text = sourceText.trim()
            if (text.isNotEmpty()) {
                TranslatePhrases.add(context, text)
                refreshPhrases()
                Toast.makeText(context, R.string.translate_phrase_saved, Toast.LENGTH_SHORT).show()
            }
        }
        sourceActions.addView(savePhraseButton)
        addView(sourceActions)

        // result card: label + text + actions
        addView(smallLabel(R.string.translate_result_label))
        resultView = TextView(context)
        resultView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        resultView.maxLines = 4
        resultView.setPadding(dp(10), dp(8), dp(10), dp(8))
        addView(resultView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val actions = LinearLayout(context)
        actions.orientation = HORIZONTAL
        insertButton = Button(context)
        insertButton.text = context.getString(R.string.translate_insert)
        insertButton.isEnabled = false
        insertButton.setOnClickListener {
            if (resultText.isNotEmpty()) onInsert?.invoke(resultText)
        }
        actions.addView(insertButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        replaceButton = Button(context)
        replaceButton.text = context.getString(R.string.translate_replace)
        replaceButton.isEnabled = false
        replaceButton.setOnClickListener {
            if (resultText.isNotEmpty()) onReplace?.invoke(resultText)
        }
        actions.addView(replaceButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val copyButton = Button(context)
        copyButton.text = context.getString(android.R.string.copy)
        copyButton.setOnClickListener {
            if (resultText.isNotEmpty()) {
                context.copyToClipboard("translation", resultText)
                statusView.text = context.getString(R.string.translate_copied)
            }
        }
        actions.addView(copyButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val speakButton = Button(context)
        speakButton.text = "🔊 " + context.getString(R.string.translate_speak)
        speakButton.setOnClickListener {
            if (resultText.isNotEmpty() && !TranslateSpeech.speak(context, resultText, targetLang))
                Toast.makeText(context, R.string.translate_tts_unavailable, Toast.LENGTH_SHORT).show()
        }
        actions.addView(speakButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(actions)

        // status + retry
        val statusRow = LinearLayout(context)
        statusRow.orientation = HORIZONTAL
        statusRow.gravity = Gravity.CENTER_VERTICAL
        statusView = TextView(context)
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        statusRow.addView(statusView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        retryButton = Button(context)
        retryButton.text = context.getString(R.string.translate_retry)
        retryButton.visibility = GONE
        retryButton.setOnClickListener { runTranslation(autoCopy = autoCopyPref()) }
        statusRow.addView(retryButton)
        addView(statusRow)

        // options: two tidy rows
        val options1 = LinearLayout(context)
        options1.orientation = HORIZONTAL
        liveCheck = CheckBox(context)
        liveCheck.text = context.getString(R.string.translate_live)
        liveCheck.isChecked = prefs.getBoolean("translate_live", false)
        liveCheck.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("translate_live", checked).apply()
        }
        options1.addView(liveCheck, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        conversationCheck = CheckBox(context)
        conversationCheck.text = context.getString(R.string.translate_conversation)
        conversationCheck.isChecked = prefs.getBoolean("translate_conversation", false)
        conversationCheck.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("translate_conversation", checked).apply()
        }
        options1.addView(conversationCheck, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(options1)
        val options2 = LinearLayout(context)
        options2.orientation = HORIZONTAL
        val autoCopyCheck = CheckBox(context)
        autoCopyCheck.text = context.getString(R.string.translate_auto_copy)
        autoCopyCheck.isChecked = autoCopyPref()
        autoCopyCheck.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("translate_auto_copy", checked).apply()
        }
        options2.addView(autoCopyCheck, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val quickBarCheck = CheckBox(context)
        quickBarCheck.text = context.getString(R.string.translate_quick_bar)
        quickBarCheck.isChecked = prefs.getBoolean("translate_quick_bar", true)
        quickBarCheck.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("translate_quick_bar", checked).apply()
        }
        options2.addView(quickBarCheck, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(options2)

        // scrollable area: saved phrases + full searchable history
        val scroll = ScrollView(context)
        val scrollParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(150))
        scrollParams.topMargin = dp(6)
        val scrollContent = LinearLayout(context)
        scrollContent.orientation = VERTICAL
        val phrasesTitle = TextView(context)
        phrasesTitle.text = context.getString(R.string.translate_phrases)
        phrasesTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        phrasesTitle.setTypeface(phrasesTitle.typeface, Typeface.BOLD)
        scrollContent.addView(phrasesTitle)
        phrasesContainer = LinearLayout(context)
        phrasesContainer.orientation = VERTICAL
        scrollContent.addView(phrasesContainer)
        val historyTitle = TextView(context)
        historyTitle.text = context.getString(R.string.translate_history)
        historyTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        historyTitle.setTypeface(historyTitle.typeface, Typeface.BOLD)
        val htParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        htParams.topMargin = dp(8)
        scrollContent.addView(historyTitle, htParams)
        historySearch = EditText(context)
        historySearch.hint = context.getString(R.string.translate_search_history)
        historySearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        historySearch.setSingleLine(true)
        historySearch.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { refreshHistory() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        scrollContent.addView(historySearch)
        historyContainer = LinearLayout(context)
        historyContainer.orientation = VERTICAL
        scrollContent.addView(historyContainer)
        scroll.addView(scrollContent)
        addView(scroll, scrollParams)

        refreshTheme()
        updateChips()
    }

    private fun smallLabel(res: Int): TextView {
        val label = TextView(context)
        label.text = context.getString(res)
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        label.setTypeface(label.typeface, Typeface.BOLD)
        val params = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        params.topMargin = dp(8)
        label.layoutParams = params
        return label
    }

    private fun autoCopyPref() = context.prefs().getBoolean("translate_auto_copy", true)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    fun refreshTheme() {
        try {
            val colors = KeyboardTheme.getColorsForCurrentTheme(context)
            val bg = GradientDrawable()
            bg.cornerRadius = dp(18).toFloat()
            bg.setColor(colors.get(ColorType.MAIN_BACKGROUND))
            background = bg
            val card = GradientDrawable()
            card.cornerRadius = dp(12).toFloat()
            card.setColor(colors.get(ColorType.KEY_BACKGROUND))
            sourceView.background = card
            val card2 = GradientDrawable()
            card2.cornerRadius = dp(12).toFloat()
            card2.setColor(colors.get(ColorType.KEY_BACKGROUND))
            resultView.background = card2
            val textColor = colors.get(ColorType.KEY_TEXT)
            sourceView.setTextColor(textColor)
            resultView.setTextColor(textColor)
            statusView.setTextColor(textColor)
        } catch (e: Exception) {
            // Keep default colors if the theme cannot be resolved yet.
        }
    }

    private fun updateChips() {
        val prefs = context.prefs()
        val storedSrc = TranslateLangs.storedSource(prefs)
        sourceChip.text = context.getString(
            TranslateLangs.nameRes(if (storedSrc == "auto") "auto" else sourceLang))
        targetChip.text = context.getString(TranslateLangs.nameRes(targetLang))
    }

    private fun showLanguageMenu(anchor: Button, isSource: Boolean) {
        val menu = PopupMenu(context, anchor)
        val codes = TranslateLangs.orderedCodes(context, includeAuto = isSource)
        codes.forEachIndexed { index, code ->
            menu.menu.add(0, index, index, context.getString(TranslateLangs.nameRes(code)))
        }
        menu.setOnMenuItemClickListener { item ->
            val code = codes[item.itemId]
            val prefs = context.prefs()
            if (isSource) {
                prefs.edit().putString("translate_src_lang", code).apply()
                if (code != "auto") sourceLang = code
            } else {
                prefs.edit().putString("translate_dst_lang", code).apply()
                targetLang = code
            }
            val resolved = TranslateLangs.resolve(prefs, sourceText)
            sourceLang = resolved.first
            targetLang = resolved.second
            updateChips()
            runTranslation(autoCopy = autoCopyPref())
            true
        }
        menu.show()
    }

    private fun applyPreset(src: String, dst: String) {
        val prefs = context.prefs()
        prefs.edit()
            .putString("translate_src_lang", src)
            .putString("translate_dst_lang", dst)
            .apply()
        sourceLang = src
        targetLang = dst
        updateChips()
        runTranslation(autoCopy = autoCopyPref())
    }

    /** Shows the panel content for [text] and starts translating it. */
    fun translate(text: String) {
        val capped = text.take(TranslateLangs.MAX_TEXT)
        sourceText = capped
        resultText = ""
        resultView.text = ""
        sourceView.text = capped
        insertButton.isEnabled = false
        replaceButton.isEnabled = false
        retryButton.visibility = GONE
        val resolved = TranslateLangs.resolve(context.prefs(), capped)
        sourceLang = resolved.first
        targetLang = resolved.second
        updateChips()
        refreshPhrases()
        refreshHistory()
        if (capped.isEmpty()) {
            statusView.text = context.getString(R.string.translate_empty)
            return
        }
        runTranslation(autoCopy = autoCopyPref())
    }

    /** Live mode: retranslates as the user keeps typing (debounced).
     *  Live results never touch the clipboard (audit fix). */
    fun liveUpdate(text: String) {
        if (!liveEnabled || text == sourceText) return
        liveRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            if (liveEnabled) {
                sourceText = text.take(TranslateLangs.MAX_TEXT)
                sourceView.text = sourceText
                val resolved = TranslateLangs.resolve(context.prefs(), sourceText)
                sourceLang = resolved.first
                targetLang = resolved.second
                updateChips()
                runTranslation(autoCopy = false)
            }
        }
        liveRunnable = runnable
        mainHandler.postDelayed(runnable, 700)
    }

    private fun swapLanguages() {
        val prefs = context.prefs()
        prefs.edit()
            .putString("translate_src_lang", targetLang)
            .putString("translate_dst_lang", sourceLang)
            .apply()
        val oldSource = sourceLang
        sourceLang = targetLang
        targetLang = oldSource
        if (resultText.isNotEmpty()) {
            sourceText = resultText
            sourceView.text = sourceText
            resultText = ""
            resultView.text = ""
        }
        updateChips()
        runTranslation(autoCopy = autoCopyPref())
    }

    private fun refreshPhrases() {
        phrasesContainer.removeAllViews()
        for (phrase in TranslatePhrases.list(context)) {
            val row = LinearLayout(context)
            row.orientation = HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            val text = TextView(context)
            text.text = phrase
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            text.maxLines = 1
            text.setOnClickListener { translate(phrase) }
            row.addView(text, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            val del = TextView(context)
            del.text = "×"
            del.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            del.setPadding(dp(8), dp(2), dp(8), dp(2))
            del.setOnClickListener {
                TranslatePhrases.remove(context, phrase)
                refreshPhrases()
            }
            row.addView(del)
            phrasesContainer.addView(row)
        }
    }

    private fun refreshHistory() {
        historyContainer.removeAllViews()
        val filter = historySearch.text?.toString()?.trim().orEmpty()
        val entries = TranslateHistory.list(context).filter {
            filter.isEmpty() || it.source.contains(filter, ignoreCase = true) ||
                it.result.contains(filter, ignoreCase = true)
        }
        for (entry in entries) {
            val row = TextView(context)
            row.text = "${entry.source} → ${entry.result}"
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            row.maxLines = 1
            try {
                val colors = KeyboardTheme.getColorsForCurrentTheme(context)
                row.setTextColor(colors.get(ColorType.KEY_TEXT))
            } catch (e: Exception) {
                // keep default color
            }
            row.setOnClickListener {
                sourceText = entry.source
                sourceView.text = entry.source
                resultText = entry.result
                resultView.text = entry.result
                sourceLang = entry.sourceLang
                targetLang = entry.targetLang
                statusView.text = ""
                insertButton.isEnabled = true
                replaceButton.isEnabled = true
                updateChips()
            }
            historyContainer.addView(row)
        }
    }

    private fun runTranslation(autoCopy: Boolean) {
        val text = sourceText
        if (text.isEmpty()) return
        autoCopyForRun = autoCopy
        val gen = ++generation
        val sl = sourceLang
        val tl = targetLang
        statusView.text = context.getString(R.string.translate_loading)
        retryButton.visibility = GONE
        insertButton.isEnabled = false
        replaceButton.isEnabled = false
        TranslateEngine.translate(text, sl, tl) { result ->
            if (gen != generation) return@translate
            if (result == null) {
                statusView.text = context.getString(R.string.translate_error)
                retryButton.visibility = VISIBLE
            } else {
                resultText = result
                resultView.text = result
                statusView.text = ""
                insertButton.isEnabled = true
                replaceButton.isEnabled = true
                TranslateUsage.bump(context, sl, tl)
                TranslateHistory.add(context,
                    TranslateHistory.Entry(text, result, sl, tl))
                refreshHistory()
                if (autoCopyForRun && autoCopyPref()) {
                    context.copyToClipboard("translation", result)
                    statusView.text = context.getString(R.string.translate_copied)
                }
            }
        }
    }

    // ---- voice input (idea 5) ----

    private fun toggleVoiceInput() {
        if (listening) {
            recognizer?.stopListening()
            listening = false
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(context, R.string.translate_mic_permission, Toast.LENGTH_LONG).show()
            try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                intent.data = Uri.parse("package:" + context.packageName)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (e: Exception) {
                // The toast already explains what to do.
            }
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Toast.makeText(context, R.string.translate_error, Toast.LENGTH_SHORT).show()
            return
        }
        val storedSrc = TranslateLangs.storedSource(context.prefs())
        val langCode = if (storedSrc == "auto") TranslateLangs.detect(sourceText) else storedSrc
        val rec = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                listening = false
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!text.isNullOrBlank()) translate(text)
            }
            override fun onError(error: Int) {
                listening = false
                statusView.text = context.getString(R.string.translate_error)
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, TranslateLangs.localeTag(langCode))
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        listening = true
        statusView.text = context.getString(R.string.translate_listening)
        rec.startListening(intent)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        try {
            recognizer?.destroy()
        } catch (e: Exception) {
            // already gone
        }
        recognizer = null
        listening = false
    }
}

/**
 * Slim translation bar shown in place of the suggestion strip when text is
 * selected or a sentence is finished. Tap the result to insert it in place
 * of the selection / sentence. In conversation mode it also offers the
 * sentence still being typed.
 */
class TranslateMiniBar(context: Context) : LinearLayout(context) {
    private val resultView: TextView

    var onInsert: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null
    var currentResult: String = ""

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val pad = dp(10)
        setPadding(pad, dp(4), pad, dp(4))
        resultView = TextView(context)
        resultView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        resultView.maxLines = 2
        resultView.setOnClickListener {
            if (currentResult.isNotEmpty()) onInsert?.invoke()
        }
        addView(resultView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val closeButton = Button(context)
        closeButton.text = "×"
        closeButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        closeButton.setOnClickListener { onClose?.invoke() }
        addView(closeButton)
        refreshTheme()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    fun refreshTheme() {
        try {
            val colors = KeyboardTheme.getColorsForCurrentTheme(context)
            setBackgroundColor(colors.get(ColorType.MAIN_BACKGROUND))
            resultView.setTextColor(colors.get(ColorType.KEY_TEXT))
        } catch (e: Exception) {
            // Keep default colors if the theme cannot be resolved yet.
        }
    }

    fun showLoading() {
        currentResult = ""
        resultView.text = context.getString(R.string.translate_loading)
    }

    fun showResult(result: String) {
        currentResult = result
        resultView.text = "🌐 $result"
    }

    fun showError() {
        currentResult = ""
        resultView.text = context.getString(R.string.translate_error)
    }
}

/**
 * Drives the quick bar + the panel's live mode from LatinIME selection
 * updates. Audit fixes applied in v3: a shown offer is marked handled (no
 * endless re-triggering), history and auto-copy happen only when the user
 * actually inserts, and the insert span is re-read at tap time with the
 * trailing punctuation preserved.
 */
object TranslateQuickBar {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingRunnable: Runnable? = null
    private var generation = 0
    private var lastHandledText = ""

    private data class Span(val text: String, val spanLength: Int, val trailingPunct: String)

    fun onSelectionChanged(ime: LatinIME, newSelStart: Int, newSelEnd: Int) {
        val switcher = KeyboardSwitcher.getInstance()
        val panel = switcher.getTranslatePanelView()
        if (switcher.isShowingTranslatePanel() && panel != null) {
            if (panel.liveEnabled) {
                val text = extractCurrent(ime, newSelStart, newSelEnd)?.text
                if (text != null) panel.liveUpdate(text)
            }
            return
        }
        val context = ime as Context
        if (!context.prefs().getBoolean("translate_quick_bar", true)) {
            switcher.hideTranslateMiniBar()
            return
        }
        val editorInfo = ime.currentInputEditorInfo
        if (editorInfo != null) {
            val variation = editorInfo.inputType and android.text.InputType.TYPE_MASK_VARIATION
            val numberVariation = editorInfo.inputType and android.text.InputType.TYPE_MASK_VARIATION
            if (variation == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                numberVariation == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD) {
                switcher.hideTranslateMiniBar()
                return
            }
        }
        val conversation = context.prefs().getBoolean("translate_conversation", false)
        pendingRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable { evaluate(ime, newSelStart, newSelEnd, conversation) }
        pendingRunnable = runnable
        mainHandler.postDelayed(runnable, if (conversation) 900 else 500)
    }

    /** The current selection, or the sentence before the cursor (finished or
     *  not). spanLength covers the raw span incl. trailing punctuation. */
    private fun extractCurrent(ime: LatinIME, selStart: Int, selEnd: Int): Span? {
        val ic = ime.currentInputConnection ?: return null
        if (selStart != selEnd) {
            val selected = ic.getSelectedText(0)?.toString()
            if (!selected.isNullOrEmpty()) return Span(selected, 0, "")
        }
        val before = ic.getTextBeforeCursor(1000, 0)?.toString() ?: return null
        var start = 0
        for (i in before.length - 1 downTo 0) {
            val c = before[i]
            if (c == '\n' || c == '.' || c == '!' || c == '?' || c == '؟') {
                start = i + 1
                break
            }
        }
        val rawSpan = before.substring(start)
        val sentence = rawSpan.trim()
        if (sentence.isEmpty()) return null
        return Span(sentence, before.length - start, "")
    }

    /** Finished-sentence span: the sentence must end with punctuation, which
     *  is kept aside so the replacement can re-append it. */
    private fun extractFinished(ime: LatinIME): Span? {
        val ic = ime.currentInputConnection ?: return null
        val before = ic.getTextBeforeCursor(1000, 0)?.toString()
        if (before.isNullOrEmpty() || before.last() !in ".!?؟") return null
        val punct = before.last().toString()
        val body = before.dropLast(1)
        var start = 0
        for (i in body.length - 1 downTo 0) {
            val c = body[i]
            if (c == '\n' || c == '.' || c == '!' || c == '?' || c == '؟') {
                start = i + 1
                break
            }
        }
        val sentence = body.substring(start).trim()
        if (sentence.length < 3) return null
        return Span(sentence, before.length - start, punct)
    }

    private fun evaluate(ime: LatinIME, selStart: Int, selEnd: Int, conversation: Boolean) {
        val switcher = KeyboardSwitcher.getInstance()
        val bar = switcher.getTranslateMiniBar() ?: return
        val ic = ime.currentInputConnection
        if (ic == null) {
            switcher.hideTranslateMiniBar()
            return
        }
        val isSelection = selStart != selEnd
        val span: Span? = when {
            isSelection -> extractCurrent(ime, selStart, selEnd)
            conversation -> extractCurrent(ime, selStart, selEnd)
            else -> extractFinished(ime)
        }
        if (span == null || span.text.length < 2) {
            if (switcher.isShowingTranslateMiniBar()) switcher.hideTranslateMiniBar()
            return
        }
        val text = span.text.take(TranslateLangs.MAX_TEXT)
        if (text == lastHandledText) return
        val context = ime as Context
        val prefs = context.prefs()
        val (sl, tl) = TranslateLangs.resolve(prefs, text)
        val gen = ++generation
        bar.onInsert = {
            val conn = ime.currentInputConnection
            if (conn != null && bar.currentResult.isNotEmpty()) {
                // Re-read the span at tap time; only delete when the field
                // still holds the exact text that was translated.
                val now = if (isSelection || conversation) extractCurrent(ime, selStart, selEnd)
                    else extractFinished(ime)
                conn.beginBatchEdit()
                if (now != null && now.text == text && now.spanLength > 0)
                    conn.deleteSurroundingText(now.spanLength, 0)
                conn.commitText(bar.currentResult + (now?.trailingPunct ?: span.trailingPunct), 1)
                conn.endBatchEdit()
                TranslateHistory.add(context, TranslateHistory.Entry(text, bar.currentResult, sl, tl))
                if (prefs.getBoolean("translate_auto_copy", true))
                    context.copyToClipboard("translation", bar.currentResult)
            }
            lastHandledText = text
            switcher.hideTranslateMiniBar()
        }
        bar.onClose = {
            lastHandledText = text
            switcher.hideTranslateMiniBar()
        }
        switcher.showTranslateMiniBar()
        bar.showLoading()
        TranslateEngine.translate(text, sl, tl) { result ->
            if (gen != generation) return@translate
            if (result == null) {
                bar.showError()
            } else {
                bar.showResult(result)
                // A shown offer counts as handled: never re-fire for it.
                lastHandledText = text
                TranslateUsage.bump(context, sl, tl)
            }
        }
    }
}
