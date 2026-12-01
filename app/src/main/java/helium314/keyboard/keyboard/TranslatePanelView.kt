/*
 * Parwani: Google Translate panel for the toolbar.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package helium314.keyboard.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.utils.prefs
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** Shared translation engine: the free Google Translate endpoint. */
object TranslateEngine {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun translate(text: String, sourceLang: String, targetLang: String, callback: (String?) -> Unit) {
        executor.execute {
            var translated: String? = null
            try {
                val url = URL(
                    "https://translate.googleapis.com/translate_a/single?client=gtx&sl=" + sourceLang +
                        "&tl=" + targetLang + "&dt=t&q=" + URLEncoder.encode(text, "UTF-8")
                )
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.setRequestProperty("User-Agent", "Parwani")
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

    fun detect(text: String) = if (text.any { it in '؀'..'ۿ' }) "fa" else "en"

    /** Resolves the effective (source, target) pair for [text]. */
    fun resolve(prefs: SharedPreferences, text: String): Pair<String, String> {
        val storedSrc = storedSource(prefs)
        val src = if (storedSrc == "auto") detect(text) else storedSrc
        val storedDst = storedTarget(prefs)
        val dst = if (storedDst.isNotEmpty() && storedDst != src) storedDst
            else if (src == "fa") "en" else "fa"
        return src to dst
    }
}

/** The last translations, newest first, kept in prefs (max 10). */
object TranslateHistory {
    data class Entry(val source: String, val result: String, val sourceLang: String, val targetLang: String)

    fun add(context: Context, entry: Entry) {
        try {
            val prefs = context.prefs()
            val list = list(context).toMutableList()
            list.removeAll { it.source == entry.source && it.targetLang == entry.targetLang }
            list.add(0, entry)
            val array = JSONArray()
            list.take(10).forEach {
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

fun Context.copyToClipboard(label: String, text: String) {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

/**
 * Panel shown above the keyboard when the Translate toolbar key is tapped.
 * v2 (Ali approved all 8 ideas, 2026-12-01): selectable languages with the
 * pair remembered, live translation while typing, clear error + retry,
 * translation history, auto-copy, and the quick bar (see TranslateQuickBar).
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
    private val liveCheck: CheckBox
    private val historyContainer: LinearLayout

    private var sourceText = ""
    private var resultText = ""
    private var sourceLang = "en"
    private var targetLang = "fa"
    private var generation = 0
    private var liveRunnable: Runnable? = null

    var onInsert: ((String) -> Unit)? = null
    var onClose: (() -> Unit)? = null

    val liveEnabled get() = liveCheck.isChecked

    init {
        orientation = VERTICAL
        val pad = dp(14)
        setPadding(pad, dp(10), pad, pad)
        val prefs = context.prefs()

        val header = LinearLayout(context)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(context)
        title.text = context.getString(R.string.translate_google)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        title.setTypeface(title.typeface, Typeface.BOLD)
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        sourceChip = Button(context)
        sourceChip.setOnClickListener { showLanguageMenu(sourceChip, true) }
        header.addView(sourceChip)
        val swapButton = Button(context)
        swapButton.text = context.getString(R.string.translate_swap)
        swapButton.setOnClickListener { swapLanguages() }
        header.addView(swapButton)
        targetChip = Button(context)
        targetChip.setOnClickListener { showLanguageMenu(targetChip, false) }
        header.addView(targetChip)
        val closeButton = Button(context)
        closeButton.text = "×"
        closeButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        closeButton.setOnClickListener { onClose?.invoke() }
        header.addView(closeButton)
        addView(header)

        sourceView = TextView(context)
        sourceView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        sourceView.maxLines = 3
        val sourceParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        sourceParams.topMargin = dp(8)
        addView(sourceView, sourceParams)

        resultView = TextView(context)
        resultView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        resultView.maxLines = 4
        val resultParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        resultParams.topMargin = dp(6)
        addView(resultView, resultParams)

        val statusRow = LinearLayout(context)
        statusRow.orientation = HORIZONTAL
        statusRow.gravity = Gravity.CENTER_VERTICAL
        statusView = TextView(context)
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        statusRow.addView(statusView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        retryButton = Button(context)
        retryButton.text = context.getString(R.string.translate_retry)
        retryButton.visibility = GONE
        retryButton.setOnClickListener { runTranslation() }
        statusRow.addView(retryButton)
        addView(statusRow)

        val actions = LinearLayout(context)
        actions.orientation = HORIZONTAL
        insertButton = Button(context)
        insertButton.text = context.getString(R.string.translate_insert)
        insertButton.isEnabled = false
        insertButton.setOnClickListener {
            if (resultText.isNotEmpty()) onInsert?.invoke(resultText)
        }
        actions.addView(insertButton)
        val copyButton = Button(context)
        copyButton.text = context.getString(android.R.string.copy)
        copyButton.setOnClickListener {
            if (resultText.isNotEmpty()) {
                context.copyToClipboard("translation", resultText)
                statusView.text = context.getString(R.string.translate_copied)
            }
        }
        actions.addView(copyButton)
        addView(actions)

        val options = LinearLayout(context)
        options.orientation = HORIZONTAL
        liveCheck = CheckBox(context)
        liveCheck.text = context.getString(R.string.translate_live)
        liveCheck.isChecked = prefs.getBoolean("translate_live", false)
        liveCheck.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("translate_live", checked).apply()
        }
        options.addView(liveCheck)
        val autoCopyCheck = CheckBox(context)
        autoCopyCheck.text = context.getString(R.string.translate_auto_copy)
        autoCopyCheck.isChecked = prefs.getBoolean("translate_auto_copy", true)
        autoCopyCheck.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("translate_auto_copy", checked).apply()
        }
        options.addView(autoCopyCheck)
        val quickBarCheck = CheckBox(context)
        quickBarCheck.text = context.getString(R.string.translate_quick_bar)
        quickBarCheck.isChecked = prefs.getBoolean("translate_quick_bar", true)
        quickBarCheck.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("translate_quick_bar", checked).apply()
        }
        options.addView(quickBarCheck)
        addView(options)

        val historyTitle = TextView(context)
        historyTitle.text = context.getString(R.string.translate_history)
        historyTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        val historyTitleParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        historyTitleParams.topMargin = dp(8)
        addView(historyTitle, historyTitleParams)
        historyContainer = LinearLayout(context)
        historyContainer.orientation = VERTICAL
        addView(historyContainer)

        refreshTheme()
        updateChips()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    fun refreshTheme() {
        try {
            val colors = KeyboardTheme.getColorsForCurrentTheme(context)
            setBackgroundColor(colors.get(ColorType.MAIN_BACKGROUND))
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
        val codes = if (isSource) listOf("auto") + TranslateLangs.codes else TranslateLangs.codes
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
            runTranslation()
            true
        }
        menu.show()
    }

    /** Shows the panel content for [text] and starts translating it. */
    fun translate(text: String) {
        sourceText = text
        resultText = ""
        resultView.text = ""
        sourceView.text = text
        insertButton.isEnabled = false
        retryButton.visibility = GONE
        val resolved = TranslateLangs.resolve(context.prefs(), text)
        sourceLang = resolved.first
        targetLang = resolved.second
        updateChips()
        refreshHistory()
        if (text.isEmpty()) {
            statusView.text = context.getString(R.string.translate_empty)
            return
        }
        runTranslation()
    }

    /** Live mode: retranslates as the user keeps typing (debounced). */
    fun liveUpdate(text: String) {
        if (!liveEnabled || text == sourceText) return
        liveRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            if (liveEnabled) translate(text)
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
        runTranslation()
    }

    private fun refreshHistory() {
        historyContainer.removeAllViews()
        for (entry in TranslateHistory.list(context).take(3)) {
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
                updateChips()
            }
            historyContainer.addView(row)
        }
    }

    private fun runTranslation() {
        val text = sourceText
        if (text.isEmpty()) return
        val gen = ++generation
        val sl = sourceLang
        val tl = targetLang
        statusView.text = context.getString(R.string.translate_loading)
        retryButton.visibility = GONE
        insertButton.isEnabled = false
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
                TranslateHistory.add(context,
                    TranslateHistory.Entry(text, result, sl, tl))
                refreshHistory()
                if (context.prefs().getBoolean("translate_auto_copy", true)) {
                    context.copyToClipboard("translation", result)
                    statusView.text = context.getString(R.string.translate_copied)
                }
            }
        }
    }
}

/**
 * Slim translation bar shown in place of the suggestion strip when text is
 * selected or a sentence is finished (Ali's ideas 3 + 7). Tap the result to
 * insert it in place of the selection / sentence.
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
 * updates. Selection mode wins; otherwise a just-finished sentence is
 * offered. Dismissed or inserted texts are not offered again.
 */
object TranslateQuickBar {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingRunnable: Runnable? = null
    private var generation = 0
    private var lastHandledText = ""
    private var insertAction: (() -> Unit)? = null

    fun onSelectionChanged(ime: LatinIME, newSelStart: Int, newSelEnd: Int) {
        val switcher = KeyboardSwitcher.getInstance()
        val panel = switcher.getTranslatePanelView()
        if (switcher.isShowingTranslatePanel() && panel != null) {
            // Live mode for the open panel: feed it the current selection or
            // the sentence before the cursor.
            if (panel.liveEnabled) {
                val text = extractText(ime, newSelStart, newSelEnd)?.first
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
            if (variation == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) {
                switcher.hideTranslateMiniBar()
                return
            }
        }
        pendingRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable { evaluate(ime, newSelStart, newSelEnd) }
        pendingRunnable = runnable
        mainHandler.postDelayed(runnable, 500)
    }

    /** Returns (text, deleteLengthBeforeCursor) or null; deleteLength 0 = selection. */
    private fun extractText(ime: LatinIME, selStart: Int, selEnd: Int): Pair<String, Int>? {
        val ic = ime.currentInputConnection ?: return null
        if (selStart != selEnd) {
            val selected = ic.getSelectedText(0)?.toString()
            if (!selected.isNullOrEmpty()) return selected to 0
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
        val sentence = before.substring(start).trim()
        if (sentence.isEmpty()) return null
        return sentence to (before.length - start)
    }

    private fun evaluate(ime: LatinIME, selStart: Int, selEnd: Int) {
        val switcher = KeyboardSwitcher.getInstance()
        val bar = switcher.getTranslateMiniBar() ?: return
        val ic = ime.currentInputConnection
        if (ic == null) {
            switcher.hideTranslateMiniBar()
            return
        }
        val isSelection = selStart != selEnd
        val extracted: Pair<String, Int>?
        if (isSelection) {
            val selected = ic.getSelectedText(0)?.toString()
            extracted = if (selected.isNullOrEmpty()) null else selected to 0
        } else {
            val before = ic.getTextBeforeCursor(1000, 0)?.toString()
            extracted = when {
                before.isNullOrEmpty() -> null
                before.last() !in ".!?؟" -> null
                else -> {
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
                    if (sentence.length < 3) null
                    else sentence to (before.length - start)
                }
            }
        }
        if (extracted == null) {
            if (switcher.isShowingTranslateMiniBar()) switcher.hideTranslateMiniBar()
            return
        }
        val (text, deleteLength) = extracted
        if (text == lastHandledText) return
        if (text.length < 2 || text.length > 500) return
        val context = ime as Context
        val prefs = context.prefs()
        val (sl, tl) = TranslateLangs.resolve(prefs, text)
        val gen = ++generation
        bar.onInsert = {
            val conn = ime.currentInputConnection
            if (conn != null && bar.currentResult.isNotEmpty()) {
                conn.beginBatchEdit()
                if (deleteLength > 0) conn.deleteSurroundingText(deleteLength, 0)
                conn.commitText(bar.currentResult, 1)
                conn.endBatchEdit()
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
                TranslateHistory.add(context,
                    TranslateHistory.Entry(text, result, sl, tl))
                if (prefs.getBoolean("translate_auto_copy", true))
                    context.copyToClipboard("translation", result)
            }
        }
    }
}
