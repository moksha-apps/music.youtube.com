package applet

import androidx.compose.runtime.Immutable

/** What Share shares. The path is already clean, without tracking or account details. */
@Immutable data class Shared(val title: String, val detail: String, val image: String, val link: String, val seconds: Long = 0)

/** Screens and sheets that have no address on the site. Pages slide in; the rest rise as sheets. */
internal sealed interface Local {
    val page: Boolean get() = false
    /** Private ones close as soon as the account is no longer proven. */
    val private: Boolean get() = true

    /** Shows something of the player. It closes as soon as the player's own account is no longer proven. */
    val player: Boolean get() = false

    /** Waits, without its content, for the same account to be proven again. */
    val stays: Boolean get() = false

    data object HistoryOptions : Local
    data object Switcher : Local { override val private get() = false }
    data class Menu(val entry: Entry, val whole: Boolean = false, override val player: Boolean = false) : Local
    data class Share(val item: Shared, override val player: Boolean = false) : Local
    data class Options(val title: String, override val player: Boolean = false) : Local
    data object NewPlaylist : Local
    data class AccountMenu(val slot: Int) : Local { override val private get() = false }

    data class ShelfOf(val shelf: Shelf) : Local { override val page get() = true }
    data object Settings : Local { override val page get() = true; override val private get() = false }
    data class Section(val title: String) : Local { override val page get() = true }
    data object Accounts : Local { override val page get() = true; override val private get() = false }
    data object Clock : Local { override val page get() = true; override val private get() = false }
    data object Help : Local { override val page get() = true; override val private get() = false }
    data object About : Local { override val page get() = true; override val private get() = false }
    data object Appearance : Local { override val page get() = true; override val private get() = false }
    data class Add(val entry: Entry) : Local { override val page get() = true; override val stays get() = true }
    data class Edit(val entry: Entry) : Local { override val page get() = true }
}
