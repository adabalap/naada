package com.adabala.naada.playback

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.adabala.naada.data.NaadaApi
import com.adabala.naada.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The song the ringtone screen is working on (handed over by the song menu). */
object RingtoneTarget { var song: Song? = null }

/**
 * Cuts a part of a song into a ringtone (AAC .m4a), saves it to the phone's
 * Ringtones folder, and sets it for a contact or as the phone's ringtone.
 */
@OptIn(UnstableApi::class)
object RingtoneMaker {
    const val MIN_MS = 5_000L
    const val MAX_MS = 40_000L

    suspend fun streamUrl(api: NaadaApi, song: Song): String =
        withContext(Dispatchers.IO) { if (song.url.startsWith("https://")) song.url else api.streamUrlBlocking(song.id) }

    /** Cut [startMs, endMs) of the song; optional gentle fade at both ends. */
    suspend fun cut(context: Context, api: NaadaApi, song: Song, startMs: Long, endMs: Long, fade: Boolean): File {
        val url = streamUrl(api, song)
        val dir = File(context.cacheDir, "ringtones").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "naada_${song.id}_$startMs.m4a")
        val item = MediaItem.Builder().setUri(url)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()
            ).build()
        val effects = if (fade) Effects(listOf<AudioProcessor>(FadeProcessor(endMs - startMs, 1500)), emptyList()) else Effects.EMPTY
        val edited = EditedMediaItem.Builder(item).setRemoveVideo(true).setEffects(effects).build()
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val t = Transformer.Builder(context)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (cont.isActive) cont.resume(out)
                        }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            if (cont.isActive) cont.resumeWithException(exportException)
                        }
                    })
                    .build()
                t.start(edited, out.absolutePath)
                cont.invokeOnCancellation { t.cancel() }
            }
        }
    }

    /** Put the file in the phone's Ringtones so it also shows in the system ringtone list. */
    suspend fun publish(context: Context, file: File, title: String): Uri = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        val name = title.replace(Regex("[\\\\/:*?\"<>|]"), " ").take(60).trim() + " (Naada)"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.m4a")
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.TITLE, name)
            put(MediaStore.Audio.Media.IS_RINGTONE, true)
            put(MediaStore.Audio.Media.IS_NOTIFICATION, false)
            put(MediaStore.Audio.Media.IS_ALARM, false)
            put(MediaStore.Audio.Media.IS_MUSIC, false)
        }
        if (Build.VERSION.SDK_INT >= 29) {
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_RINGTONES)
            values.put(MediaStore.MediaColumns.IS_PENDING, 1)
            val uri = cr.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: error("Couldn't save to Ringtones")
            cr.openOutputStream(uri)?.use { o -> file.inputStream().use { it.copyTo(o) } } ?: error("Couldn't write the ringtone")
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RINGTONES).apply { mkdirs() }
            val dest = File(dir, "$name.m4a")
            file.copyTo(dest, overwrite = true)
            @Suppress("DEPRECATION")
            values.put(MediaStore.MediaColumns.DATA, dest.absolutePath)
            @Suppress("DEPRECATION")
            cr.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: error("Couldn't save to Ringtones")
        }
    }

    /** Returns the contact's name when it worked. */
    fun setForContact(context: Context, contactUri: Uri, ringtone: Uri): String? {
        val cr = context.contentResolver
        val (id, name) = cr.query(contactUri, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getLong(0) to (it.getString(1) ?: "") else null } ?: return null
        val values = ContentValues().apply { put(ContactsContract.Contacts.CUSTOM_RINGTONE, ringtone.toString()) }
        val ok = cr.update(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id), values, null, null) > 0
        return if (ok) name.ifBlank { "this contact" } else null
    }

    fun canSetDefault(context: Context) = Settings.System.canWrite(context)

    fun setAsPhoneRingtone(context: Context, ringtone: Uri) =
        RingtoneManager.setActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE, ringtone)
}

/** Fades the first and last [fadeMs] of a clip so the ringtone doesn't start or stop with a jolt. */
@OptIn(UnstableApi::class)
private class FadeProcessor(private val durationMs: Long, private val fadeMs: Long) : BaseAudioProcessor() {
    private var frame = 0L
    private var rate = 44_100
    private var channels = 2

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        rate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frameBytes = 2 * channels
        val out = replaceOutputBuffer(inputBuffer.remaining() - inputBuffer.remaining() % frameBytes)
        val total = durationMs * rate / 1000
        val fade = (fadeMs * rate / 1000).coerceAtLeast(1)
        while (inputBuffer.remaining() >= frameBytes) {
            val gain = minOf(1f, frame.toFloat() / fade, (total - frame).toFloat() / fade).coerceIn(0f, 1f)
            repeat(channels) {
                out.putShort((inputBuffer.short * gain).toInt().coerceIn(-32768, 32767).toShort())
            }
            frame++
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    override fun onReset() { frame = 0 }
}
