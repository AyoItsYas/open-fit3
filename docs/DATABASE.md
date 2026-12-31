# Local database and backups

OpenFit3 stores its local state in a single SQLite database (`openfit3.db`) defined in
`shared/src/commonMain/kotlin/com/openfit3/database/DatabaseSchema.kt`.

## Tables

The schema covers three groups of data:

| Group | Tables |
| --- | --- |
| App settings | `app_setting` |
| Watch/protocol state | `device`, `watch_settings`, `band_profile`, `band_profile_trigger`, `band_profile_trigger_config`, `battery_reading`, `protocol_state`, `protocol_frame` |
| Health data | `health_snapshot`, `step_record`, `step_history`, `heart_rate_sample`, `stress_sample`, `spo2_sample`, `sleep_episode`, `sleep_stage`, `sleep_combined`, `sleep_snoring`, `sleep_goal`, `water_intake` |

All tables use stable text/composite natural keys (device address, timestamps, record ids)
so syncs upsert idempotently. Nullable columns are used wherever the protocol may omit a
value.

## Watch data pipeline

- `WatchPersistenceMapper` (health folder) converts `ProtocolState` snapshots, protocol log
  frames, and pipeline-collected health samples into a `WatchWriteBatch`.
- `HealthPacketCollector` (health folder, fed by the BLE transport) extracts detailed
  heart-rate/stress/SpO2 sample history while the protocol and codec layers stay stateless.
- `WatchDataPersister` applies each batch to the watch tables on a background coroutine
  whenever `Fit3BleClient` publishes new state.

## Android Health export

- Watch data flows one way: watch → local database → Android Health (Health Connect).
- `HealthDataReshaper` translates persisted watch rows into platform-neutral records.
  Supported types are steps, distance, active calories, floors, heart rate, SpO2, sleep
  sessions with stages, and hydration. Unsupported watch details (stress, step walk/run
  split, heart-rate min/max, sleep score, water metadata, etc.) stay in the watch tables.
- `HealthSyncEngine` fingerprints records, uses a separate local sync ledger
  (`openfit3_health_sync.db`) to skip unchanged records, bumps record versions only when
  content changes, and upserts into Health Connect in batches.
- Health Connect data from other apps is not copied into this database.

## Forward compatibility policy

- Schema changes must be additive: add tables, add nullable/defaulted columns, add indexes.
  Never drop or rename tables/columns or repurpose an existing column.
- Schema version starts at `1` (currently `1`, the first-release baseline schema). This release
  contains the full schema directly; future releases append contiguous `SchemaMigration`
  entries that upgrade the previous version additively.
- Backups carry the schema version that produced them. Importing an older or equal backup
  is supported: missing tables/columns take defaults and unknown legacy columns are
  ignored by the restore planner.
- Importing a backup from a newer schema version is rejected
  (`UnsupportedBackupVersionException`). Downgrading the database file is also rejected.

## Backup archive

`BackupArchive` produces a plain ZIP (stored entries, no external dependencies):

```
manifest.json
  {"format":"openfit3-backup","formatVersion":1,"schemaVersion":1,
   "appVersion":"1.0","exportedAtMillis":...,"tableCount":15}
database.json
  {"formatVersion":1,"schemaVersion":1,"tables":[
     {"name":"app_setting","columns":["key","value"],"rows":[["theme_mode","dark"]]}, ...
  ]}
```

`OpenFitDatabase.exportBackup()` reads every known table into this archive, and
`OpenFitDatabase.importBackup()` validates the archive, builds a `RestorePlan` against the
current schema, and replaces the database contents in a single transaction.
