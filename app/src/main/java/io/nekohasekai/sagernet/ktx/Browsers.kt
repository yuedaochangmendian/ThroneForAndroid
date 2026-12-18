  package io.nekohasekai.sagernet.ktx

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import io.nekohasekai.sagernet.R

fun Context.launchCustomTab(link: String) {
    val uri = Uri.parse(link)
    val customTabsIntent = CustomTabsIntent.Builder().apply {
        setColorScheme(CustomTabsIntent.COLOR_SCHEME_SYSTEM)
        setColorSchemeParams(
            CustomTabsIntent.COLOR_SCHEME_LIGHT,
            CustomTabColorSchemeParams.Builder().apply {
                setToolbarColor(getColorAttr(R.attr.colorPrimary))
            }.build()
        )
        setColorSchemeParams(
            CustomTabsIntent.COLOR_SCHEME_DARK,
            CustomTabColorSchemeParams.Builder().apply {
                setToolbarColor(getColorAttr(R.attr.colorPrimary))
            }.build()
        )
    }.build()
    customTabsIntent.intent.data = uri
    val launched = runCatching { startActivity(customTabsIntent.intent) }.isSuccess ||
        runCatching {
            startActivity(
                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess
    if (!launched) {
        Toast.makeText(this, R.string.open_link_failed, Toast.LENGTH_SHORT).show()
    }
}