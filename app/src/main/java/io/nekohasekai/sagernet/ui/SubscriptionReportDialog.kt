package io.nekohasekai.sagernet.ui

import android.content.Context
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.core.widget.TextViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.SendHwid
import io.nekohasekai.sagernet.group.SubscriptionClient
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.dp2px
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.outbound.`import`.ReportAction
import io.nekohasekai.sagernet.ui.profiles.GroupFields

/**
 * The change window of a manual subscription update (GroupUpdater's MessageBoxScrollable "Change of <group>").
 * The COUI shell observes the subscription queue itself and calls [show] when a report pops up.
 */
object SubscriptionReportDialog {

    /** The first of [actions] (ImportReport's action buttons) is the positive button, any others sit under the text. */
    fun show(context: Context, title: CharSequence, text: String, actions: List<ReportAction> = emptyList()) {
        val body = text.trim().ifEmpty { context.getString(R.string.grp_nothing) }
        val textView = TextView(context).apply {
            TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_MaterialComponents_Body2)
            setText(body)
            setTextIsSelectable(true)
            setPadding(dp2px(24), dp2px(8), dp2px(24), dp2px(8))
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(textView)
        }
        val scroll = NestedScrollView(context).apply { addView(content) }
        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(scroll)
            .setNeutralButton(R.string.action_copy) { _, _ -> SagerNet.trySetPrimaryClip(body) }
        val first = actions.firstOrNull()
        if (first == null) {
            builder.setPositiveButton(android.R.string.ok, null)
        } else {
            builder.setPositiveButton(first.label) { _, _ -> perform(context, first) }
            builder.setNegativeButton(android.R.string.ok, null)
        }
        val dialog = builder.show()
        for (action in actions.drop(1)) {
            content.addView(MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                setText(action.label)
                setOnClickListener {
                    dialog.dismiss()
                    perform(context, action)
                }
            })
        }
    }

    private fun perform(context: Context, action: ReportAction) {
        runOnDefaultDispatcher {
            try {
                when (action.kind) {
                    ReportAction.SEND_HWID -> {
                        val stored = GroupFields.update(action.gid) {
                            if (!it.archive) it.subOptions = it.subOptions.copy(sendHwid = SendHwid.ON)
                        } ?: return@runOnDefaultDispatcher
                        if (stored.archive) return@runOnDefaultDispatcher
                        GroupRepo.postUpdate(action.gid)
                        SubscriptionClient.refreshGroup(action.gid, showDiff = true)
                    }

                    ReportAction.ADD_SUBSCRIPTIONS -> {
                        var last = -1L
                        for (subscription in action.subscriptions) {
                            val gid = SubscriptionClient.subscribeUrl(subscription.url, subscription.name, autoUpdate = true)
                            if (gid > 0) last = gid
                        }
                        if (last > 0) GroupRepo.setCurrent(last)
                    }
                }
            } catch (e: Exception) {
                Logs.w(e)
            }
        }
    }
}
