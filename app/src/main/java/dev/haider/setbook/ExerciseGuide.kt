package dev.haider.setbook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*
import java.io.IOException
import java.net.URL
import java.nio.ByteBuffer
import org.json.JSONArray

private val thumbnails = object : LruCache<String, Bitmap>(2 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

// Call from IO. The notification and gym lists share the same small first frame.
internal fun loadThumbnail(context: Context, id: String): Bitmap =
    thumbnails.get(id) ?: ImageDecoder.decodeBitmap(
        ImageDecoder.createSource(context.assets, "motion/$id.gif")
    ) { decoder, _, _ ->
        decoder.setTargetSampleSize(2)
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }.also { thumbnails.put(id, it) }

// All bundled guides have the same 320 × 220 canvas. Keep button shapes off the media.
internal const val illustrationRatio = 320f / 220f
private val illustrationPaper = Color(0xFFF3F3EB)

@Composable
fun ExerciseThumbnail(name: String, open: () -> Unit) {
    val id = exerciseMedia[name]?.illustration ?: return
    val context = LocalContext.current
    key(id) {
        val bitmap by produceState(thumbnails.get(id)) {
            if (value == null) value = withContext(Dispatchers.IO) { loadThumbnail(context, id) }
        }
        Box(Modifier.padding(end = 10.dp).height(48.dp).aspectRatio(illustrationRatio)
            .clip(RoundedCornerShape(10.dp)).background(illustrationPaper)
            .clickable(onClickLabel = "Open $name guide", onClick = open)) {
            bitmap?.let { Image(it.asImageBitmap(), "$name illustration", Modifier.fillMaxSize()) }
        }
    }
}

private val downloaded = object : LruCache<String, ByteArray>(12 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ByteArray) = value.size
}

private fun readMedia(url: URL, max: Int): ByteArray {
    require(url.protocol == "https" && url.host in setOf("raw.githubusercontent.com", "cdn.jsdelivr.net"))
    val connection = url.openConnection() as java.net.HttpURLConnection
    connection.connectTimeout = 6500
    connection.readTimeout = 9000
    connection.useCaches = false
    connection.instanceFollowRedirects = false
    try {
        if (connection.responseCode != 200) throw IOException("Exercise media unavailable")
        return connection.inputStream.use { input ->
            val bytes = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                require(count + bytes.size() <= max)
                bytes.write(chunk, 0, count)
            }
            bytes.toByteArray()
        }
    } finally {
        connection.disconnect()
    }
}

private const val gifRepo = "mohamedatef90/exercise-library"

private fun sources(repo: String, file: String) = listOf(
    "https://raw.githubusercontent.com/$repo/main/$file",
    "https://cdn.jsdelivr.net/gh/$repo@main/$file"
)

// Search in memory and use the exact GIF identifier returned by the index.
internal suspend fun findExercises(name: String): List<Exercise> = withContext(Dispatchers.IO) {
    val words = name.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
    for (address in sources(gifRepo, "exercises.json")) {
        ensureActive()
        try {
            val bytes = downloaded.get(address) ?: readMedia(URL(address), 4 * 1024 * 1024)
            val data = JSONArray(String(bytes, Charsets.UTF_8))
            downloaded.put(address, bytes)
            return@withContext (0 until data.length()).asSequence().mapNotNull { data.optJSONObject(it) }
                .filter { row -> words.all { word -> row.optString("name").contains(word, ignoreCase = true) } }
                .sortedBy { it.optString("name").length }
                .mapNotNull { runCatching { it.onlineExercise() }.getOrNull() }
                .take(60).toList()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            downloaded.remove(address)
        }
    }
    throw IOException("Exercise library unavailable")
}

private suspend fun loadGuide(context: Context, media: ExerciseMedia, choice: String): Drawable =
    withContext(Dispatchers.IO) {
        if (choice == "Illustration") {
            return@withContext ImageDecoder.decodeDrawable(
                ImageDecoder.createSource(context.assets, "motion/${media.illustration}.gif")
            )
        }
        val gif = choice == "GIF"
        val repo = if (gif) gifRepo else "yuhonas/free-exercise-db"
        val file = if (gif) "gifs/${media.gif}.gif"
            else "exercises/${media.photo}/${if (choice == "Start") 0 else 1}.jpg"
        for (address in sources(repo, file)) {
            ensureActive()
            try {
                val bytes = downloaded.get(address) ?: readMedia(URL(address), 6 * 1024 * 1024)
                val image = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                    require(info.size.width in 1..2400 && info.size.height in 1..2400)
                    decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 480).coerceAtLeast(1))
                }
                downloaded.put(address, bytes)
                return@withContext image
            } catch (_: IOException) {
                downloaded.remove(address)
            } catch (_: IllegalArgumentException) {
                downloaded.remove(address)
            }
        }
        throw IOException("Exercise media unavailable")
    }

@Composable
private fun GuideImage(drawable: Drawable, label: String, playing: Boolean) {
    AndroidView(
        factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
        modifier = Modifier.fillMaxSize().padding(5.dp),
        onRelease = { it.setImageDrawable(null) },
        update = { view ->
            if (view.drawable !== drawable) view.setImageDrawable(drawable)
            view.contentDescription = label
        }
    )
    LifecycleResumeEffect(drawable, playing) {
        val animation = drawable as? AnimatedImageDrawable
        if (playing) {
            animation?.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            animation?.start()
        }
        onPauseOrDispose { animation?.stop() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseGuide(exercise: Exercise, compact: Boolean = false, playing: Boolean = true, open: () -> Unit = {}) {
    val context = LocalContext.current
    val media = exerciseMedia[exercise.name] ?: exercise.onlineGif?.let { ExerciseMedia("", it, null) } ?: return
    val options = buildList {
        if (media.illustration.isNotEmpty()) add("Illustration")
        if (media.gif != null) add("GIF")
        if (media.photo != null) addAll(listOf("Start", "End"))
    }
    var choice by rememberSaveable(exercise.name, compact) {
        mutableStateOf(if (compact && "Illustration" in options) "Illustration" else options.firstOrNull { it != "Illustration" } ?: "Illustration")
    }
    var retry by remember(exercise.name) { mutableIntStateOf(0) }
    var local by remember(exercise.name) { mutableStateOf<Drawable?>(null) }
    var online by remember(exercise.name, choice, retry) { mutableStateOf<Drawable?>(null) }
    var failed by remember(exercise.name, choice, retry) { mutableStateOf(false) }
    LaunchedEffect(exercise.name) {
        if (media.illustration.isNotEmpty()) local = loadGuide(context, media, "Illustration")
    }
    LaunchedEffect(exercise.name, choice, retry) {
        if (choice == "Illustration") return@LaunchedEffect
        try {
            online = loadGuide(context, media, choice)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val active = online ?: local
    // Reserve the same space for the preview, network result and retry state.
    // A compact guide stays near its original height even on a wide device.
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val size = if (compact) Modifier.widthIn(max = 208.dp).fillMaxWidth().aspectRatio(illustrationRatio)
            else Modifier.fillMaxWidth().aspectRatio(4f / 3f)
        val paper = when {
            active == null -> colors.surfaceContainerHigh
            online == null -> illustrationPaper
            choice == "GIF" -> Color.White
            else -> colors.surfaceContainerHigh
        }
        Box(
            size.clip(RoundedCornerShape(16.dp)).background(paper)
                .then(if (compact) Modifier.clickable(onClickLabel = "Open exercise guide", onClick = open) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            when {
                active != null -> GuideImage(active, exercise.name, playing)
                failed -> Hint("Guide unavailable")
                else -> CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
            }
        }
    }
    if (!compact) {
        if (options.size > 1) {
            Gap(6)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEach { option ->
                    FilterChip(
                        selected = choice == option,
                        onClick = { choice = option },
                        label = { Text(if (option == "Illustration") "Demo" else option) },
                        shape = controlShape
                    )
                }
            }
        }
        when {
            failed -> {
                if (local != null) Hint("Online media unavailable. Showing the offline demo.")
                TextButton(onClick = { retry++ }) { Text("Retry") }
            }
            choice == "Illustration" -> Hint("Offline demo")
            online == null -> Hint("Loading $choice…")
            choice == "GIF" -> Hint("GIF · mohamedatef90 / exercise-library")
            else -> Hint("Photo · yuhonas / free-exercise-db")
        }
    }
}
