package com.tynote.tyboard.voice

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * An IME cannot show a permission dialog itself, so this invisible activity asks for the
 * microphone permission and then closes. It is only started when the user taps the mic button.
 */
class PermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (hasMic(this)) {
            finishWith(true)
            return
        }
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 42)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        finishWith(grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED)
    }

    private fun finishWith(granted: Boolean) {
        onResult?.invoke(granted)
        finish()
    }

    companion object {
        @Volatile
        var onResult: ((Boolean) -> Unit)? = null

        fun hasMic(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        fun request(context: Context) {
            val i = Intent(context, PermissionActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
        }
    }
}

/** Wraps Android's SpeechRecognizer for continuous dictation with live partial results. */
class VoiceInput(private val context: Context, private val callback: Callback) {

    enum class State { IDLE, LISTENING, ERROR }

    interface Callback {
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onState(state: State, message: String)
        fun onLevel(rmsDb: Float)
    }

    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var locale: String = ""
    private var preferOffline = true
    private var consecutiveEmpty = 0

    val isAvailable: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)
    val isActive: Boolean get() = active

    fun start(localeTag: String, offline: Boolean) {
        locale = localeTag
        preferOffline = offline
        consecutiveEmpty = 0
        if (!isAvailable) {
            callback.onState(State.ERROR, "No speech recognition service is installed on this device")
            return
        }
        if (!PermissionActivity.hasMic(context)) {
            callback.onState(State.ERROR, "Microphone permission is needed")
            return
        }
        active = true
        listen()
    }

    private fun listen() {
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(context).also { it.setRecognitionListener(listener) }
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
                if (locale.isNotEmpty()) putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
            }
            recognizer?.startListening(intent)
            callback.onState(State.LISTENING, "Listening…")
        } catch (e: Exception) {
            active = false
            callback.onState(State.ERROR, "Could not start voice input")
        }
    }

    fun stop() {
        active = false
        try {
            recognizer?.stopListening()
            recognizer?.cancel()
        } catch (e: Exception) {
        }
        callback.onState(State.IDLE, "Tap the mic to talk")
    }

    fun destroy() {
        active = false
        try {
            recognizer?.destroy()
        } catch (e: Exception) {
        }
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) = callback.onLevel(rmsdB)
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!t.isNullOrEmpty()) callback.onPartial(t)
        }

        override fun onResults(results: Bundle?) {
            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!t.isNullOrEmpty()) {
                consecutiveEmpty = 0
                callback.onFinal(t)
            }
            if (active) listen()
        }

        override fun onError(error: Int) {
            val quiet = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            if (quiet && active) {
                consecutiveEmpty++
                if (consecutiveEmpty < 3) {
                    listen()
                    return
                }
                active = false
                callback.onState(State.IDLE, "Didn't hear anything. Tap the mic to try again")
                return
            }
            active = false
            val msg = when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed"
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    "The speech service needs a connection for this language"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech service is busy, try again"
                SpeechRecognizer.ERROR_CLIENT -> "Voice input stopped"
                else -> "Voice input error ($error)"
            }
            callback.onState(State.ERROR, msg)
        }
    }
}
