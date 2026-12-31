package com.openfit3.band

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import android.service.notification.ZenPolicy
import android.util.Log

/**
 * Controls the Android system Bedtime mode profile for watch sleep-mode sync.
 *
 * On Android 14 the Digital Wellbeing Bedtime automatic zen rule can be toggled directly with
 * notification policy access. Starting with Android 15 the framework only exposes/mutates rules
 * owned by the calling package, so as a fallback we maintain our own [AutomaticZenRule] using
 * the same Zen policy and [ZenDeviceEffects] (grayscale, dim wallpaper) that Bedtime mode uses.
 */
object PhoneBedtime {
    private const val TAG = "OpenFitNotify"
    private const val OWN_RULE_NAME = "Bedtime (OpenFit3)"
    private val OWN_RULE_CONDITION: Uri = Uri.parse("condition://com.openfit3/bedtime")

    private data class BedtimeRule(val id: String, val conditionId: Uri)

    fun isEnabled(context: Context): Boolean {
        ShizukuBedtime.isBedtimeEnabled()?.let { return it }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        findOwnRule(manager)?.let { rule ->
            if (isRuleActive(manager, rule.id)) return true
        }
        findExternalBedtimeRule(manager)?.let { rule ->
            if (isRuleActive(manager, rule.id)) return true
        }
        return false
    }

    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        // Prefer the real Digital Wellbeing Bedtime mode through Shizuku when available.
        if (ShizukuBedtime.trySetEnabled(context, enabled)) {
            Log.i(TAG, "Bedtime enabled=$enabled via Shizuku Digital Wellbeing app function")
            findOwnRule(manager)?.let { own ->
                if (isRuleActive(manager, own.id)) setRuleState(manager, own, false)
            }
            return true
        }
        if (!manager.isNotificationPolicyAccessGranted) {
            Log.w(TAG, "cannot set Bedtime enabled=$enabled: notification policy access not granted")
            return false
        }

        // First try toggling Digital Wellbeing's Bedtime rule directly (works where visible).
        val external = findExternalBedtimeRule(manager)
        val own = findOwnRule(manager)
        if (external != null && setRuleState(manager, external, enabled)) {
            if (own != null && isRuleActive(manager, own.id)) {
                setRuleState(manager, own, false)
            }
            Log.i(TAG, "Bedtime enabled=$enabled via Digital Wellbeing rule=${external.id}")
            return true
        }

        // On Android 15+ rules owned by other apps are hidden/ignored, so use an app-owned
        // Bedtime rule configured with the same system zen policy and device effects.
        val target = own ?: createOwnRule(context, manager)
        if (target == null) {
            Log.w(TAG, "cannot set Bedtime enabled=$enabled: unable to create OpenFit3 rule")
            return false
        }
        val applied = setRuleState(manager, target, enabled)
        Log.i(TAG, "Bedtime enabled=$enabled via OpenFit3 rule=${target.id} applied=$applied")
        return applied
    }

    private fun setRuleState(manager: NotificationManager, rule: BedtimeRule, enabled: Boolean): Boolean {
        val desiredState = if (enabled) Condition.STATE_TRUE else Condition.STATE_FALSE
        val condition = Condition(
            rule.conditionId,
            "",
            "",
            "",
            -1,
            desiredState,
            Condition.SOURCE_USER_ACTION,
        )
        return runCatching {
            manager.setAutomaticZenRuleState(rule.id, condition)
            val activeState = manager.getAutomaticZenRuleState(rule.id)
            val applied = activeState == desiredState || activeState == Condition.STATE_UNKNOWN
            Log.i(
                TAG,
                "Bedtime rule state requested enabled=$enabled state=$activeState applied=$applied rule=${rule.id}",
            )
            applied
        }.getOrElse { error ->
            Log.w(TAG, "failed to set Bedtime rule=${rule.id} enabled=$enabled", error)
            false
        }
    }

    private fun isRuleActive(manager: NotificationManager, ruleId: String): Boolean =
        runCatching {
            manager.getAutomaticZenRuleState(ruleId) == Condition.STATE_TRUE
        }.getOrElse { error ->
            Log.d(TAG, "unable to read Bedtime rule=$ruleId state: ${error.message}")
            false
        }

    private fun findOwnRule(manager: NotificationManager): BedtimeRule? {
        val rules = runCatching { manager.automaticZenRules }.getOrNull() ?: return null
        val entry = rules.entries.firstOrNull { (_, rule) ->
            rule.conditionId == OWN_RULE_CONDITION || rule.name == OWN_RULE_NAME
        } ?: return null
        return BedtimeRule(entry.key, entry.value.conditionId ?: OWN_RULE_CONDITION)
    }

    private fun findExternalBedtimeRule(manager: NotificationManager): BedtimeRule? {
        val rules = runCatching { manager.automaticZenRules }.getOrNull() ?: return null
        val candidates = rules.entries.filter { (_, rule) ->
            rule.conditionId != OWN_RULE_CONDITION && rule.name != OWN_RULE_NAME
        }
        val byType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            candidates.firstOrNull { (_, rule) ->
                rule.type == AutomaticZenRule.TYPE_BEDTIME
            }
        } else {
            null
        }
        val entry = byType ?: candidates.firstOrNull { (_, rule) ->
            rule.name.contains("bedtime", ignoreCase = true)
        } ?: return null
        val conditionId = entry.value.conditionId ?: return null
        return BedtimeRule(entry.key, conditionId)
    }

    private fun createOwnRule(context: Context, manager: NotificationManager): BedtimeRule? {
        // AutomaticZenRule.Builder and ZenDeviceEffects are API 35+; on API 34 the direct
        // Digital Wellbeing rule path above is used instead.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
        val builder = AutomaticZenRule.Builder(OWN_RULE_NAME, OWN_RULE_CONDITION)
            .setEnabled(true)
            .setManualInvocationAllowed(true)
            .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            .setZenPolicy(bedtimePolicy())
            .setType(AutomaticZenRule.TYPE_OTHER)
            .setDeviceEffects(
                ZenDeviceEffects.Builder()
                    .setShouldDisplayGrayscale(true)
                    .setShouldDimWallpaper(true)
                    .build()
            )
        context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.component
            ?.let { builder.setConfigurationActivity(it) }
        return runCatching {
            val id = manager.addAutomaticZenRule(builder.build()) ?: return null
            BedtimeRule(id, OWN_RULE_CONDITION)
        }.getOrElse { error ->
            Log.w(TAG, "failed to create OpenFit3 Bedtime rule", error)
            null
        }
    }

    private fun bedtimePolicy(): ZenPolicy =
        ZenPolicy.Builder()
            .allowAlarms(true)
            .allowCalls(ZenPolicy.PEOPLE_TYPE_STARRED)
            .allowRepeatCallers(true)
            .allowMedia(true)
            .allowConversations(ZenPolicy.CONVERSATION_SENDERS_NONE)
            .allowMessages(ZenPolicy.PEOPLE_TYPE_NONE)
            .allowReminders(false)
            .allowEvents(false)
            .allowSystem(false)
            .allowPriorityChannels(true)
            .build()
}
