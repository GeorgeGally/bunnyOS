package com.bunnyos.settings

/**
 * The settings. Those in [stack] are plain pages below the Friend's options, one swipe each; the
 * others lie over the one they belong to ([page]), or over whichever page asked for them.
 */
enum class SettingsStep(val page: SettingsStep? = null) {
    VOLUME, BLUETOOTH, WIFI, BRIGHTNESS, PAIRING(BLUETOOTH), JOIN(WIFI), SETUP;

    companion object {
        /** From the top down. */
        val stack = listOf(VOLUME, BLUETOOTH, WIFI, BRIGHTNESS)
    }
}

/** Tells a drag that scrolls a list from one that leaves it: only a drag that finds the list already at its end turns the page. */
internal class EndTurn(private val enough: Float) {
    private var scrolled = 0f
    private var left = 0f

    fun start() { scrolled = 0f; left = 0f }
    /** [used] moved the list, [spare] was more than it had; up the screen is negative. */
    fun drag(used: Float, spare: Float) { scrolled += kotlin.math.abs(used); left += spare }
    /** 1 for the page below, -1 for the one above, 0 to stay. */
    fun end(): Int = (if (scrolled >= enough || kotlin.math.abs(left) < enough) 0 else if (left < 0) 1 else -1).also { start() }
}

/** What a Bluetooth thing is, as far as its picture and its place in the list go. */
enum class DeviceKind { HEADPHONES, SPEAKER, OTHER }

data class BtItem(
    val address: String, val name: String?, val kind: DeviceKind,
    val bonded: Boolean = false, val connected: Boolean = false, val rssi: Int = -127,
    /** Only its Bluetooth Low Energy signal is heard, which headphones send even when they are not ready to pair. */
    val lowEnergy: Boolean = false,
)

object BtLogic {
    /** Bluetooth's own class numbers: the audio/video major class and the kinds inside it. */
    private const val AUDIO_VIDEO = 0x0400
    private val speakers = setOf(0x0414, 0x0428, 0x0420, 0x041C)

    fun kind(major: Int?, device: Int?, audioService: Boolean = false): DeviceKind = when {
        major == AUDIO_VIDEO && device in speakers -> DeviceKind.SPEAKER
        major == AUDIO_VIDEO || audioService -> DeviceKind.HEADPHONES
        else -> DeviceKind.OTHER
    }

    /** Things already paired: connected ones first, then by name. */
    fun mine(all: Collection<BtItem>): List<BtItem> =
        all.filter { it.bonded }.sortedWith(compareByDescending<BtItem> { it.connected }.thenBy { it.kind }.thenBy { it.name.orEmpty().lowercase() })

    /**
     * Things found nearby that can be paired: headphones first, then speakers, the nearest first. Anything without a
     * name is left out, unless it says it is headphones or a speaker. Earbuds also send low energy signals under other
     * addresses and the same name: those give way to the real thing, and to each other.
     */
    fun nearby(all: Collection<BtItem>): List<BtItem> {
        val named = all.filter { !it.lowEnergy }.mapNotNull { it.name }.toSet()
        val (faint, full) = all.filter { !it.bonded && (!it.name.isNullOrBlank() || it.kind != DeviceKind.OTHER) }.partition { it.lowEnergy && it.name != null }
        val alone = faint.filter { it.name !in named }.sortedByDescending { it.rssi }.distinctBy { it.name }
        return (full + alone).sortedWith(compareBy<BtItem> { it.kind }.thenByDescending { it.rssi })
    }

    /** Headphones or a speaker are playing: looking around would make them stutter. A connected phone is no reason to stop. */
    fun listening(all: Collection<BtItem>) = all.any { it.bonded && it.connected && it.kind != DeviceKind.OTHER }
}

/** Looking for things nearby: a few rounds of the radio, then an end. */
sealed interface Search {
    data object Idle : Search
    data class Looking(val round: Int) : Search
    data object Done : Search
}

enum class SearchEvent { BEGIN, ROUND_OVER, TIME_UP, STOP }

object SearchLogic {
    /** A round takes the radio about 13 seconds, and headphones are not heard in every one. */
    const val ROUNDS = 2
    /** The end, even if the radio never says that a round is over or refuses to start one. */
    const val LIMIT_MS = 32_000L

    fun next(now: Search, event: SearchEvent): Search = when (event) {
        SearchEvent.BEGIN -> Search.Looking(1)
        SearchEvent.STOP -> Search.Idle
        SearchEvent.TIME_UP -> if (now is Search.Looking) Search.Done else now
        SearchEvent.ROUND_OVER -> if (now !is Search.Looking) now else if (now.round < ROUNDS) Search.Looking(now.round + 1) else Search.Done
    }
}

/** What the pairing page shows. */
sealed interface Pairing {
    data object Idle : Pairing
    data class Working(val address: String) : Pairing
    /** The device wants the code it was sold with. */
    data class AskPin(val address: String) : Pairing
    /** The code to type on, or compare with, the other device. */
    data class ShowCode(val address: String, val code: String) : Pairing
    data class Done(val address: String) : Pairing
    data class Failed(val address: String) : Pairing
}

sealed interface PairEvent {
    data class Start(val address: String) : PairEvent
    data class Request(val address: String, val variant: Int, val key: Int) : PairEvent
    data class PinSent(val address: String) : PairEvent
    data class Bonded(val address: String) : PairEvent
    data class Lost(val address: String) : PairEvent
    data object Leave : PairEvent
}

object PairLogic {
    const val VARIANT_PIN = 0
    const val VARIANT_CONFIRM = 2
    const val VARIANT_SHOW_PASSKEY = 4
    const val VARIANT_SHOW_PIN = 5
    const val VARIANT_PIN_16 = 7

    private fun Pairing.address(): String? = when (this) {
        Pairing.Idle -> null
        is Pairing.Working -> address
        is Pairing.AskPin -> address
        is Pairing.ShowCode -> address
        is Pairing.Done -> address
        is Pairing.Failed -> address
    }

    /** The next state; news about any device but the one being paired changes nothing. */
    fun next(now: Pairing, event: PairEvent): Pairing {
        fun ours(address: String) = now.address() == address && now !is Pairing.Done && now !is Pairing.Failed
        return when (event) {
            is PairEvent.Start -> Pairing.Working(event.address)
            PairEvent.Leave -> Pairing.Idle
            is PairEvent.Request -> if (!ours(event.address)) now else when (event.variant) {
                VARIANT_PIN, VARIANT_PIN_16 -> Pairing.AskPin(event.address)
                VARIANT_CONFIRM, VARIANT_SHOW_PASSKEY -> Pairing.ShowCode(event.address, "%06d".format(event.key))
                VARIANT_SHOW_PIN -> Pairing.ShowCode(event.address, "%04d".format(event.key))
                else -> now
            }
            is PairEvent.PinSent -> if (ours(event.address)) Pairing.Working(event.address) else now
            is PairEvent.Bonded -> if (ours(event.address)) Pairing.Done(event.address) else now
            is PairEvent.Lost -> if (ours(event.address)) Pairing.Failed(event.address) else now
        }
    }
}

enum class Security(val key: String) { OPEN("open"), PSK("psk"), SAE("sae"), UNSUPPORTED("") }

/** [near] is false for a saved network the last scan did not see. */
data class WifiItem(val name: String, val security: Security, val level: Int, val connected: Boolean = false, val saved: Boolean = false, val near: Boolean = true)

/** One sighting of a network, as the radio reports it. */
data class Sighting(val name: String, val capabilities: String, val rssi: Int)

object WifiLogic {
    fun security(capabilities: String): Security = when {
        // a network that takes both is joined the older way, which every router of that kind accepts
        "PSK" in capabilities -> Security.PSK
        "SAE" in capabilities -> Security.SAE
        "EAP" in capabilities || "WEP" in capabilities -> Security.UNSUPPORTED
        else -> Security.OPEN
    }

    /**
     * 1 to 3 bars for a network in the scan, so in range: 1 is weak. 0 is kept for one that is not there at all, which
     * draws no signal (the captain: a black dot on a network that was not there looked like a weak signal).
     */
    fun bars(rssi: Int): Int = when { rssi >= -60 -> 3; rssi >= -70 -> 2; else -> 1 }

    /** One row a name, the strongest sighting; the connected one first, then saved ones, then by strength. Saved but out of reach still shows, below the rest, so it can be forgotten. */
    fun list(seen: List<Sighting>, saved: Set<String>, connected: String?): List<WifiItem> {
        val near = seen.filter { it.name.isNotBlank() }.groupBy { it.name }.map { (name, all) ->
            val best = all.maxBy { it.rssi }
            WifiItem(name, security(best.capabilities), bars(best.rssi), name == connected, name in saved)
        }.filter { it.security != Security.UNSUPPORTED || it.saved || it.connected }
        val away = (saved + listOfNotNull(connected)).filter { name -> near.none { it.name == name } }
            .map { WifiItem(it, Security.PSK, 0, it == connected, it in saved, near = false) }
        return (near + away).sortedWith(compareByDescending<WifiItem> { it.connected }.thenByDescending { it.near }.thenByDescending { it.saved }
            .thenByDescending { it.level }.thenBy { it.name.lowercase() })
    }

    /**
     * While the page is up the rows stay where they were, so a tap lands on the network that was under the finger
     * even as a scan comes in; new ones join below. Only the one the watch is on moves, to the top.
     */
    fun steady(before: List<WifiItem>, now: List<WifiItem>): List<WifiItem> {
        val place = before.withIndex().associate { it.value.name to it.index }
        return now.sortedWith(compareByDescending<WifiItem> { it.connected }.thenBy { place[it.name] ?: Int.MAX_VALUE })
    }

    /** A saved network joins with what the watch already holds: its password is only ever changed in the watch's own set-up. */
    fun asksPassword(item: WifiItem) = !item.saved && item.security != Security.OPEN

    /** Why a join did not work, as the helper says it; "Wrong password" only when the watch itself says so. */
    internal fun missed(why: String?): Joining = when (why) {
        "range" -> Joining.AWAY
        "password" -> Joining.WRONG
        "locked" -> Joining.LOCKED
        else -> Joining.FAILED
    }

    /** Wi-Fi passwords are 8 to 63 characters. */
    fun passwordOk(text: String) = text.length in 8..63

    /** The system wraps a name in quotes, and answers a placeholder when it will not say. */
    fun cleanName(raw: String?): String? = raw?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
}

/** Names other people chose, of any length, set in lines of one readable size. */
object NameLogic {
    private const val DOTS = "\u2026"

    /** A line may end before [at]: at a space, after a joining mark, or where a small letter meets a capital. */
    private fun seam(text: String, at: Int) =
        text[at].isWhitespace() || text[at - 1].isWhitespace() || text[at - 1] in "-_.,/" || (text[at - 1].isLowerCase() && text[at].isUpperCase())

    /** [name] in one line if it fits [room], else in two; what two lines can not hold ends in an ellipsis. [width] measures a line. */
    fun lines(name: String, room: Float, width: (String) -> Float): List<String> {
        val text = name.trim()
        fun fits(line: String) = width(line) <= room
        if (fits(text)) return listOf(text)
        // whole characters only, so an emoji is never cut in half
        val chars = java.text.BreakIterator.getCharacterInstance().apply { setText(text) }
        val ends = generateSequence(chars.next()) { chars.next() }.takeWhile { it != java.text.BreakIterator.DONE }.toList()
        fun head(end: Int) = text.substring(0, end).trimEnd()
        fun rest(end: Int) = text.substring(end).trimStart()
        val full = ends.lastOrNull { it < text.length && fits(head(it)) } ?: ends.first()
        if (full == text.length) return listOf(text)
        val seam = ends.lastOrNull { it <= full && seam(text, it) }
        // a seam reads best, unless filling the line saves letters; only a space is worth a first line left mostly empty
        val cut = when {
            seam == null -> full
            fits(rest(seam)) -> seam
            fits(rest(full)) -> full
            text[seam].isWhitespace() || text[seam - 1].isWhitespace() || width(head(seam)) >= room / 2f -> seam
            else -> full
        }
        val second = rest(cut)
        if (fits(second)) return listOf(head(cut), second)
        val kept = ends.map { it - (text.length - second.length) }.lastOrNull { it > 0 && fits(second.substring(0, it).trimEnd() + DOTS) } ?: 0
        return listOf(head(cut), second.substring(0, kept).trimEnd() + DOTS)
    }
}

/** The two radio switches as a person sees them. */
data class Radios(val wifi: Boolean, val bluetooth: Boolean)

/** What has to be told to the system, in this order; null leaves a switch alone. */
data class RadioPlan(val airplane: Boolean? = null, val wifi: Boolean? = null, val bluetooth: Boolean? = null)

/**
 * Wear OS switches Wi-Fi back on a few seconds after an app switches it off; only airplane mode keeps it off.
 * So "Wi-Fi off" is airplane mode with Bluetooth put back as it was.
 */
object RadioLogic {
    fun wifi(on: Boolean, now: Radios) =
        if (on) RadioPlan(airplane = false, wifi = true, bluetooth = now.bluetooth) else RadioPlan(airplane = true, bluetooth = now.bluetooth)

    fun bluetooth(on: Boolean) = RadioPlan(bluetooth = on)
}

object ScreenLogic {
    const val STEPS = 5
    private val levels = intArrayOf(20, 60, 110, 175, 255)

    fun brightness(step: Int): Int = levels[(step - 1).coerceIn(0, STEPS - 1)]
    fun step(brightness: Int): Int = levels.indices.minBy { kotlin.math.abs(levels[it] - brightness) } + 1

    /** Tries [step] on the whole watch with [write]; when the watch refuses, answers the step bunnyOS has to keep for its own window. */
    fun keep(step: Int, write: (Int) -> Boolean): Int? = step.coerceIn(1, STEPS).takeUnless { write(brightness(it)) }

    /** A step as a window's own brightness; null leaves it to the system. */
    fun window(step: Int?): Float = step?.let { brightness(it) / 255f } ?: -1f
}

/** The on-watch keyboard: twelve big keys, each opening the characters on it. */
object KeyLogic {
    val groups: List<String> = listOf("abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz", "123", ".-_", "!?@", "(+)")
    private val opened = mapOf(
        "123" to "1234567890", ".-_" to " .-_,:;'\"/\\|", "!?@" to "!?@#$%&*~^`", "(+)" to "()[]{}<>+=",
    )
    /** Both cases of a letter key at once, so there is no shift to find. */
    fun characters(group: String): List<Char> = (opened[group] ?: (group + group.uppercase())).toList()
    val digits: List<Char> = "1234567890".toList()
}
