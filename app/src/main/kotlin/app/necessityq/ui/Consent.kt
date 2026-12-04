package app.necessityq.ui

import android.app.Activity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

/** The pages of the terms and the privacy policy (docs/ in the repository, served by GitHub Pages). */
object LegalLinks {
    const val PRIVACY = "https://yanivmalka.github.io/necessityQ/privacy.html"
    const val TERMS = "https://yanivmalka.github.io/necessityQ/terms.html"
}

/**
 * The consent to ads (Google's User Messaging Platform; the message itself is set up in AdMob, under "Privacy & messaging").
 * Ads are requested only once consent allows it: [canRequestAds] is false until the form was answered or was not needed.
 */
object AdsConsent {
    /** Whether the ads SDK may be started and ads requested. */
    var canRequestAds by mutableStateOf(false)
        private set
    /** Whether the user can reopen the choice (the law of their region requires offering it). */
    var privacyOptionsRequired by mutableStateOf(false)
        private set
    private var started = false

    /** Called from the main activity at start: asks for the consent when needed, then starts the ads. */
    fun gather(activity: Activity) {
        val info = UserMessagingPlatform.getConsentInformation(activity)
        info.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { refresh(activity, info) }
            },
            { refresh(activity, info) },
        )
        // an answer given in an earlier visit allows the ads right away, without waiting for the network
        refresh(activity, info)
    }

    /** Reopens the consent form from "חשבון". */
    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) {
            refresh(activity, UserMessagingPlatform.getConsentInformation(activity))
        }
    }

    private fun refresh(activity: Activity, info: ConsentInformation) {
        privacyOptionsRequired =
            info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (info.canRequestAds()) {
            canRequestAds = true
            if (!started) { started = true; initAds(activity.applicationContext) }
        }
    }
}
