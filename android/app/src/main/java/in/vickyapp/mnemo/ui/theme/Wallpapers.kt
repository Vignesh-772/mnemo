package `in`.vickyapp.mnemo.ui.theme

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.vickyapp.mnemo.domain.Wallpaper
import `in`.vickyapp.mnemo.ui.LocalAppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The wallpaper the person has chosen, app-wide (spec M5.2). Screens that show it do so through [WallpaperScreen]. */
val LocalAppWallpaper = compositionLocalOf<Wallpaper?> { null }

/**
 * The wallpaper behind the screen being drawn, or null for none. Only the Timeline and the Editor have one
 * (spec M5.4), so everything else reads null and keeps its plain page.
 */
val LocalWallpaper = compositionLocalOf<Wallpaper?> { null }

/**
 * A screen on the person's wallpaper: the picture fills the screen and [content] sits on top. Content that
 * would put text straight on the picture takes a [wallpaperPanel] or [pageBand] so contrast never depends on it.
 */
@Composable
fun WallpaperScreen(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalWallpaper provides LocalAppWallpaper.current) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            WallpaperBackground()
            content()
        }
    }
}

/** Spec M5.4: cards keep the surface colour at 92% on a wallpaper, so text contrast never depends on the picture. */
const val WALLPAPER_SURFACE_ALPHA = 0.92f

/** The surface colour for cards and panels: opaque normally, 92% over a wallpaper. */
@Composable
fun cardSurfaceColor(): Color {
    val surface = MaterialTheme.colorScheme.surface
    return if (LocalWallpaper.current != null) surface.copy(alpha = WALLPAPER_SURFACE_ALPHA) else surface
}

/**
 * A panel behind text that would otherwise sit straight on the picture, with [padding] inside it. A no-op
 * (padding included) without a wallpaper, so the plain page looks exactly as it always did.
 */
@Composable
fun Modifier.wallpaperPanel(shape: Shape, padding: Dp = 0.dp): Modifier =
    if (LocalWallpaper.current != null) {
        background(MaterialTheme.colorScheme.surface.copy(alpha = WALLPAPER_SURFACE_ALPHA), shape).padding(padding)
    } else {
        this
    }

/** The band behind a header or bar: the page colour, or the card surface at 92% when a wallpaper is behind it. */
@Composable
fun pageBandColor(): Color = if (LocalWallpaper.current != null) cardSurfaceColor() else MaterialTheme.colorScheme.background

/** Decodes wallpapers from the assets (and the person's own photo), keeping a few in memory. */
object WallpaperImages {
    private val cache = object : LruCache<String, ImageBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    suspend fun load(context: Context, container: `in`.vickyapp.mnemo.AppContainer, wallpaper: Wallpaper, thumbnail: Boolean): ImageBitmap? {
        val key = when (wallpaper) {
            is Wallpaper.Bundled -> "${wallpaper.id}${if (thumbnail) "-thumb" else ""}"
            Wallpaper.Custom -> "custom@${container.wallpapers.version.value}${if (thumbnail) "-thumb" else ""}"
        }
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = when (wallpaper) {
                    is Wallpaper.Bundled ->
                        context.assets.open("wallpapers/${wallpaper.id}${if (thumbnail) "-thumb" else ""}.webp").use(BitmapFactory::decodeStream)
                    Wallpaper.Custom -> {
                        val options = BitmapFactory.Options().apply { if (thumbnail) inSampleSize = 8 }
                        BitmapFactory.decodeFile(container.wallpapers.photoFile().path, options)
                    }
                }
                bitmap?.asImageBitmap()?.also { cache.put(key, it) }
            }.getOrNull()
        }
    }

    private const val CACHE_BYTES = 40 * 1024 * 1024
}

@Composable
fun rememberWallpaperImage(wallpaper: Wallpaper?, thumbnail: Boolean = false): State<ImageBitmap?> {
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val version by container.wallpapers.version.collectAsStateWithLifecycle()
    return produceState<ImageBitmap?>(initialValue = null, wallpaper, thumbnail, version) {
        value = wallpaper?.let { WallpaperImages.load(context, container, it, thumbnail) }
    }
}

/** The picture itself, filling its parent. Draw it first, then the screen on top. */
@Composable
fun WallpaperBackground(modifier: Modifier = Modifier) {
    val wallpaper = LocalWallpaper.current ?: return
    val image by rememberWallpaperImage(wallpaper)
    image?.let {
        Image(
            bitmap = it,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.fillMaxSize().alpha(1f),
        )
    }
}
