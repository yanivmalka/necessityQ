package app.necessityq.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.necessityq.BuildConfig
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import kotlin.concurrent.thread

/**
 * Whether the household has the "no ads" subscription. For now always false: Google Play Billing (ROADMAP 0.6) will
 * set it, and the banner (real or sample) is then not shown at all.
 */
object AdsFree {
    var active by mutableStateOf(false)
}

/** Stands where an ad would be while there is no real one (no consent yet, or none came): a sample, with the way to remove ads. */
@Composable
private fun SampleAd(underStatusBar: Boolean = true) {
    var info by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
            .then(if (underStatusBar) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier)
            .background(MaterialTheme.colorScheme.surfaceVariant).heightIn(min = 50.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("מודעה לדוגמה", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { info = true }) { Text("בלי פרסומות") }
    }
    if (info) {
        AlertDialog(
            onDismissRequest = { info = false },
            title = { Text("מנוי בלי פרסומות") },
            text = { Text("המנוי מסיר את המודעות, ובהמשך יכלול עוד יכולות. הוא עדיין בבנייה, ויופיע כאן כשיהיה מוכן.") },
            confirmButton = { TextButton(onClick = { info = false }) { Text("הבנתי") } },
        )
    }
}

/** Starts the ads SDK off the main thread (as Google recommends); called once, after the consent allows ads. */
fun initAds(context: Context) {
    thread(name = "ads-init") { MobileAds.initialize(context) }
}

/**
 * The ad banner at the top of the screens (ROADMAP 0.6). It sits under the status bar and above the page's own title bar,
 * so it is a full bar's height away from the back arrow and the buttons (Google's rule against accidental taps).
 * An adaptive banner of the screen's width; the space is reserved while it loads, and given back if no ad comes.
 */
@Composable
fun AdBanner(modifier: Modifier = Modifier) {
    // a subscriber sees no ads; no consent yet (or refused): a sample stands in, and nothing is requested
    if (AdsFree.active) return
    if (!AdsConsent.canRequestAds) { SampleAd(); return }
    val context = LocalContext.current
    BoxWithConstraints(
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.statusBars),
    ) {
        val width = maxWidth.value.toInt().coerceAtLeast(320)
        val size = remember(width) { AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, width) }
        var failed by remember { mutableStateOf(false) }
        val view = remember(size) {
            AdView(context).apply {
                setAdSize(size)
                adUnitId = BuildConfig.ADMOB_BANNER_UNIT_ID
                adListener = object : AdListener() {
                    override fun onAdLoaded() { failed = false }
                    override fun onAdFailedToLoad(error: LoadAdError) { failed = true }
                }
                loadAd(AdRequest.Builder().build())
            }
        }
        DisposableEffect(view) {
            view.resume()
            onDispose { view.destroy() }
        }
        // no ad came: the sample takes its place
        if (failed) SampleAd(underStatusBar = false)
        AndroidView(
            factory = { view },
            modifier = Modifier.fillMaxWidth().height(if (failed) 0.dp else size.height.dp),
        )
    }
}
