package app.amaan.family.core

import kotlinx.serialization.Serializable

/** Rules that live on the child's phone and are enforced there, even when offline. */
@Serializable
data class Rules(
    val manualLock: Boolean = false,
    /** Daily screen-time limit in minutes. 0 = no limit. */
    val dailyLimitMin: Int = 0,
    /** Extra minutes granted for [bonusDay] only. */
    val bonusMin: Int = 0,
    val bonusDay: String = "",
    val bedtimeEnabled: Boolean = false,
    /** Minutes after midnight. */
    val bedStart: Int = 21 * 60,
    val bedEnd: Int = 7 * 60,
    val blockedApps: Set<String> = emptySet(),
    /** Until this time (epoch ms) bedtime and the daily limit are paused. */
    val overrideUntil: Long = 0L,
)

enum class LockReason { NONE, MANUAL, LIMIT, BEDTIME }

@Serializable
data class AppUsage(val pkg: String, val name: String, val minutes: Int)

@Serializable
data class AppInfo(val pkg: String, val name: String)

@Serializable
data class ChildStatus(
    val deviceName: String,
    val reason: LockReason,
    val usedMin: Int,
    val remainingMin: Int, // -1 = unlimited
    val rules: Rules,
    val topApps: List<AppUsage>,
    val battery: Int,
    val deviceOwner: Boolean,
    val adminActive: Boolean,
    val overlayOk: Boolean,
    val usageOk: Boolean,
    val addresses: List<String>,
    val time: Long,
    val homeMode: Boolean = false,
    val alwaysOn: Boolean = false,      // accessibility "always-on protection" is on
    val stoppedTimes: Int = 0,          // how many times the phone stopped Amaan (last 3 days)
    val version: String = "",
) {
    val locked get() = reason != LockReason.NONE
}

/** A parent phone that has been linked to this child phone. */
@Serializable
data class PairedParent(val keyId: String, val name: String, val secret: String)

/** A child phone stored on the parent's phone. */
@Serializable
data class ChildDevice(
    val id: String,
    val name: String,
    val hosts: List<String>,
    val port: Int,
    val keyId: String,
    val secret: String,
)
