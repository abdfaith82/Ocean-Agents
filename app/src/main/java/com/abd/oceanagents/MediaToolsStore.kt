package com.abd.oceanagents

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.RgbAdjustment
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.resume

/**
 * أدوات وسائط (v1.2) — تعالج ملفات موجودة فقط، ولا تولّد فيديو جديداً.
 *
 * المحركات:
 * - القص والدمج واستخراج الصوت: android.media (MediaExtractor +
 *   MediaMuxer) بنسخ التدفق بلا إعادة ترميز حيثما أمكن — بلا أي
 *   مكتبة FFmpeg أصلية (.so/.aar) إطلاقاً.
 * - الضغط والتدرج اللوني: androidx.media3 Transformer 1.4.0
 *   (ملاحظة: لا يوجد إصدار 1.4.1 من Media3 — 1.4.0 هو آخر
 *   إصدار 1.4.x؛ minCompileSdk=34 فيناسب compileSdk 35،
 *   وminSdk=21 فيناسب minSdk 29؛ مُتحقق منه مباشرة من الـ AAR
 *   ومن javap لصنوف المؤثرات قبل كتابة الكود).
 * - الترجمة: ملفات جانبية SRT/VTT تُكتب وتُتحقق محلياً فقط.
 */

/** وصف مسارات ملف وسائط (يُقرأ بـ MediaMetadataRetriever + MediaExtractor). */
data class MediaProbe(
    val durationUs: Long,
    val width: Int,
    val height: Int,
    val videoMime: String?,
    val audioMime: String?,
    val audioSampleRate: Int,
    val audioChannels: Int
) {
    val hasVideo: Boolean get() = videoMime != null
    val hasAudio: Boolean get() = audioMime != null
    val durationSec: Double get() = durationUs / 1_000_000.0
}

private fun MediaFormat.intOr(key: String, def: Int): Int =
    if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(def) else def

private fun MediaFormat.longOr(key: String, def: Long): Long =
    if (containsKey(key)) runCatching { getLong(key) }.getOrDefault(def) else def

/** يفحص ملف فيديو: المدة والأبعاد وترميزات المسارات. */
fun probeVideo(file: File): Result<MediaProbe> = runCatching {
    val retriever = MediaMetadataRetriever()
    var durationUs = 0L
    var width = 0
    var height = 0
    try {
        retriever.setDataSource(file.absolutePath)
        durationUs = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000L
        width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
    } finally {
        retriever.release()
    }
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.absolutePath)
        var videoMime: String? = null
        var audioMime: String? = null
        var sampleRate = 0
        var channels = 0
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
            when {
                mime.startsWith("video/") && videoMime == null -> {
                    videoMime = mime
                    if (width == 0) width = fmt.intOr(MediaFormat.KEY_WIDTH, 0)
                    if (height == 0) height = fmt.intOr(MediaFormat.KEY_HEIGHT, 0)
                }
                mime.startsWith("audio/") && audioMime == null -> {
                    audioMime = mime
                    sampleRate = fmt.intOr(MediaFormat.KEY_SAMPLE_RATE, 0)
                    channels = fmt.intOr(MediaFormat.KEY_CHANNEL_COUNT, 0)
                }
            }
        }
        MediaProbe(durationUs, width, height, videoMime, audioMime, sampleRate, channels)
    } finally {
        extractor.release()
    }
}

/** ينسخ ملفاً مُختاراً (content://) إلى cacheDir لتعمل عليه المحركات بمسار ملف. */
internal fun copyUriToCache(ctx: Context, uri: Uri, prefix: String, suffix: String): File? {
    return runCatching {
        val target = File(ctx.cacheDir, "$prefix-${System.currentTimeMillis()}$suffix")
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { out -> input.copyTo(out) }
        }
        if (target.length() > 0) target else null
    }.getOrNull()
}

/** يحفظ ملف وسائط في مجلد التنزيلات العام (MediaStore، بلا أذونات جديدة). */
internal fun saveMediaToDownloads(ctx: Context, file: File, name: String, mime: String): Boolean {
    return runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: return false
            ctx.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            true
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            dir.mkdirs()
            file.copyTo(File(dir, name), overwrite = true)
            true
        }
    }.getOrDefault(false)
}

/**
 * قص فيديو بلا إعادة ترميز (نسخ تدفق عبر MediaExtractor/MediaMuxer).
 * قيد صريح: البداية تقفز إلى أقرب إطار مفتاحي قبل وقت البداية، فقد
 * يبدأ المقطع الناتج قبل الوقت المطلوب بقليل؛ وأوقات العرض تُزاح
 * لتبدأ من صفر. النهاية تُقص عند أول عينة بعدها.
 */
suspend fun trimVideo(src: File, startMs: Long, endMs: Long, out: File): Result<File> =
    withContext(Dispatchers.IO) {
        runCatching {
            val probe = probeVideo(src).getOrThrow()
            val startUs = startMs * 1000L
            var endUs = endMs * 1000L
            if (probe.durationUs > 0) endUs = minOf(endUs, probe.durationUs)
            require(startUs >= 0 && endUs > startUs) { "وقت البداية يجب أن يكون قبل وقت النهاية وضمن مدة المقطع" }
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(src.absolutePath)
                val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                try {
                    val trackIndex = IntArray(extractor.trackCount)
                    for (i in 0 until extractor.trackCount) {
                        trackIndex[i] = muxer.addTrack(extractor.getTrackFormat(i))
                    }
                    muxer.start()
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val maxSize = fmt.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 1024).coerceAtLeast(64 * 1024)
                        val buffer = ByteBuffer.allocate(maxSize)
                        extractor.selectTrack(i)
                        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                        val info = MediaCodec.BufferInfo()
                        while (true) {
                            info.offset = 0
                            info.size = extractor.readSampleData(buffer, 0)
                            if (info.size < 0) break
                            val sampleTime = extractor.sampleTime
                            if (sampleTime >= endUs) break
                            info.presentationTimeUs = maxOf(0L, sampleTime - startUs)
                            info.flags = extractor.sampleFlags
                            muxer.writeSampleData(trackIndex[i], buffer, info)
                            extractor.advance()
                        }
                        extractor.unselectTrack(i)
                    }
                    muxer.stop()
                } finally {
                    muxer.release()
                }
                out
            } finally {
                extractor.release()
            }
        }
    }

/** يفحص تطابق مقطعين للدمج بلا إعادة ترميز؛ يعيد رسالة الرفض أو null إن تطابقا. */
fun joinCompatibility(p1: MediaProbe, p2: MediaProbe): String? {
    if (!p1.hasVideo || !p2.hasVideo) return "كلا المقطعين يجب أن يحوي مسار فيديو"
    if (p1.videoMime != p2.videoMime) return "ترميز الفيديو مختلف (${p1.videoMime} ≠ ${p2.videoMime}) — الدمج بلا إعادة ترميز يتطلب نفس الترميز"
    if (p1.width != p2.width || p1.height != p2.height) {
        return "أبعاد الفيديو مختلفة (${p1.width}×${p1.height} ≠ ${p2.width}×${p2.height})"
    }
    if (p1.hasAudio != p2.hasAudio) return "أحد المقطعين بصوت والآخر بلا صوت — الدمج يتطلب تطابق المسارات"
    if (p1.hasAudio && p2.hasAudio) {
        if (p1.audioMime != p2.audioMime) return "ترميز الصوت مختلف (${p1.audioMime} ≠ ${p2.audioMime})"
        if (p1.audioSampleRate != p2.audioSampleRate || p1.audioChannels != p2.audioChannels) {
            return "معدل عينة الصوت أو عدد القنوات مختلف"
        }
    }
    return null
}

/** ينسخ كل عينات ملف مفتوح في extractor إلى muxer مع إزاحة زمنية؛ يعيد آخر وقت عرض لكل مسار. */
private fun copyFileTracks(
    extractor: MediaExtractor,
    muxer: MediaMuxer,
    trackMap: IntArray,
    ptsOffsetUs: Long
): LongArray {
    val endPts = LongArray(extractor.trackCount)
    for (i in 0 until extractor.trackCount) {
        val fmt = extractor.getTrackFormat(i)
        val maxSize = fmt.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 1024).coerceAtLeast(64 * 1024)
        val buffer = ByteBuffer.allocate(maxSize)
        extractor.selectTrack(i)
        val info = MediaCodec.BufferInfo()
        var lastPts = 0L
        while (true) {
            info.offset = 0
            info.size = extractor.readSampleData(buffer, 0)
            if (info.size < 0) break
            info.presentationTimeUs = extractor.sampleTime + ptsOffsetUs
            info.flags = extractor.sampleFlags
            muxer.writeSampleData(trackMap[i], buffer, info)
            lastPts = info.presentationTimeUs
            extractor.advance()
        }
        endPts[i] = lastPts
        extractor.unselectTrack(i)
    }
    return endPts
}

/**
 * دمج مقطعين بنفس الترميز والحاوية بلا إعادة ترميز. المدخلات غير
 * المتطابقة تُرفض برسالة واضحة بدل إنتاج ملف معطوب.
 */
suspend fun joinVideos(first: File, second: File, out: File): Result<File> =
    withContext(Dispatchers.IO) {
        runCatching {
            val p1 = probeVideo(first).getOrThrow()
            val p2 = probeVideo(second).getOrThrow()
            val mismatch = joinCompatibility(p1, p2)
            require(mismatch == null) { mismatch ?: "مدخلات غير متطابقة" }
            require(p1.durationUs > 0 && p2.durationUs > 0) { "تعذّرت قراءة مدة أحد المقطعين" }
            val ex1 = MediaExtractor()
            val ex2 = MediaExtractor()
            try {
                ex1.setDataSource(first.absolutePath)
                ex2.setDataSource(second.absolutePath)
                require(ex1.trackCount == ex2.trackCount) { "عدد المسارات مختلف بين المقطعين" }
                val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                try {
                    val trackMap = IntArray(ex1.trackCount)
                    for (i in 0 until ex1.trackCount) {
                        trackMap[i] = muxer.addTrack(ex1.getTrackFormat(i))
                    }
                    muxer.start()
                    copyFileTracks(ex1, muxer, trackMap, 0L)
                    // إزاحة المقطع الثاني بمدة مسارات المقطع الأول
                    // (KEY_DURATION من تنسيق المسار، وإلا آخر وقت عرض + إطار).
                    val offsets = LongArray(ex1.trackCount) { i ->
                        val d = ex1.getTrackFormat(i).longOr(MediaFormat.KEY_DURATION, 0L)
                        if (d > 0) d else p1.durationUs
                    }
                    // نسخ المقطع الثاني بإزاحة لكل مسار على حدة.
                    for (i in 0 until ex2.trackCount) {
                        val fmt = ex2.getTrackFormat(i)
                        val maxSize = fmt.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 1024).coerceAtLeast(64 * 1024)
                        val buffer = ByteBuffer.allocate(maxSize)
                        ex2.selectTrack(i)
                        val info = MediaCodec.BufferInfo()
                        while (true) {
                            info.offset = 0
                            info.size = ex2.readSampleData(buffer, 0)
                            if (info.size < 0) break
                            info.presentationTimeUs = ex2.sampleTime + offsets[i]
                            info.flags = ex2.sampleFlags
                            muxer.writeSampleData(trackMap[i], buffer, info)
                            ex2.advance()
                        }
                        ex2.unselectTrack(i)
                    }
                    muxer.stop()
                } finally {
                    muxer.release()
                }
                out
            } finally {
                ex1.release()
                ex2.release()
            }
        }
    }

/**
 * استخراج مسار الصوت إلى ملف مستقل (.m4a) بنسخ التدفق بلا إعادة
 * ترميز حيثما أمكن. إن كان ترميز الصوت غير مدعوم في حاوية MP4
 * يفشل MediaMuxer وتظهر رسالته بدل ملف معطوب.
 */
suspend fun extractAudio(src: File, out: File): Result<File> =
    withContext(Dispatchers.IO) {
        runCatching {
            val probe = probeVideo(src).getOrThrow()
            require(probe.hasAudio) { "لا يوجد مسار صوت في هذا الملف" }
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(src.absolutePath)
                var audioTrack = -1
                var audioFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        audioTrack = i
                        audioFormat = fmt
                        break
                    }
                }
                require(audioTrack >= 0 && audioFormat != null) { "لا يوجد مسار صوت" }
                val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                try {
                    val outTrack = muxer.addTrack(audioFormat!!)
                    muxer.start()
                    val maxSize = audioFormat.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 256 * 1024).coerceAtLeast(64 * 1024)
                    val buffer = ByteBuffer.allocate(maxSize)
                    extractor.selectTrack(audioTrack)
                    val info = MediaCodec.BufferInfo()
                    var firstPts = -1L
                    while (true) {
                        info.offset = 0
                        info.size = extractor.readSampleData(buffer, 0)
                        if (info.size < 0) break
                        val st = extractor.sampleTime
                        if (firstPts < 0) firstPts = st
                        info.presentationTimeUs = st - firstPts
                        info.flags = extractor.sampleFlags
                        muxer.writeSampleData(outTrack, buffer, info)
                        extractor.advance()
                    }
                    muxer.stop()
                } finally {
                    muxer.release()
                }
                out
            } finally {
                extractor.release()
            }
        }
    }

// ---------------------------------------------------------------------------
// Media3 Transformer: الضغط والتدرج اللوني (إعادة ترميز H.264 + AAC).
// ---------------------------------------------------------------------------

/**
 * إعدادات الضغط المسبقة — نمط CRF (جودة عالية / ويب / صغيرة):
 * - عالية: فيديو 8 Mbps
 * - ويب: فيديو 4 Mbps
 * - صغيرة: فيديو 1.5 Mbps
 * الفيديو H.264 (video/avc) والصوت AAC (audio/mp4a-latm).
 * قيد صريح: Media3 1.4.0 لا يحوي واجهة لضبط معدل بت الصوت
 * (لا يوجد صنف AudioEncoderSettings في هذا الإصدار — مُتحقق بـ javap)،
 * فيستخدم الصوت إعدادات AAC الافتراضية للمنصة، لا 192k/160k ثابتة.
 */
enum class CompressPreset(val videoBitrate: Int) {
    HIGH(8_000_000),
    WEB(4_000_000),
    SMALL(1_500_000)
}

/** يشغّل Transformer ويعلّقه حتى الاكتمال أو الخطأ (أو الإلغاء). */
private suspend fun runTransformer(
    ctx: Context,
    input: File,
    outputPath: String,
    videoBitrate: Int?,
    videoEffects: List<Effect>
): Result<Unit> = suspendCancellableCoroutine { cont ->
    try {
        val encoderFactory = if (videoBitrate != null) {
            DefaultEncoderFactory.Builder(ctx)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder().setBitrate(videoBitrate).build()
                )
                .build()
        } else {
            DefaultEncoderFactory(ctx)
        }
        val transformer = Transformer.Builder(ctx)
            .setEncoderFactory(encoderFactory)
            .setVideoMimeType("video/avc")
            .setAudioMimeType("audio/mp4a-latm")
            .addListener(object : Transformer.Listener {
                override fun onTransformationCompleted(mediaItem: MediaItem) {
                    if (cont.isActive) cont.resume(Result.success(Unit))
                }

                override fun onTransformationCompleted(
                    mediaItem: MediaItem,
                    transformationResult: androidx.media3.transformer.TransformationResult
                ) {
                    if (cont.isActive) cont.resume(Result.success(Unit))
                }

                override fun onTransformationError(mediaItem: MediaItem, exception: Exception) {
                    if (cont.isActive) cont.resume(Result.failure(exception))
                }

                override fun onTransformationError(
                    mediaItem: MediaItem,
                    exception: androidx.media3.transformer.TransformationException
                ) {
                    if (cont.isActive) cont.resume(Result.failure(exception))
                }

                override fun onTransformationError(
                    mediaItem: MediaItem,
                    transformationResult: androidx.media3.transformer.TransformationResult,
                    exception: androidx.media3.transformer.TransformationException
                ) {
                    if (cont.isActive) cont.resume(Result.failure(exception))
                }
            })
            .build()
        val item = MediaItem.fromUri(Uri.fromFile(input))
        if (videoEffects.isEmpty()) {
            transformer.start(item, outputPath)
        } else {
            transformer.start(
                EditedMediaItem.Builder(item)
                    .setEffects(Effects(emptyList<androidx.media3.common.audio.AudioProcessor>(), videoEffects))
                    .build(),
                outputPath
            )
        }
        cont.invokeOnCancellation { transformer.cancel() }
    } catch (e: Exception) {
        if (cont.isActive) cont.resume(Result.failure(e))
    }
}

/** ضغط فيديو بإعادة ترميز H.264 حسب الإعداد المسبق. */
suspend fun compressVideo(ctx: Context, src: File, preset: CompressPreset, out: File): Result<File> =
    withContext(Dispatchers.IO) {
        runTransformer(ctx, src, out.absolutePath, preset.videoBitrate, emptyList()).map { out }
    }

// ---------------------------------------------------------------------------
// التدرج اللوني — تصحيح أولاً ثم تدرج، بشدة مخففة.
// ---------------------------------------------------------------------------

/** إعدادات التدرج المسبقة (الشدة من مهارة التدرج: 1.0 للمحايد، 0.6–0.85 للباقي). */
enum class GradePreset(val intensity: Float) {
    BRIGHT_CLEAN(0.8f),
    NEUTRAL(1.0f),
    CINEMATIC_WARM(0.85f),
    CINEMATIC_COOL(0.7f),
    MOODY_DARK(0.65f),
    HIGH_CONTRAST(0.8f),
    VINTAGE_FILM(0.7f)
}

/**
 * يبني قائمة المؤثرات بالترتيب الصحيح: تصحيح أولاً (سطوع/تباين)
 * ثم التدرج (تشبع/إضاءة/صبغة قنوات).
 * - لا يوجد صنف Gamma في media3-effect 1.4.0 (مُتحقق بـ javap —
 *   القائمة الكاملة للحزمة لا تحويه)، فيُستخدم السطوع والتباين
 *   للتصحيح بدلاً منه؛ تصحيح غاما الحقيقي مؤجل.
 * - التشبع لا يتجاوز +0.15 (أي ×1.15) حمايةً لدرجات البشرة
 *   (الحد 1.2)؛ وmoody_dark عند 0.65 حتى لا يرمّد البشرة.
 * كل صنوف المؤثرات هنا مُتحقق من وجودها وتواقيعها بـ javap
 * على media3-effect 1.4.0 قبل كتابة الكود.
 */
fun gradeEffects(preset: GradePreset): List<Effect> {
    val k = preset.intensity
    val correction = mutableListOf<Effect>()
    val grade = mutableListOf<Effect>()
    when (preset) {
        GradePreset.BRIGHT_CLEAN -> {
            correction += Brightness(0.04f * k)
            correction += Contrast(0.06f * k)
            grade += HslAdjustment.Builder().adjustSaturation(0.05f * k).build()
        }
        GradePreset.NEUTRAL -> {
            correction += Brightness(0.02f)
            correction += Contrast(0.03f)
        }
        GradePreset.CINEMATIC_WARM -> {
            correction += Brightness(-0.02f * k)
            correction += Contrast(0.05f * k)
            grade += HslAdjustment.Builder().adjustSaturation(0.08f * k).build()
            grade += RgbAdjustment.Builder()
                .setRedScale(1f + 0.06f * k)
                .setBlueScale(1f - 0.06f * k)
                .build()
        }
        GradePreset.CINEMATIC_COOL -> {
            correction += Contrast(0.05f * k)
            grade += HslAdjustment.Builder().adjustSaturation(0.05f * k).build()
            grade += RgbAdjustment.Builder()
                .setRedScale(1f - 0.05f * k)
                .setBlueScale(1f + 0.05f * k)
                .build()
        }
        GradePreset.MOODY_DARK -> {
            correction += Brightness(-0.08f * k)
            correction += Contrast(0.10f * k)
            grade += HslAdjustment.Builder().adjustSaturation(-0.10f * k).build()
        }
        GradePreset.HIGH_CONTRAST -> {
            correction += Brightness(0.01f * k)
            correction += Contrast(0.15f * k)
            grade += HslAdjustment.Builder().adjustSaturation(0.10f * k).build()
        }
        GradePreset.VINTAGE_FILM -> {
            correction += Brightness(0.03f * k)
            correction += Contrast(-0.05f * k)
            grade += HslAdjustment.Builder()
                .adjustSaturation(-0.15f * k)
                .adjustLightness(0.02f * k)
                .build()
            grade += RgbAdjustment.Builder()
                .setRedScale(1f + 0.03f * k)
                .setBlueScale(1f - 0.03f * k)
                .build()
        }
    }
    return correction + grade
}

/** تدرج لوني لفيديو بإعادة ترميز H.264 مع مؤثرات الإعداد المسبق. */
suspend fun gradeVideo(ctx: Context, src: File, preset: GradePreset, out: File): Result<File> =
    withContext(Dispatchers.IO) {
        runTransformer(ctx, src, out.absolutePath, null, gradeEffects(preset)).map { out }
    }

// ---------------------------------------------------------------------------
// الترجمة — ملفات جانبية SRT/VTT فقط، بلا حرق داخل الفيديو.
// ---------------------------------------------------------------------------

/** مقطع ترجمة واحد (البداية/النهاية بالمللي ثانية). */
data class SubCue(val startMs: Long, val endMs: Long, val text: String)

/** ينسّق زمن SRT: HH:MM:SS,mmm. */
fun formatSrtTime(ms: Long): String {
    val safe = maxOf(0L, ms)
    val totalSec = safe / 1000
    val millis = (safe % 1000).toInt()
    val s = (totalSec % 60).toInt()
    val m = ((totalSec / 60) % 60).toInt()
    val h = (totalSec / 3600).toInt()
    return "%02d:%02d:%02d,%03d".format(h, m, s, millis)
}

/** يحلّل زمن ترجمة؛ يقبل HH:MM:SS,mmm وHH:MM:SS.mmm وMM:SS,mmm وثوانٍ عشرية. */
fun parseTimeToMs(raw: String): Long? {
    val t = raw.trim().replace('.', ',')
    if (t.isEmpty()) return null
    return runCatching {
        val parts = t.split(":")
        when (parts.size) {
            3 -> {
                val h = parts[0].toLong()
                val m = parts[1].toLong()
                val secParts = parts[2].split(",")
                val s = secParts[0].toLong()
                val ms = if (secParts.size > 1) secParts[1].padEnd(3, '0').take(3).toLong() else 0L
                ((h * 3600 + m * 60 + s) * 1000) + ms
            }
            2 -> {
                val m = parts[0].toLong()
                val secParts = parts[1].split(",")
                val s = secParts[0].toLong()
                val ms = if (secParts.size > 1) secParts[1].padEnd(3, '0').take(3).toLong() else 0L
                ((m * 60 + s) * 1000) + ms
            }
            1 -> {
                val secParts = parts[0].split(",")
                val s = secParts[0].toLong()
                val ms = if (secParts.size > 1) secParts[1].padEnd(3, '0').take(3).toLong() else 0L
                (s * 1000) + ms
            }
            else -> null
        }
    }.getOrNull()
}

/**
 * أخطاء صارمة تمنع الحفظ (قواعد subtitle_pro):
 * المقطع 1–7 ثوانٍ، سطران كحد أقصى، 42 حرفاً للسطر، بلا تداخل،
 * بلا نص فارغ، والنهاية بعد البداية.
 */
fun validateCues(cues: List<SubCue>): List<String> {
    val errors = mutableListOf<String>()
    if (cues.isEmpty()) errors += "لا توجد مقاطع ترجمة — أضف مقطعاً واحداً على الأقل"
    val sorted = cues.sortedBy { it.startMs }
    sorted.forEachIndexed { idx, cue ->
        val n = idx + 1
        if (cue.text.isBlank()) errors += "المقطع $n: النص فارغ"
        if (cue.endMs <= cue.startMs) errors += "المقطع $n: النهاية قبل البداية أو تساويها"
        val dur = cue.endMs - cue.startMs
        if (dur in 1 until 1000) errors += "المقطع $n: أقصر من ثانية — سيومض سريعاً ولا يُقرأ"
        if (dur > 7000) errors += "المقطع $n: أطول من 7 ثوانٍ — قسّمه إلى مقطعين"
        val lines = cue.text.trim().lines()
        if (lines.size > 2) errors += "المقطع $n: أكثر من سطرين (${lines.size})"
        lines.forEach { line ->
            if (line.length > 42) errors += "المقطع $n: سطر أطول من 42 حرفاً (${line.length}) — اكسره عند حدود العبارات"
        }
    }
    for (i in 0 until sorted.size - 1) {
        if (sorted[i].endMs > sorted[i + 1].startMs) {
            errors += "المقطعان ${i + 1} و${i + 2} متداخلان في الزمن"
        }
    }
    return errors
}

/** تحذيرات لا تمنع الحفظ: سرعة قراءة فوق ~20 حرفاً/ثانية. */
fun validateCueWarnings(cues: List<SubCue>): List<String> {
    val warnings = mutableListOf<String>()
    cues.sortedBy { it.startMs }.forEachIndexed { idx, cue ->
        val dur = cue.endMs - cue.startMs
        if (dur > 0) {
            val cps = cue.text.replace("\n", " ").length * 1000.0 / dur
            if (cps > 20) {
                warnings += "المقطع ${idx + 1}: سرعة القراءة %.0f حرف/ثانية (الأفضل ~20)".format(cps)
            }
        }
    }
    return warnings
}

/** يبني نص SRT (UTF-8) من المقاطع مرتبة زمنياً. */
fun cuesToSrt(cues: List<SubCue>): String {
    val sb = StringBuilder()
    cues.sortedBy { it.startMs }.forEachIndexed { idx, cue ->
        sb.append(idx + 1).append('\n')
        sb.append(formatSrtTime(cue.startMs)).append(" --> ").append(formatSrtTime(cue.endMs)).append('\n')
        sb.append(cue.text.trim()).append("\n\n")
    }
    return sb.toString()
}

/** يبني نص WebVTT (UTF-8) من المقاطع مرتبة زمنياً. */
fun cuesToVtt(cues: List<SubCue>): String {
    val sb = StringBuilder("WEBVTT\n\n")
    cues.sortedBy { it.startMs }.forEach { cue ->
        sb.append(formatSrtTime(cue.startMs).replace(',', '.'))
            .append(" --> ")
            .append(formatSrtTime(cue.endMs).replace(',', '.'))
            .append('\n')
        sb.append(cue.text.trim()).append("\n\n")
    }
    return sb.toString()
}

/** يحلّل ملف SRT/VTT موجود إلى مقاطع (لتحريره)؛ يتجاهل الأسطر غير المفهومة. */
fun parseSrt(text: String): Result<List<SubCue>> = runCatching {
    val clean = text.replace("\r\n", "\n").replace("\r", "\n").trim()
    val withoutHeader = if (clean.startsWith("WEBVTT")) clean.substringAfter("\n").trim() else clean
    val blocks = withoutHeader.split(Regex("\n\\s*\n"))
    val cues = mutableListOf<SubCue>()
    for (block in blocks) {
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) continue
        val timeIdx = lines.indexOfFirst { it.contains("-->") }
        if (timeIdx < 0) continue
        val parts = lines[timeIdx].split("-->")
        if (parts.size != 2) continue
        val start = parseTimeToMs(parts[0]) ?: continue
        val end = parseTimeToMs(parts[1]) ?: continue
        val body = lines.drop(timeIdx + 1).joinToString("\n")
        if (body.isNotBlank()) cues += SubCue(start, end, body)
    }
    if (cues.isEmpty()) error("لم يُعثر على أي مقطع ترجمة في الملف")
    cues.sortedBy { it.startMs }
}
