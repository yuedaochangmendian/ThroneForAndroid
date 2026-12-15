package io.nekohasekai.sagernet.coui.kit

import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.ChevronsUpDown
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CirclePlay
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.DatabaseBackup
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.FilePlus
import com.composables.icons.lucide.FileUp
import com.composables.icons.lucide.FlaskConical
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.House
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.LayoutDashboard
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.List
import com.composables.icons.lucide.LoaderCircle
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.QrCode
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Route
import com.composables.icons.lucide.Rss
import com.composables.icons.lucide.ScrollText
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.SearchX
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Stethoscope
import com.composables.icons.lucide.Trash
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Zap
import com.composables.icons.lucide.Lucide

/**
 * The single icon language of the COUI UI: Lucide outline icons only, one glyph per concept.
 *
 * Size tiers used by the pages: 24dp for navigation, top-bar actions and row-leading icons; 20dp for
 * trailing chevrons/selectors and inline actions; 48dp for empty/complete state illustrations; 26dp
 * for the primary connect button. Brand launcher icons are the only non-Lucide assets.
 */
object KitIcons {
    // Navigation.
    val Home: ImageVector get() = Lucide.House
    val Profiles: ImageVector get() = Lucide.List
    val Subscriptions: ImageVector get() = Lucide.Rss
    val Rss: ImageVector get() = Lucide.Rss
    val Settings: ImageVector get() = Lucide.Settings

    // Actions.
    val Back: ImageVector get() = Lucide.ArrowLeft
    val Add: ImageVector get() = Lucide.Plus
    val Delete: ImageVector get() = Lucide.Trash
    val Edit: ImageVector get() = Lucide.Pencil
    val Ok: ImageVector get() = Lucide.Check
    val More: ImageVector get() = Lucide.EllipsisVertical
    val Close: ImageVector get() = Lucide.X
    val Search: ImageVector get() = Lucide.Search
    val SearchEmpty: ImageVector get() = Lucide.SearchX
    val Refresh: ImageVector get() = Lucide.RefreshCw
    val Paste: ImageVector get() = Lucide.ClipboardPaste
    val Copy: ImageVector get() = Lucide.Copy
    val Share: ImageVector get() = Lucide.Share2
    val Play: ImageVector get() = Lucide.Play
    val Pause: ImageVector get() = Lucide.Pause
    val Running: ImageVector get() = Lucide.CirclePlay
    val Eye: ImageVector get() = Lucide.Eye
    val EyeOff: ImageVector get() = Lucide.EyeOff

    // Chevrons and reordering.
    val ChevronRight: ImageVector get() = Lucide.ChevronRight
    val ChevronDown: ImageVector get() = Lucide.ChevronDown
    val ChevronUp: ImageVector get() = Lucide.ChevronUp
    val Selector: ImageVector get() = Lucide.ChevronsUpDown
    val MoveUp: ImageVector get() = Lucide.ArrowUp
    val MoveDown: ImageVector get() = Lucide.ArrowDown
    val ArrowUpDown: ImageVector get() = Lucide.ChevronsUpDown
    val ExpandLess: ImageVector get() = Lucide.ArrowUp
    val ExpandMore: ImageVector get() = Lucide.ArrowDown

    // Status.
    val Check: ImageVector get() = Lucide.CircleCheck
    val Failed: ImageVector get() = Lucide.CircleX
    val Error: ImageVector get() = Lucide.CircleX
    val Warning: ImageVector get() = Lucide.TriangleAlert
    val Loading: ImageVector get() = Lucide.LoaderCircle
    val Info: ImageVector get() = Lucide.Info

    // Home tools and previews.
    val Logs: ImageVector get() = Lucide.ScrollText
    val Dashboard: ImageVector get() = Lucide.LayoutDashboard
    val Diagnostics: ImageVector get() = Lucide.Stethoscope
    val Graph: ImageVector get() = Lucide.Activity

    // Settings rows.
    val Network: ImageVector get() = Lucide.Network
    val Shield: ImageVector get() = Lucide.Shield
    val Route: ImageVector get() = Lucide.Route
    val Globe: ImageVector get() = Lucide.Globe
    val Layers: ImageVector get() = Lucide.Layers
    val Cpu: ImageVector get() = Lucide.Cpu
    val Sliders: ImageVector get() = Lucide.SlidersHorizontal
    val Palette: ImageVector get() = Lucide.Palette
    val Flask: ImageVector get() = Lucide.FlaskConical
    val DatabaseBackup: ImageVector get() = Lucide.DatabaseBackup
    val Update: ImageVector get() = Lucide.Download

    // Menus and page actions.
    val FilePlus: ImageVector get() = Lucide.FilePlus
    val FileUp: ImageVector get() = Lucide.FileUp
    val Link: ImageVector get() = Lucide.Link
    val QrCode: ImageVector get() = Lucide.QrCode
    val Zap: ImageVector get() = Lucide.Zap

    // Empty states and misc.
    val Server: ImageVector get() = Lucide.Server
    val Inbox: ImageVector get() = Lucide.Inbox
    val Monitor: ImageVector get() = Lucide.Monitor
    val Activity: ImageVector get() = Lucide.Activity

    // Legacy names kept for call sites that have not been migrated yet.
    val GridView: ImageVector get() = Lucide.LayoutDashboard
    val Notes: ImageVector get() = Lucide.ScrollText
}
