package com.bit.type

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.bit.data.AppSettingsDataStore
import com.bit.data.TypeSettings
import com.bit.data.TypeTone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * System-wide InputMethodService for **BIT Type** (PixelBoard Rambler + Whisper Flow port).
 * Runs cleanly side-by-side with Gboard so users can dictate clean text or rewrite into any app.
 */
class BitTypeInputMethodService : InputMethodService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var latestDictatedText = ""
    private var typeSettings = TypeSettings(enabled = true)

    private var statusTextView: TextView? = null
    private var flowMicButton: TextView? = null

    override fun onCreateInputView(): View {
        serviceScope.launch {
            typeSettings = runCatching { AppSettingsDataStore(applicationContext).typeSettings.first() }
                .getOrDefault(TypeSettings(enabled = true))
        }

        val dp = resources.displayMetrics.density
        fun px(v: Int): Int = (v * dp).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#141518"))
            setPadding(px(16), px(12), px(16), px(18))
        }

        // Top Whisper-Flow header status + live transcript preview
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, px(10))
        }

        val brandLabel = TextView(this).apply {
            text = "BIT Type · Flow"
            setTextColor(Color.parseColor("#B8C0CC"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        statusTextView = TextView(this).apply {
            text = "Tap mic to dictate with Rambler"
            setTextColor(Color.parseColor("#8E96A3"))
            textSize = 12f
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(brandLabel)
        headerRow.addView(statusTextView)
        root.addView(headerRow)

        // Tone rewrite strip
        val chipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, px(12))
        }
        listOf(
            "Fix" to TypeTone.PROOFREAD,
            "Concise" to TypeTone.CONCISE,
            "Casual" to TypeTone.CASUAL,
            "Pro" to TypeTone.PROFESSIONAL
        ).forEachIndexed { idx, (label, tone) ->
            val chip = pillView(label, "#22252B", "#E6EAF0", px(12), px(6)).apply {
                setOnClickListener { applyToneRewrite(tone) }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (idx > 0) marginStart = px(8)
            }
            chipsRow.addView(chip, lp)
        }
        root.addView(chipsRow)

        // Bottom control row: Keyboard switch | Big Flow Mic | Backspace | Done
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val switchKbBtn = pillView("KB", "#22252B", "#D2D7E0", px(14), px(12)).apply {
            setOnClickListener {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showInputMethodPicker()
            }
        }
        flowMicButton = pillView("Tap to Flow", "#2F6FED", "#FFFFFF", px(20), px(14)).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setOnClickListener { toggleDictation() }
        }
        val backspaceBtn = pillView("⌫", "#22252B", "#E6EAF0", px(14), px(12)).apply {
            setOnClickListener { currentInputConnection?.deleteSurroundingText(1, 0) }
        }
        val enterBtn = pillView("↵", "#2D323B", "#FFFFFF", px(14), px(12)).apply {
            setOnClickListener {
                currentInputConnection?.sendKeyEvent(
                    android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ENTER)
                )
            }
        }

        controls.addView(switchKbBtn)
        controls.addView(
            flowMicButton,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = px(10)
                marginEnd = px(10)
            }
        )
        controls.addView(backspaceBtn)
        controls.addView(
            enterBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = px(8) }
        )

        root.addView(controls)
        return root
    }

    private fun pillView(
        label: String,
        bgHex: String,
        fgHex: String,
        padH: Int,
        padV: Int
    ): TextView {
        val dp = resources.displayMetrics.density
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = 999f * dp
        }
        return TextView(this).apply {
            text = label
            setTextColor(Color.parseColor(fgHex))
            textSize = 14f
            background = bg
            setPadding(padH, padV, padH, padV)
        }
    }

    private fun toggleDictation() {
        if (isListening) {
            stopDictation()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            statusTextView?.text = "Grant Microphone permission in BIT first"
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusTextView?.text = "System speech recognizer unavailable"
            return
        }
        val sr = speechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
            speechRecognizer = it
        }
        isListening = true
        flowMicButton?.text = "Listening… Tap to finish"
        statusTextView?.text = "Listening…"

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                statusTextView?.text = "Speak naturally…"
            }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                statusTextView?.text = "Polishing…"
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!p.isNullOrBlank()) statusTextView?.text = p
            }
            override fun onResults(results: Bundle?) {
                val raw = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                val cleaned = RamblerVoiceProcessor.cleanDictation(raw, typeSettings)
                if (cleaned.isNotBlank()) {
                    latestDictatedText = cleaned
                    currentInputConnection?.commitText("$cleaned ", 1)
                    statusTextView?.text = "Inserted clean text"
                } else {
                    statusTextView?.text = "Nothing caught — tap mic again"
                }
                resetMicUi()
            }
            override fun onError(error: Int) {
                statusTextView?.text = "Tap mic to try again"
                resetMicUi()
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        runCatching { sr.startListening(intent) }.onFailure {
            statusTextView?.text = "Could not start mic"
            resetMicUi()
        }
    }

    private fun stopDictation() {
        runCatching { speechRecognizer?.stopListening() }
        resetMicUi()
    }

    private fun resetMicUi() {
        isListening = false
        flowMicButton?.text = "Tap to Flow"
    }

    private fun applyToneRewrite(tone: TypeTone) {
        val ic = currentInputConnection ?: return
        val extracted = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.text?.toString()
        val source = extracted?.takeIf { it.isNotBlank() } ?: latestDictatedText
        if (source.isBlank()) {
            statusTextView?.text = "Dictate or type text first"
            return
        }
        statusTextView?.text = "Rewriting (${tone.shortLabel})…"
        serviceScope.launch {
            val polished = RamblerVoiceProcessor.polishWithTone(applicationContext, source, tone, typeSettings)
            if (polished.isNotBlank()) {
                if (!extracted.isNullOrBlank()) {
                    ic.setSelection(0, extracted.length)
                }
                ic.commitText(polished, 1)
                latestDictatedText = polished
                statusTextView?.text = "Applied ${tone.shortLabel}"
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        serviceScope.cancel()
    }
}
