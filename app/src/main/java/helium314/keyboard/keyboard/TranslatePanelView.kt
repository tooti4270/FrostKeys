/*
 * Parwani: Google Translate panel for the toolbar.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package helium314.keyboard.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Panel shown above the keyboard when the Translate toolbar key is tapped.
 * Takes the selected text (or the text just typed), translates it between
 * Persian and English with the free Google Translate endpoint, and lets the
 * user insert the result into the editor or copy it.
 */
class TranslatePanelView(context: Context) : LinearLayout(context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private val directionView: TextView
    private val sourceView: TextView
    private val resultView: TextView
    private val statusView: TextView
    private val insertButton: Button

    private var sourceText = ""
    private var resultText = ""
    private var sourceLang = "en"
    private var targetLang = "fa"
    private var generation = 0

    var onInsert: ((String) -> Unit)? = null
    var onClose: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        val pad = dp(14)
        setPadding(pad, dp(10), pad, pad)

        val header = LinearLayout(context)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(context)
        title.text = context.getString(R.string.translate_google)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        title.setTypeface(title.typeface, Typeface.BOLD)
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        directionView = TextView(context)
        directionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        header.addView(directionView)
        val swapButton = Button(context)
        swapButton.text = context.getString(R.string.translate_swap)
        swapButton.setOnClickListener { swapLanguages() }
        header.addView(swapButton)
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

        statusView = TextView(context)
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        addView(statusView)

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
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("translation", resultText))
                statusView.text = context.getString(R.string.translate_copied)
            }
        }
        actions.addView(copyButton)
        addView(actions)

        refreshTheme()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    fun refreshTheme() {
        try {
            val colors = KeyboardTheme.getColorsForCurrentTheme(context)
            setBackgroundColor(colors.get(ColorType.MAIN_BACKGROUND))
            val textColor = colors.get(ColorType.KEY_TEXT)
            sourceView.setTextColor(textColor)
            resultView.setTextColor(textColor)
            directionView.setTextColor(textColor)
            statusView.setTextColor(textColor)
        } catch (e: Exception) {
            // Keep default colors if the theme cannot be resolved yet.
        }
    }

    /** Shows the panel content for [text] and starts translating it. */
    fun translate(text: String) {
        sourceText = text
        resultText = ""
        resultView.text = ""
        sourceView.text = text
        insertButton.isEnabled = false
        if (text.isEmpty()) {
            statusView.text = context.getString(R.string.translate_empty)
            updateDirectionLabel()
            return
        }
        if (text.any { it in '؀'..'ۿ' }) {
            sourceLang = "fa"
            targetLang = "en"
        } else {
            sourceLang = "en"
            targetLang = "fa"
        }
        updateDirectionLabel()
        runTranslation()
    }

    private fun swapLanguages() {
        val oldSource = sourceLang
        sourceLang = targetLang
        targetLang = oldSource
        if (resultText.isNotEmpty()) {
            sourceText = resultText
            sourceView.text = sourceText
            resultText = ""
            resultView.text = ""
        }
        updateDirectionLabel()
        runTranslation()
    }

    private fun updateDirectionLabel() {
        directionView.text = if (sourceLang == "fa") "FA → EN" else "EN → FA"
    }

    private fun runTranslation() {
        val text = sourceText
        if (text.isEmpty()) return
        val gen = ++generation
        val sl = sourceLang
        val tl = targetLang
        statusView.text = context.getString(R.string.translate_loading)
        insertButton.isEnabled = false
        executor.execute {
            var translated: String? = null
            try {
                val url = URL(
                    "https://translate.googleapis.com/translate_a/single?client=gtx&sl=" + sl +
                        "&tl=" + tl + "&dt=t&q=" + URLEncoder.encode(text, "UTF-8")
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
            mainHandler.post {
                if (gen != generation) return@post
                if (result == null) {
                    statusView.text = context.getString(R.string.translate_error)
                } else {
                    resultText = result
                    resultView.text = result
                    statusView.text = ""
                    insertButton.isEnabled = true
                }
            }
        }
    }
}
