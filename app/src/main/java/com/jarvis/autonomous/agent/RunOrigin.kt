package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — Mika §2 (RunSpec / RunProvenance):
 * every run records its origin + attendance + capabilities.
 *
 * OriginCapabilities is the safety core for background runs:
 * phone UI = all (with the normal gates); Channel = only
 * create/manage schedules; Trigger (scheduled/automation) = NO
 * payments, NO sends to new recipients, NO deletes, NO security
 * changes, NO self-portrait changes — a scheduled run that needs
 * one of those parks as a pending confirmation instead of doing
 * it; Child (sub-task) = no payments, no schedule creation.
 * Unattended runs are the strictest by construction.
 *
 * Pure Kotlin — no Android imports.
 */
object RunOrigin {

    enum class Origin { UI, CHANNEL, TRIGGER, CHILD }
    enum class Attendance { PRESENT, REACHABLE, UNATTENDED }

    data class Capabilities(
        val mayPay: Boolean,
        val maySendToNewRecipient: Boolean,
        val mayDelete: Boolean,
        val mayChangeSecurity: Boolean,
        val mayCreateSchedule: Boolean,
        val mayPost: Boolean
    )

    /** THE table: one row per origin. A run that needs more parks instead of doing it. */
    fun capabilitiesFor(origin: Origin): Capabilities = when (origin) {
        Origin.UI -> Capabilities(
            mayPay = true, maySendToNewRecipient = true, mayDelete = true,
            mayChangeSecurity = true, mayCreateSchedule = true, mayPost = true
        )
        Origin.CHANNEL -> Capabilities(
            mayPay = false, maySendToNewRecipient = false, mayDelete = false,
            mayChangeSecurity = false, mayCreateSchedule = true, mayPost = false
        )
        Origin.TRIGGER -> Capabilities(
            mayPay = false, maySendToNewRecipient = false, mayDelete = false,
            mayChangeSecurity = false, mayCreateSchedule = false, mayPost = false
        )
        Origin.CHILD -> Capabilities(
            mayPay = false, maySendToNewRecipient = true, mayDelete = false,
            mayChangeSecurity = false, mayCreateSchedule = false, mayPost = false
        )
    }

    enum class NeedKind { PAY, SEND_NEW, DELETE, SECURITY_CHANGE, CREATE_SCHEDULE, POST }

    /**
     * True when a run of [origin] may do [need]. False = the run
     * must PARK as a pending confirmation with the reason,
     * never do it silently.
     */
    fun allowed(origin: Origin, need: NeedKind): Boolean {
        val caps = capabilitiesFor(origin)
        return when (need) {
            NeedKind.PAY -> caps.mayPay
            NeedKind.SEND_NEW -> caps.maySendToNewRecipient
            NeedKind.DELETE -> caps.mayDelete
            NeedKind.SECURITY_CHANGE -> caps.mayChangeSecurity
            NeedKind.CREATE_SCHEDULE -> caps.mayCreateSchedule
            NeedKind.POST -> caps.mayPost
        }
    }

    /** The park reason a blocked run records (plain words, no codes in the UI). */
    fun parkReason(origin: Origin, need: NeedKind): String = when (need) {
        NeedKind.PAY -> "Scheduled run cannot pay — approval needed (origin=$origin)."
        NeedKind.SEND_NEW -> "Scheduled run cannot message a new person — approval needed (origin=$origin)."
        NeedKind.DELETE -> "Scheduled run cannot delete — approval needed (origin=$origin)."
        NeedKind.SECURITY_CHANGE -> "Scheduled run cannot change security settings — approval needed (origin=$origin)."
        NeedKind.CREATE_SCHEDULE -> "This run cannot create schedules — approval needed (origin=$origin)."
        NeedKind.POST -> "Scheduled run cannot post — approval needed (origin=$origin)."
    }

    /** Parse a stored origin name (unknown/corrupt = UI, the least privileged safe default is TRIGGER — see below). */
    fun parseOrigin(raw: String): Origin = when (raw.trim().uppercase()) {
        "UI" -> Origin.UI
        "CHANNEL" -> Origin.CHANNEL
        "TRIGGER" -> Origin.TRIGGER
        "CHILD" -> Origin.CHILD
        // Unknown origin = strictest: a run whose provenance
        // cannot be proven is treated as unattended automation.
        else -> Origin.TRIGGER
    }

    fun parseAttendance(raw: String): Attendance = when (raw.trim().uppercase()) {
        "PRESENT" -> Attendance.PRESENT
        "REACHABLE" -> Attendance.REACHABLE
        else -> Attendance.UNATTENDED
    }
}
