package com.openfit3.database

/** SQLite storage classes used by the schema. */
enum class ColumnType(val sql: String) {
    INTEGER("INTEGER"),
    REAL("REAL"),
    TEXT("TEXT"),
}

data class ColumnSpec(
    val name: String,
    val type: ColumnType,
    val nullable: Boolean = true,
    val defaultSql: String? = null,
)

data class TableSpec(
    val name: String,
    val columns: List<ColumnSpec>,
    val primaryKey: List<String>,
) {
    fun column(name: String): ColumnSpec? = columns.firstOrNull { it.name == name }

    val createSql: String
        get() {
            require(columns.isNotEmpty()) { "Table $name has no columns" }
            val columnsByName = columns.associateBy { it.name }
            val primaryKey = primaryKey.toSet()
            require(primaryKey.all { it in columnsByName }) {
                "Table $name declares unknown primary key column"
            }
            val singleIntegerPrimaryKey = primaryKey.size == 1 &&
                columnsByName.getValue(primaryKey.first()).type == ColumnType.INTEGER
            val definitions = columns.map { column ->
                val isPrimaryKey = column.name in primaryKey
                buildString {
                    append(quoteIdentifier(column.name))
                    append(' ')
                    append(column.type.sql)
                    when {
                        singleIntegerPrimaryKey && isPrimaryKey -> append(" PRIMARY KEY")
                        isPrimaryKey || !column.nullable -> append(" NOT NULL")
                    }
                    column.defaultSql?.let {
                        append(" DEFAULT ")
                        append(it)
                    }
                }
            }.toMutableList()
            if (!singleIntegerPrimaryKey) {
                definitions += "PRIMARY KEY (${primaryKey.joinToString(", ") { quoteIdentifier(it) }})"
            }
            return "CREATE TABLE IF NOT EXISTS ${quoteIdentifier(name)} (${definitions.joinToString(", ")})"
        }
}

data class SchemaMigration(
    val fromVersion: Int,
    val toVersion: Int,
    val statements: List<String>,
)

fun quoteIdentifier(identifier: String): String = "\"${identifier.replace("\"", "\"\"")}\""

/**
 * Authoritative schema for OpenFit3's local SQLite database.
 *
 * Compatibility policy:
 * - Releases may only make additive schema changes: create new tables, add nullable
 *   columns (or columns with a constant default), and add indexes. Tables and columns
 *   are never dropped, renamed, or repurposed so old backups stay importable.
 * - Backups record the schema version that produced them. Importing a backup from an
 *   older or equal schema version is supported; importing from a newer version is
 *   rejected because downgrades are not supported.
 * - Every version bump adds a contiguous [SchemaMigration] entry from the previous
 *   version.
 */
object DatabaseSchema {
    /** First-release schema version; future releases append migrations from this baseline. */
    const val VERSION = 1

    val tables: List<TableSpec> = listOf(
        TableSpec(
            name = "app_setting",
            primaryKey = listOf("key"),
            columns = listOf(
                text("key", nullable = false),
                text("value", nullable = false),
            ),
        ),
        TableSpec(
            name = "device",
            primaryKey = listOf("address"),
            columns = listOf(
                text("address", nullable = false),
                text("name"),
                int("paired"),
                int("rssi"),
                text("software_version"),
                int("created_at_ms"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "watch_settings",
            primaryKey = listOf("device_address"),
            columns = listOf(
                text("device_address", nullable = false),
                int("brightness"),
                int("auto_brightness"),
                int("always_on_display"),
                int("raise_to_wake"),
                int("touch_to_wake"),
                int("auto_media_control"),
                int("timeout_seconds"),
                int("double_press_action"),
                int("status_indicator"),
                int("vibration_intensity"),
                int("sleep_mode"),
                int("sync_sleep_mode"),
                int("theatre_mode"),
                int("right_wrist"),
                int("button_on_right"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "band_profile",
            primaryKey = listOf("profile_id"),
            columns = listOf(
                text("profile_id", nullable = false),
                text("name", nullable = false),
                text("description"),
                ColumnSpec("is_default", ColumnType.INTEGER, nullable = false, defaultSql = "0"),
                int("auto_brightness"),
                int("always_on_display"),
                int("raise_to_wake"),
                int("sleep_mode"),
                int("touch_to_wake"),
                int("auto_media_control"),
                int("vibration"),
                int("theatre_mode"),
                int("right_wrist"),
                int("button_on_right"),
                int("notification_enabled"),
                int("notification_all_apps_enabled"),
                int("notification_screen_off_only"),
                int("notification_mute_phone_notifications"),
                text("notification_disabled_apps"),
                int("created_at_ms", nullable = false),
                int("updated_at_ms", nullable = false),
            ),
        ),
        TableSpec(
            name = "band_profile_trigger",
            primaryKey = listOf("trigger_id"),
            columns = listOf(
                text("trigger_id", nullable = false),
                text("trigger_type", nullable = false),
                text("profile_id", nullable = false),
                ColumnSpec("enabled", ColumnType.INTEGER, nullable = false, defaultSql = "1"),
                int("created_at_ms", nullable = false),
                int("updated_at_ms", nullable = false),
            ),
        ),
        TableSpec(
            name = "band_profile_trigger_config",
            primaryKey = listOf("trigger_id", "key"),
            columns = listOf(
                text("trigger_id", nullable = false),
                text("key", nullable = false),
                text("value", nullable = false),
            ),
        ),
        TableSpec(
            name = "battery_reading",
            primaryKey = listOf("device_address", "recorded_at_ms"),
            columns = listOf(
                text("device_address", nullable = false),
                int("recorded_at_ms", nullable = false),
                int("percent"),
                int("charging"),
            ),
        ),
        TableSpec(
            name = "protocol_state",
            primaryKey = listOf("device_address"),
            columns = listOf(
                text("device_address", nullable = false),
                int("sap_ready"),
                text("setup_stage"),
                text("software_version"),
                int("health_capability_ready"),
                int("refreshing"),
                text("status"),
                int("last_sync_ms"),
                int("last_refresh_ms"),
                int("updated_at_ms"),
                int("current_watch_face_id"),
                int("current_watch_face_sampler"),
            ),
        ),
        TableSpec(
            name = "health_snapshot",
            primaryKey = listOf("device_address"),
            columns = listOf(
                text("device_address", nullable = false),
                int("steps"),
                int("walk_steps"),
                int("run_steps"),
                int("step_goal"),
                real("distance_meters"),
                real("active_calories"),
                int("active_minutes"),
                real("floors"),
                int("heart_rate"),
                int("heart_rate_min"),
                int("heart_rate_max"),
                int("heart_rate_at"),
                int("stress"),
                int("stress_min"),
                int("stress_max"),
                int("stress_at"),
                int("spo2"),
                int("spo2_at"),
                int("sleep_minutes"),
                int("sleep_score"),
                int("sleep_end_at"),
                int("session_ready"),
                text("step_source_address"),
                int("steps_partial"),
                int("step_day"),
                int("health_protocol_version"),
                text("last_data_types"),
                int("last_transport_ms"),
                int("last_sync_ms"),
                int("last_successful_sync_ms"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "step_record",
            primaryKey = listOf("device_address", "recorded_at_ms"),
            columns = listOf(
                text("device_address", nullable = false),
                int("recorded_at_ms", nullable = false),
                int("count"),
                int("walk"),
                int("run"),
                real("distance_meters"),
                real("calories"),
                int("duration_ms"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "step_history",
            primaryKey = listOf("device_address", "epoch_day", "position"),
            columns = listOf(
                text("device_address", nullable = false),
                int("epoch_day", nullable = false),
                int("position", nullable = false),
                int("steps"),
            ),
        ),
        TableSpec(
            name = "heart_rate_sample",
            primaryKey = listOf("device_address", "recorded_at_ms"),
            columns = listOf(
                text("device_address", nullable = false),
                int("recorded_at_ms", nullable = false),
                int("bpm"),
                int("min_bpm"),
                int("max_bpm"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "stress_sample",
            primaryKey = listOf("device_address", "recorded_at_ms"),
            columns = listOf(
                text("device_address", nullable = false),
                int("recorded_at_ms", nullable = false),
                int("value"),
                int("min_value"),
                int("max_value"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "spo2_sample",
            primaryKey = listOf("device_address", "recorded_at_ms"),
            columns = listOf(
                text("device_address", nullable = false),
                int("recorded_at_ms", nullable = false),
                int("percent"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "sleep_episode",
            primaryKey = listOf("device_address", "id"),
            columns = listOf(
                text("device_address", nullable = false),
                text("id", nullable = false),
                int("start_ms"),
                int("end_ms"),
                int("sleep_score"),
                real("sleep_efficiency"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "sleep_stage",
            primaryKey = listOf("device_address", "sleep_id", "start_ms", "end_ms"),
            columns = listOf(
                text("device_address", nullable = false),
                text("sleep_id", nullable = false),
                int("start_ms", nullable = false),
                int("end_ms", nullable = false),
                int("kind"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "sleep_combined",
            primaryKey = listOf("device_address", "data_uuid"),
            columns = listOf(
                text("device_address", nullable = false),
                text("data_uuid", nullable = false),
                int("start_ms"),
                int("end_ms"),
                int("quality"),
                real("efficiency"),
                int("has_sleep_data"),
                int("original_bed_time"),
                int("original_wake_up_time"),
                real("original_efficiency"),
                int("sleep_score"),
                int("sleep_duration_min"),
                int("sleep_cycle"),
                real("movement_awakening"),
                real("physical_recovery"),
                real("mental_recovery"),
                int("factor_01"),
                int("factor_02"),
                int("factor_03"),
                int("factor_04"),
                int("factor_05"),
                int("factor_06"),
                int("factor_07"),
                int("factor_08"),
                int("factor_09"),
                int("factor_10"),
                int("data_version"),
                int("total_rem_duration_min"),
                int("time_offset_ms"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "sleep_snoring",
            primaryKey = listOf("device_address", "data_uuid", "start_ms", "end_ms"),
            columns = listOf(
                text("device_address", nullable = false),
                text("data_uuid", nullable = false),
                int("start_ms", nullable = false),
                int("end_ms", nullable = false),
                int("duration_sec"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "sleep_goal",
            primaryKey = listOf("device_address", "data_uuid"),
            columns = listOf(
                text("device_address", nullable = false),
                text("data_uuid", nullable = false),
                int("set_time"),
                int("bed_time"),
                int("wake_up_time"),
                int("sleep_time"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "water_intake",
            primaryKey = listOf("device_address", "id"),
            columns = listOf(
                text("device_address", nullable = false),
                text("id", nullable = false),
                int("start_ms"),
                int("update_at_ms"),
                int("time_offset_seconds"),
                real("amount_ml"),
                real("unit_amount_ml"),
                int("updated_at_ms"),
            ),
        ),
        TableSpec(
            name = "protocol_frame",
            primaryKey = listOf("frame_id"),
            columns = listOf(
                int("frame_id", nullable = false),
                text("device_address"),
                int("recorded_at_ms", nullable = false),
                text("direction", nullable = false),
                int("service_id"),
                text("summary"),
                text("hex", nullable = false),
            ),
        ),
    )

    private val tablesByName: Map<String, TableSpec> = tables.associateBy { it.name }

    fun table(name: String): TableSpec? = tablesByName[name]

    val createStatements: List<String> = tables.map { it.createSql }

    /** Ordered migrations. Version 1 is the first-release baseline schema. */
    val migrations: List<SchemaMigration> = listOf(
        SchemaMigration(fromVersion = 0, toVersion = 1, statements = createStatements),
    )

    fun migrationPath(fromVersion: Int, toVersion: Int = VERSION): List<SchemaMigration> {
        require(fromVersion >= 0) { "Invalid database schema version $fromVersion" }
        require(fromVersion <= toVersion) {
            "Database downgrade from version $fromVersion to $toVersion is not supported"
        }
        if (fromVersion == toVersion) return emptyList()
        val path = ArrayList<SchemaMigration>()
        var current = fromVersion
        while (current < toVersion) {
            val next = migrations.firstOrNull { it.fromVersion == current }
                ?: throw IllegalStateException("Missing database migration from version $current")
            require(next.toVersion > next.fromVersion) {
                "Migration $current -> ${next.toVersion} must advance the schema version"
            }
            path += next
            current = next.toVersion
        }
        return path
    }

    private fun text(name: String, nullable: Boolean = true) =
        ColumnSpec(name, ColumnType.TEXT, nullable)

    private fun int(name: String, nullable: Boolean = true) =
        ColumnSpec(name, ColumnType.INTEGER, nullable)

    private fun real(name: String, nullable: Boolean = true) =
        ColumnSpec(name, ColumnType.REAL, nullable)
}
