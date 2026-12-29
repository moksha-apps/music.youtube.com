package applet

import computer.nirvana.moksha.client.Codec
import computer.nirvana.moksha.sdk.Session
import org.json.JSONObject

/** A change to somebody's account that the page adapter has code for. Everything else that changes an account has no code at all. */
internal enum class Effect(val command: String, val action: String = "") {
    CREATE_PLAYLIST("openPlaylistDialog"),
    SAVE_QUEUE("transport", "saveQueueMenu"),
}

/**
 * The one place that sends commands to the site's pages. It lets through what reads, browses or plays, and nothing else.
 *
 * An effect joins [on] once its exact markup is recorded: the pressed control, or the element that owns it, has to name the item and
 * the action, and so does anything the site asks afterwards. Until then its button opens the site, where the person makes the change.
 */
internal object Gate {
    private val on = emptySet<Effect>()

    private val reads = setOf("guest", "accountMenu", "openRowMenu", "pagePress", "pageCatalog", "mood", "pause", "stands")
    private val playback = setOf("play", "pause", "confirm", "next", "previous", "seek", "rewind", "forward", "shuffle", "repeat", "speed", "skipAd", "still",
        "restAt", "tab", "tune", "queuePlay", "refreshQueue", "checkItem", "queueMenu", "songMenu", "videoMenu", "audio", "video", "stage")

    /** Buttons of the player that only open a menu. */
    val menus = setOf("queueMenu", "songMenu", "videoMenu")

    fun passes(command: String, args: JSONObject): Boolean {
        val action = args.optString("action")
        if (on.any { it.command == command && it.action == action }) return true
        return when (command) {
            // A button opens a menu only when the page can prove that it does, so the page is always asked to.
            "openRowMenu", "accountMenu" -> args.optBoolean("opens")
            // What plays belongs to an account, so the page compares its own proof with the one the app saw. Only Pause needs none.
            "startItem" -> args.optString("proof").isNotEmpty()
            "transport" -> action == "pause" || action in playback && args.optString("proof").isNotEmpty() && (action !in menus || args.optBoolean("opens"))
            "popup", "playerPopup" -> action in setOf("begin", "blocked", "end", "close") || action == "press" && looks(args.optString("kind"), args.optString("section"), args.optString("title"))
            else -> command in reads
        }
    }

    /** True for a line in one of the site's menus that only shows something: a settings page, an order or country, or a song's credits. */
    fun looks(kind: String, section: String, title: String) = kind == "tab" || kind == "choice" && (section == "view" || credits.matches(title))
    private val credits = Regex("(?i)^view (?:song |video |episode )?credits$")
}

internal object Arguments : Codec<JSONObject> {
    override fun encode(value: JSONObject) = value.toString()
    override fun decode(json: String) = JSONObject(json)
}

/** Sends one command. False when the page did not take it, or when it is not allowed to be sent. */
internal suspend fun Session.tell(context: String, command: String, args: JSONObject = JSONObject()): Boolean =
    Gate.passes(command, args) && control(context, command, args, Arguments) { it == "true" }
