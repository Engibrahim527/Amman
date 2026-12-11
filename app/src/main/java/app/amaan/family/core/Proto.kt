package app.amaan.family.core

import kotlinx.serialization.Serializable

object Proto {
    const val PORT = 47821
    const val SERVICE_TYPE = "_amaan._tcp."
    const val HEADER_KEY = "X-Amaan-Key"
    /** Requests older/newer than this are rejected (replay protection). */
    const val MAX_SKEW_MS = 5 * 60_000L
}

@Serializable
data class Command(
    val type: String,
    val minutes: Int = 0,
    val dailyLimitMin: Int? = null,
    val bedtimeEnabled: Boolean? = null,
    val bedStart: Int? = null,
    val bedEnd: Int? = null,
    val blockedApps: Set<String>? = null,
) {
    companion object {
        const val LOCK = "lock"
        const val UNLOCK = "unlock"
        const val BONUS = "bonus"
        const val SET_RULES = "set_rules"
    }
}

/** Decrypted request body. */
@Serializable
data class Req(val ts: Long, val nonce: String, val op: String, val cmd: Command? = null)

/** Decrypted response body. */
@Serializable
data class Resp(
    val ok: Boolean,
    val error: String? = null,
    val status: ChildStatus? = null,
    val apps: List<AppInfo>? = null,
)

@Serializable
data class PairReq(
    val code: String,
    val parentName: String,
    /** Same value for retries from one "Add child" screen, so a retry after a lost reply still succeeds. */
    val session: String = "",
)

@Serializable
data class PairResp(
    val ok: Boolean,
    val error: String? = null,
    val childId: String = "",
    val name: String = "",
    val keyId: String = "",
    val secret: String = "",
)

/** Public "I'm an Amaan child phone" answer, used when scanning the home Wi-Fi. No secrets. */
@Serializable
data class Hello(val app: String = "amaan", val id: String, val name: String)
