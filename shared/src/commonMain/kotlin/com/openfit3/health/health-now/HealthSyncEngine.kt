package com.openfit3.health.now

/**
 * Orchestrates collection, deduplication, permission filtering and batched writes from the
 * watch database to Android Health. Free of Android/Health Connect dependencies.
 */
class HealthSyncEngine(
    private val platform: HealthPlatform,
    private val ledger: HealthSyncLedger,
    private val source: HealthDataSource,
    private val clock: () -> Long = { 0L },
) {
    suspend fun sync(): HealthSyncResult {
        val now = clock()
        val availability = platform.availability()
        if (availability != HealthPlatformAvailability.AVAILABLE) {
            return HealthSyncResult(
                outcome = if (availability == HealthPlatformAvailability.UPDATE_REQUIRED) {
                    HealthSyncOutcome.UPDATE_REQUIRED
                } else {
                    HealthSyncOutcome.UNAVAILABLE
                },
                finishedAt = now,
            )
        }

        val collected = try {
            source.collect()
        } catch (error: Exception) {
            return HealthSyncResult(
                outcome = HealthSyncOutcome.FAILED,
                error = describe(error),
                finishedAt = now,
            )
        }

        val granted = try {
            platform.grantedPermissions()
        } catch (error: Exception) {
            return HealthSyncResult(
                outcome = HealthSyncOutcome.FAILED,
                availableRecords = collected.size,
                error = describe(error),
                finishedAt = now,
            )
        }
        val permissions = platform.writePermissions()
        val previousEntries = ledger.loadAll()

        val pending = ArrayList<PendingRecord>()
        val blockedTypes = LinkedHashSet<HealthDataType>()
        var alreadySynced = 0

        // Deduplicate by client record id so corrected records replace earlier values in the
        // same batch instead of being written twice.
        val byClientId = LinkedHashMap<String, HealthRecord>()
        for (record in collected) {
            byClientId[HealthRecordFormatter.formatClientRecordId(source.id, record)] = record
        }
        for ((clientId, record) in byClientId) {
            val permission = permissions[record.dataType]
            if (permission == null || permission !in granted) {
                blockedTypes += record.dataType
                continue
            }
            val fingerprint = HealthRecordFormatter.formatFingerprint(record)
            val previous = previousEntries[clientId]
            if (previous != null && previous.sourceId == source.id &&
                previous.fingerprint == fingerprint
            ) {
                alreadySynced++
                continue
            }
            pending += PendingRecord(
                sourceId = source.id,
                record = record,
                clientRecordId = clientId,
                fingerprint = fingerprint,
                version = (previous?.version ?: 0L) + 1L,
            )
        }

        var written = 0
        var failure: String? = null
        for (chunk in pending.chunked(MAX_BATCH_SIZE)) {
            try {
                platform.insert(chunk.map {
                    HealthRecordWrite(it.record, it.clientRecordId, it.version)
                })
                ledger.commit(
                    chunk.map {
                        HealthLedgerEntry(it.clientRecordId, it.sourceId, it.fingerprint, it.version)
                    },
                    now,
                )
                written += chunk.size
            } catch (error: Exception) {
                failure = describe(error)
                break
            }
        }

        val outcome = when {
            failure != null -> if (written > 0) HealthSyncOutcome.PARTIAL else HealthSyncOutcome.FAILED
            blockedTypes.isNotEmpty() ->
                if (written > 0) HealthSyncOutcome.PARTIAL else HealthSyncOutcome.NEEDS_PERMISSIONS
            written > 0 -> HealthSyncOutcome.SYNCED
            else -> HealthSyncOutcome.UP_TO_DATE
        }
        return HealthSyncResult(
            outcome = outcome,
            availableRecords = byClientId.size,
            writtenRecords = written,
            alreadySynced = alreadySynced,
            missingPermissions = blockedTypes,
            error = failure,
            finishedAt = now,
        )
    }

    private data class PendingRecord(
        val sourceId: String,
        val record: HealthRecord,
        val clientRecordId: String,
        val fingerprint: String,
        val version: Long,
    )

    private fun describe(error: Exception): String {
        val detail = error.message?.takeIf { it.isNotBlank() }?.take(160)
        return if (detail != null) "${error.javaClass.simpleName}: $detail"
        else error.javaClass.simpleName
    }

    companion object {
        private const val MAX_BATCH_SIZE = 200
    }
}
