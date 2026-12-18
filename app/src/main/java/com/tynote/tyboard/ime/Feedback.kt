package com.tynote.tyboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Key click sound synthesised on the device (no audio files shipped) and played with our own volume. */
class KeyClick(private val context: Context) {
    private var pool: SoundPool? = null
    private var soundId = 0
    @Volatile
    private var loaded = false

    fun ensure() {
        if (pool != null) return
        try {
            val file = File(context.cacheDir, "key_click.wav")
            if (!file.exists() || file.length() == 0L) file.writeBytes(buildWav())
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val p = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build()
            p.setOnLoadCompleteListener { _, _, status -> loaded = status == 0 }
            soundId = p.load(file.absolutePath, 1)
            pool = p
        } catch (e: Exception) {
            pool = null
        }
    }

    fun play(volume: Float, rate: Float = 1f) {
        if (!loaded) return
        pool?.play(soundId, volume, volume, 1, 0, rate)
    }

    fun release() {
        pool?.release()
        pool = null
        loaded = false
    }

    private fun buildWav(): ByteArray {
        val rate = 22050
        val n = (rate * 0.03).toInt()
        val pcm = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / rate
            val env = exp(-t * 160.0)
            val v = sin(2.0 * PI * 1900.0 * t) * 0.8 + sin(2.0 * PI * 950.0 * t) * 0.3
            pcm[i] = (v * env * 30000.0).toInt().coerceIn(-32768, 32767).toShort()
        }
        val dataLen = n * 2
        val buf = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray())
        buf.putInt(36 + dataLen)
        buf.put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray())
        buf.putInt(16)
        buf.putShort(1)
        buf.putShort(1)
        buf.putInt(rate)
        buf.putInt(rate * 2)
        buf.putShort(2)
        buf.putShort(16)
        buf.put("data".toByteArray())
        buf.putInt(dataLen)
        for (s in pcm) buf.putShort(s)
        return buf.array()
    }
}

class Haptics(private val context: Context) {
    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    @Suppress("DEPRECATION")
    fun tap(ms: Int) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(ms.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                v.vibrate(ms.toLong())
            }
        } catch (e: Exception) {
            // vibration is best-effort
        }
    }
}

/** Custom keyboard background picked by the user, stored privately inside the app. */
object BackgroundImage {
    fun file(context: Context): File = File(context.filesDir, "keyboard_bg.jpg")

    /** Copies and downsizes the picked image into app storage. Returns true on success. */
    fun save(context: Context, uri: Uri): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / sample > 1600) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return false
            file(context).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            bmp.recycle()
            true
        } catch (e: Exception) {
            false
        }
    }

    fun load(context: Context): Bitmap? {
        val f = file(context)
        if (!f.exists()) return null
        return try {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeFile(f.absolutePath, opts)
        } catch (e: Exception) {
            null
        }
    }

    fun delete(context: Context) {
        file(context).delete()
    }
}
