package com.openfit3.health.now

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HealthSyncEngineTest {
    private val now = 1_700_000_000_000L

    @Test
    fun pushesRecordsAndSkipsUnchangedOnNextSync() {
        val platform = FakePlatform(granted = setOf("write:steps", "write:heart-rate"))
        val ledger = FakeLedger()
        val source = FakeSource(
            listOf(
                steps("steps:1", 100),
                heartRate("hr:1", 72),
            ),
        )
        val engine = HealthSyncEngine(platform, ledger, source, clock = { now })

        val first = runSync(engine)
        assertEquals(HealthSyncOutcome.SYNCED, first.outcome)
        assertEquals(2, first.availableRecords)
        assertEquals(2, first.writtenRecords)
        assertEquals(2, platform.inserted.size)
        assertEquals(2, ledger.entries.size)
        assertEquals(now, first.finishedAt)
        assertEquals(1L, ledger.entries.values.first().version)

        val second = runSync(engine)
        assertEquals(HealthSyncOutcome.UP_TO_DATE, second.outcome)
        assertEquals(0, second.writtenRecords)
        assertEquals(2, second.alreadySynced)
        assertEquals(2, platform.inserted.size)
    }

    @Test
    fun contentChangeBumpsVersionAndRewritesSameClientId() {
        val platform = FakePlatform(granted = setOf("write:steps"))
        val ledger = FakeLedger()
        val source = FakeSource(listOf(steps("steps:1", 100)))
        val engine = HealthSyncEngine(platform, ledger, source, clock = { now })
        runSync(engine)

        source.records = listOf(steps("steps:1", 150))
        val result = runSync(engine)
        assertEquals(HealthSyncOutcome.SYNCED, result.outcome)
        assertEquals(1, result.writtenRecords)
        assertEquals(2, platform.inserted.size)
        assertEquals(platform.inserted[0].clientRecordId, platform.inserted[1].clientRecordId)
        assertEquals(1L, platform.inserted[0].version)
        assertEquals(2L, platform.inserted[1].version)
        assertEquals(2L, ledger.entries.values.single().version)
    }

    @Test
    fun filtersByWritePermissionsAndReportsMissingTypes() {
        val platform = FakePlatform(granted = setOf("write:steps"))
        val ledger = FakeLedger()
        val source = FakeSource(
            listOf(
                steps("steps:1", 100),
                heartRate("hr:1", 72),
            ),
        )
        val engine = HealthSyncEngine(platform, ledger, source, clock = { now })
        val partial = runSync(engine)
        assertEquals(HealthSyncOutcome.PARTIAL, partial.outcome)
        assertEquals(1, partial.writtenRecords)
        assertEquals(setOf(HealthDataType.HEART_RATE), partial.missingPermissions)
        assertEquals(1, platform.inserted.size)
        assertEquals(HealthDataType.STEPS, platform.inserted.single().record.dataType)

        platform.granted = emptySet()
        source.records = listOf(heartRate("hr:2", 75))
        val blocked = runSync(engine)
        assertEquals(HealthSyncOutcome.NEEDS_PERMISSIONS, blocked.outcome)
        assertEquals(setOf(HealthDataType.HEART_RATE), blocked.missingPermissions)
        assertEquals(1, platform.inserted.size)
    }

    @Test
    fun failedBatchLeavesUncommittedRecordsPendingForRetry() {
        val platform = FakePlatform(granted = setOf("write:steps"))
        val ledger = FakeLedger()
        val source = FakeSource(
            (1..250).map { steps("steps:$it", it.toLong()) },
        )
        val engine = HealthSyncEngine(platform, ledger, source, clock = { now })

        platform.failOnInsert = true
        val failed = runSync(engine)
        assertEquals(HealthSyncOutcome.FAILED, failed.outcome)
        assertNotNull(failed.error)
        assertEquals(0, failed.writtenRecords)
        assertTrue(ledger.entries.isEmpty())

        platform.failOnInsert = false
        platform.failAfterInsertCount = 200
        val partial = runSync(engine)
        assertEquals(HealthSyncOutcome.PARTIAL, partial.outcome)
        assertEquals(200, partial.writtenRecords)
        assertEquals(200, ledger.entries.size)

        platform.failAfterInsertCount = null
        val retry = runSync(engine)
        assertEquals(HealthSyncOutcome.SYNCED, retry.outcome)
        assertEquals(50, retry.writtenRecords)
        assertEquals(250, ledger.entries.size)
        assertEquals(250, platform.inserted.map { it.clientRecordId }.toSet().size)
    }

    @Test
    fun deduplicatesRecordsByStableClientIdWithinOnePass() {
        val platform = FakePlatform(granted = setOf("write:steps"))
        val ledger = FakeLedger()
        val source = FakeSource(
            listOf(
                steps("steps:1", 100),
                steps("steps:1", 150),
            ),
        )
        val engine = HealthSyncEngine(platform, ledger, source, clock = { now })
        val result = runSync(engine)
        assertEquals(1, result.availableRecords)
        assertEquals(1, result.writtenRecords)
        val written = platform.inserted.single().record as HealthRecord.Steps
        assertEquals(150, written.count)
    }

    @Test
    fun availabilityAndSourceFailuresAreReported() {
        val platform = FakePlatform(granted = setOf("write:steps"))
        val ledger = FakeLedger()
        val source = FakeSource(emptyList())
        val engine = HealthSyncEngine(platform, ledger, source, clock = { now })

        platform.availability = HealthPlatformAvailability.UNAVAILABLE
        assertEquals(HealthSyncOutcome.UNAVAILABLE, runSync(engine).outcome)

        platform.availability = HealthPlatformAvailability.UPDATE_REQUIRED
        assertEquals(HealthSyncOutcome.UPDATE_REQUIRED, runSync(engine).outcome)

        platform.availability = HealthPlatformAvailability.AVAILABLE
        source.fail = true
        val failure = runSync(engine)
        assertEquals(HealthSyncOutcome.FAILED, failure.outcome)
        assertTrue(failure.error.orEmpty().contains("collect failed"))
    }

    @Test
    fun clientRecordIdsAreStableShortAndDistinct() {
        val first = HealthRecordFormatter.formatClientRecordId("fit3-watch", steps("steps:1", 100))
        val again = HealthRecordFormatter.formatClientRecordId("fit3-watch", steps("steps:1", 200))
        val other = HealthRecordFormatter.formatClientRecordId("fit3-watch", steps("steps:2", 100))
        assertEquals(first, again)
        assertTrue(first.startsWith("openfit3-"))
        assertTrue(first.length <= 48)
        assertTrue(first != other)
    }

    private fun runSync(engine: HealthSyncEngine): HealthSyncResult = runBlocking { engine.sync() }

    private fun steps(id: String, count: Long) = HealthRecord.Steps(
        start = now - 60_000L,
        end = now,
        count = count,
        stableId = id,
    )

    private fun heartRate(id: String, bpm: Int) = HealthRecord.HeartRate(
        time = now,
        beatsPerMinute = bpm,
        stableId = id,
    )

    private class FakeSource(var records: List<HealthRecord>) : HealthDataSource {
        var fail = false
        override val id: String = "fit3-watch"

        override suspend fun collect(): List<HealthRecord> {
            if (fail) error("collect failed")
            return records
        }
    }

    private class FakeLedger : HealthSyncLedger {
        val entries = LinkedHashMap<String, HealthLedgerEntry>()

        override fun loadAll(): Map<String, HealthLedgerEntry> = entries.toMap()

        override fun commit(entries: List<HealthLedgerEntry>, now: Long) {
            entries.forEach { this.entries[it.clientRecordId] = it }
        }
    }

    private class FakePlatform(
        var granted: Set<String>,
        var availability: HealthPlatformAvailability = HealthPlatformAvailability.AVAILABLE,
    ) : HealthPlatform {
        val inserted = mutableListOf<HealthRecordWrite>()
        var failOnInsert = false
        var failAfterInsertCount: Int? = null

        override fun availability(): HealthPlatformAvailability = availability

        override fun writePermissions(): Map<HealthDataType, String> = mapOf(
            HealthDataType.STEPS to "write:steps",
            HealthDataType.HEART_RATE to "write:heart-rate",
            HealthDataType.OXYGEN_SATURATION to "write:spo2",
            HealthDataType.SLEEP to "write:sleep",
            HealthDataType.ACTIVE_CALORIES to "write:calories",
            HealthDataType.DISTANCE to "write:distance",
            HealthDataType.FLOORS_CLIMBED to "write:floors",
            HealthDataType.HYDRATION to "write:hydration",
        )

        override suspend fun grantedPermissions(): Set<String> = granted

        override suspend fun insert(records: List<HealthRecordWrite>) {
            if (failOnInsert) error("insert failed")
            val limit = failAfterInsertCount
            if (limit != null && inserted.size >= limit) error("quota exceeded")
            inserted += records
        }
    }
}
