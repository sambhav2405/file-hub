package com.sambhavjain.filehub

import android.content.Context
import android.net.Uri
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import java.io.File

/** Video -> MP4 (H.264/AAC) and audio -> M4A (AAC) using Media3 Transformer. MP3 output is not offered: no licence-clean encoder exists on Android. */
object MediaConv {
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    suspend fun run(ctx: Context, uri: Uri, audioOnly: Boolean, height: Int, onProgress: (Float) -> Unit, onStart: (Transformer) -> Unit): Saved {
        val name = Conv.baseName(Conv.nameOf(ctx, uri))
        val tmp = File(ctx.cacheDir, "conv_${System.nanoTime()}.${if (audioOnly) "m4a" else "mp4"}")
        val done = CompletableDeferred<Unit>()
        var transformer: Transformer? = null
        try {
            withContext(Dispatchers.Main) {
                val fx = ArrayList<Effect>()
                if (!audioOnly && height > 0) fx += Presentation.createForHeight(height)
                val item = EditedMediaItem.Builder(MediaItem.fromUri(uri)).setRemoveVideo(audioOnly)
                    .setEffects(Effects(emptyList(), fx)).build()
                val t = Transformer.Builder(ctx)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .apply { if (!audioOnly) setVideoMimeType(MimeTypes.VIDEO_H264) }
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) { done.complete(Unit) }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            done.completeExceptionally(IllegalStateException("This file could not be converted (${exportException.errorCodeName})"))
                        }
                    }).build()
                transformer = t; onStart(t)
                t.start(item, tmp.absolutePath)
                launch {
                    val h = ProgressHolder()
                    while (isActive && !done.isCompleted) {
                        if (t.getProgress(h) != Transformer.PROGRESS_STATE_NOT_STARTED) onProgress(h.progress / 100f)
                        delay(300)
                    }
                }
            }
            done.await()
            return Conv.save(ctx, "$name.${if (audioOnly) "m4a" else "mp4"}", if (audioOnly) "audio/mp4" else "video/mp4", if (audioOnly) Kind.AUDIO else Kind.VIDEO) { o -> tmp.inputStream().use { it.copyTo(o) } }
        } catch (e: CancellationException) {
            withContext(NonCancellable + Dispatchers.Main) { transformer?.cancel() }
            throw e
        } finally { tmp.delete() }
    }
}
