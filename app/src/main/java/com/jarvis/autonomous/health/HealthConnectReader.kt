package com.jarvis.autonomous.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import java.time.Period
import java.time.ZoneId

/**
 * 1.36.10 (audit 0031 §3 gap 8, `cat-health-connect` executor) —
 * thin suspend wrapper over the Health Connect client. All
 * shaping/formatting lives in the pure [HealthReadPolicy]; this
 * file only talks to the client and maps records onto
 * [HealthReadPolicy.HealthReadData]. CI-gated (needs the
 * connect-client AAR + a device with Health Connect) — NOT in the
 * JVM harness. API signatures were verified by javap against
 * connect-client 1.1.0 before landing (see BUILD_NOTES §1).
 *
 * Read-only: no insert/update/delete call exists in this file.
 * Health data never leaves the phone — the caller speaks only
 * the formatted summary.
 */
object HealthConnectReader {

    val REQUIRED_PERMISSIONS: Set<String> = setOf(
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    )

    sealed interface Status {
        /** Health Connect is available on this device. */
        data object Available : Status

        /** No Health Connect provider (pre-14 without the app, or disabled). */
        data object Unavailable : Status

        /** The provider is installed but needs an update. */
        data object UpdateRequired : Status
    }

    fun sdkStatus(context: Context): Status = when (
        HealthConnectClient.getSdkStatus(context)
    ) {
        HealthConnectClient.SDK_AVAILABLE -> Status.Available
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Status.UpdateRequired
        else -> Status.Unavailable
    }

    suspend fun grantedPermissions(context: Context): Set<String> =
        HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()

    fun hasAllPermissions(granted: Set<String>): Boolean =
        REQUIRED_PERMISSIONS.all { it in granted }

    /**
     * Read everything [HealthReadPolicy] needs for one metric ×
     * period: sleep sessions (queried one day back so a session
     * that started last evening is not missed), the steps total,
     * per-day steps for the week, and exercise sessions. All reads
     * are best-effort per record type — one failing read never
     * fails the whole result (that type comes back empty and the
     * policy reports "data nahi mila" for it).
     */
    suspend fun read(
        context: Context,
        metric: String,
        period: String,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): HealthReadPolicy.HealthReadData {
        val client = HealthConnectClient.getOrCreate(context)
        val range = HealthReadPolicy.periodRange(period, nowMs)
        val start = Instant.ofEpochMilli(range.startMs)
        val end = Instant.ofEpochMilli(range.endMs)
        val filter = TimeRangeFilter.between(start, end)

        val sleeps = runCatching {
            val sleepRange = HealthReadPolicy.sleepQueryRange(period, nowMs)
            val q = TimeRangeFilter.between(
                Instant.ofEpochMilli(sleepRange.startMs),
                Instant.ofEpochMilli(sleepRange.endMs)
            )
            client.readRecords(
                ReadRecordsRequest(SleepSessionRecord::class, timeRangeFilter = q)
            ).records.map { rec ->
                val awakeMs = rec.stages
                    .filter { it.stage == SleepSessionRecord.STAGE_TYPE_AWAKE ||
                        it.stage == SleepSessionRecord.STAGE_TYPE_OUT_OF_BED ||
                        it.stage == SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED }
                    .sumOf { it.endTime.toEpochMilli() - it.startTime.toEpochMilli() }
                HealthReadPolicy.SleepInfo(
                    startMs = rec.startTime.toEpochMilli(),
                    endMs = rec.endTime.toEpochMilli(),
                    awakeMs = awakeMs,
                    title = rec.title ?: ""
                )
            }
        }.getOrDefault(emptyList())

        val stepsTotal = runCatching {
            client.aggregate(
                AggregateRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = filter
                )
            )[StepsRecord.COUNT_TOTAL] ?: 0L
        }.getOrDefault(0L)

        val daySteps = runCatching {
            if (period == "week" || metric == "summary") {
                client.aggregateGroupByPeriod(
                    AggregateGroupByPeriodRequest(
                        metrics = setOf(StepsRecord.COUNT_TOTAL),
                        timeRangeFilter = filter,
                        timeRangeSlicer = Period.ofDays(1)
                    )
                ).map { g ->
                    // The bucket start is a LocalDateTime (local
                    // midnight), NOT an Instant — convert in the
                    // device zone to the day-start epoch ms the
                    // policy's daySteps expects.
                    g.startTime.atZone(zone).toInstant().toEpochMilli() to
                        (g.result[StepsRecord.COUNT_TOTAL] ?: 0L)
                }
            } else emptyList()
        }.getOrDefault(emptyList())

        val workouts = runCatching {
            client.readRecords(
                ReadRecordsRequest(ExerciseSessionRecord::class, timeRangeFilter = filter)
            ).records.map { rec ->
                HealthReadPolicy.WorkoutInfo(
                    type = rec.exerciseType,
                    startMs = rec.startTime.toEpochMilli(),
                    endMs = rec.endTime.toEpochMilli(),
                    title = rec.title ?: ""
                )
            }
        }.getOrDefault(emptyList())

        return HealthReadPolicy.HealthReadData(
            sleeps = sleeps,
            stepsTotal = stepsTotal,
            daySteps = daySteps,
            workouts = workouts
        )
    }
}
