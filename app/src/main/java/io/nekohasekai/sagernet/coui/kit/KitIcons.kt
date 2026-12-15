package io.nekohasekai.sagernet.coui.kit

import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.Calendar
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.DatabaseBackup
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.FlaskConical
import com.composables.icons.lucide.Funnel
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.House
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.List
import com.composables.icons.lucide.LoaderCircle
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.NotebookPen
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Radio
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Route
import com.composables.icons.lucide.Rss
import com.composables.icons.lucide.ScrollText
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.Stethoscope
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Trash
import com.composables.icons.lucide.Upload
import com.composables.icons.lucide.Wifi
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Zap
import com.composables.icons.lucide.Lucide

/**
 * The Lucide icon set used across the COUI pages. Lucide is the single icon source; naming follows the
 * migrated sites (the old COUIIcons name on the left, the Lucide glyph on the right).
 */
object KitIcons {
    // Migrated COUIIcons.
    val Ok: ImageVector get() = Lucide.Check
    val Add: ImageVector get() = Lucide.Plus
    val Delete: ImageVector get() = Lucide.Trash
    val Edit: ImageVector get() = Lucide.Pencil
    val GridView: ImageVector get() = Lucide.LayoutGrid
    val Info: ImageVector get() = Lucide.Info
    val Back: ImageVector get() = Lucide.ArrowLeft
    val Pause: ImageVector get() = Lucide.Pause
    val Play: ImageVector get() = Lucide.Play
    val Notes: ImageVector get() = Lucide.NotebookPen
    val Home: ImageVector get() = Lucide.House
    val Refresh: ImageVector get() = Lucide.RefreshCw
    val Settings: ImageVector get() = Lucide.Settings
    val Paste: ImageVector get() = Lucide.ClipboardPaste
    val Copy: ImageVector get() = Lucide.Copy
    val More: ImageVector get() = Lucide.Ellipsis
    val ExpandLess: ImageVector get() = Lucide.ChevronUp
    val ExpandMore: ImageVector get() = Lucide.ChevronDown

    // Navigation / chevrons / status.
    val ChevronRight: ImageVector get() = Lucide.ChevronRight
    val Check: ImageVector get() = Lucide.CircleCheck
    val Failed: ImageVector get() = Lucide.CircleAlert
    val Error: ImageVector get() = Lucide.CircleX
    val Loading: ImageVector get() = Lucide.LoaderCircle

    // Settings / tools.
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
    val Activity: ImageVector get() = Lucide.Activity
    val ScrollText: ImageVector get() = Lucide.ScrollText
    val Stethoscope: ImageVector get() = Lucide.Stethoscope
    val Search: ImageVector get() = Lucide.Search
    val Server: ImageVector get() = Lucide.Server
    val Terminal: ImageVector get() = Lucide.Terminal
    val SquareTerminal: ImageVector get() = Lucide.SquareTerminal
    val List: ImageVector get() = Lucide.List
    val Radio: ImageVector get() = Lucide.Radio
    val Rss: ImageVector get() = Lucide.Rss
    val Link: ImageVector get() = Lucide.Link
    val Zap: ImageVector get() = Lucide.Zap
    val Monitor: ImageVector get() = Lucide.Monitor
    val Sun: ImageVector get() = Lucide.Sun
    val Moon: ImageVector get() = Lucide.Moon
    val Clock: ImageVector get() = Lucide.Clock
    val Calendar: ImageVector get() = Lucide.Calendar
    val Download: ImageVector get() = Lucide.Download
    val Upload: ImageVector get() = Lucide.Upload
    val Filter: ImageVector get() = Lucide.Funnel
    val Wifi: ImageVector get() = Lucide.Wifi
    val Close: ImageVector get() = Lucide.X
    val Eye: ImageVector get() = Lucide.Eye
    val EyeOff: ImageVector get() = Lucide.EyeOff
    val ArrowUpDown: ImageVector get() = Lucide.ArrowUpDown
}
