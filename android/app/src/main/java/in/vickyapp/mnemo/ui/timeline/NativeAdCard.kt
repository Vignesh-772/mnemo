package `in`.vickyapp.mnemo.ui.timeline

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.nativead.MediaView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.ui.theme.cardSurfaceColor

/**
 * A native ad styled like an entry card and labelled "Sponsored" (spec M5.6). The ad itself is a real
 * [NativeAdView], which is what lets Google count impressions and clicks and draw the AdChoices icon in the
 * top-right corner; Compose supplies the card around it and the theme's colours.
 */
@Composable
fun NativeAdCard(ad: NativeAd, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val text = colors.onSurface.toArgb()
    val quiet = colors.onSurfaceVariant.toArgb()
    val accent = colors.primary.toArgb()
    val onAccent = colors.onPrimary.toArgb()

    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = cardSurfaceColor()),
        border = BorderStroke(1.dp, colors.outline),
    ) {
        AndroidView(
            factory = { context ->
                (LayoutInflater.from(context).inflate(R.layout.view_native_ad, FrameLayout(context), false) as NativeAdView).also { view ->
                    view.headlineView = view.findViewById(R.id.ad_headline)
                    view.bodyView = view.findViewById(R.id.ad_body)
                    view.callToActionView = view.findViewById(R.id.ad_cta)
                    view.iconView = view.findViewById(R.id.ad_icon)
                    view.advertiserView = view.findViewById(R.id.ad_advertiser)
                    view.mediaView = view.findViewById(R.id.ad_media)
                }
            },
            update = { view -> view.bind(ad, text = text, quiet = quiet, accent = accent, onAccent = onAccent) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun NativeAdView.bind(ad: NativeAd, text: Int, quiet: Int, accent: Int, onAccent: Int) {
    fun <T : View> id(id: Int): T = findViewById(id)

    (headlineView as TextView).apply {
        this.text = ad.headline
        setTextColor(text)
    }
    id<TextView>(R.id.ad_sponsored).setTextColor(quiet)

    // Assets an ad did not supply are hidden rather than left blank.
    (bodyView as TextView).apply {
        this.text = ad.body
        visibility = if (ad.body.isNullOrBlank()) View.GONE else View.VISIBLE
        setTextColor(quiet)
    }
    (advertiserView as TextView).apply {
        this.text = ad.advertiser
        visibility = if (ad.advertiser.isNullOrBlank()) View.GONE else View.VISIBLE
        setTextColor(quiet)
    }
    (iconView as ImageView).apply {
        val icon = ad.icon?.drawable
        setImageDrawable(icon)
        visibility = if (icon == null) View.GONE else View.VISIBLE
    }
    (mediaView as MediaView).apply {
        val content = ad.mediaContent
        mediaContent = content
        setImageScaleType(ImageView.ScaleType.CENTER_CROP)
        visibility = if (content == null) View.GONE else View.VISIBLE
    }
    (callToActionView as Button).apply {
        this.text = ad.callToAction
        visibility = if (ad.callToAction.isNullOrBlank()) View.GONE else View.VISIBLE
        setTextColor(onAccent)
        background = GradientDrawable().apply {
            cornerRadius = 100f * resources.displayMetrics.density
            setColor(accent)
        }
    }
    // Registers the views above with the ad. Called last, once every asset view is filled in.
    setNativeAd(ad)
}
