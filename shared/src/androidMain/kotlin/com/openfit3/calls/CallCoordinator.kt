package com.openfit3.calls

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.openfit3.bluetooth.getFit3Controller
import com.openfit3.notifications.OpenFitNotificationListenerService
import com.openfit3.protocol.codec.CallCodec
import java.util.concurrent.Executors

/**
 * Bridges Android telephony / VoIP call events to Fit3 call service 3 and executes the
 * actions requested from the watch (silence, reject, reject with SMS, answer, call back).
 */
object CallCoordinator {
    private const val TAG = "OpenFitCall"

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "OpenFit3-Calls").apply { isDaemon = true }
    }

    private var appContext: Context? = null
    private var telephonyManager: TelephonyManager? = null
    private var phoneStateListener: PhoneStateListener? = null
    private var listening = false
    private var lastTelephonyState = TelephonyManager.CALL_STATE_IDLE
    private var activeTelephonyCall: ActiveCall? = null
    private var telephonyGeneration = 0
    private var originalRingerMode = -1

    private var activeVoipKey: String? = null
    private var activeVoipName: String = ""
    private var activeVoipNumber: String = ""
    private var activeVoipAnswered = false
    private var activeVoipDeclineIntent: PendingIntent? = null
    private var activeVoipAnswerIntent: PendingIntent? = null

    private data class ActiveCall(
        val phoneNumber: String,
        var contactName: String,
        var answered: Boolean = false,
    )

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Registers the telephony call-state listener if READ_PHONE_STATE is granted. */
    fun ensureTelephonyListener() {
        val context = appContext ?: return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.i(TAG, "READ_PHONE_STATE not granted; telephony call listening disabled")
            return
        }
        if (listening) return
        val manager = context.getSystemService(TelephonyManager::class.java) ?: return
        val listener = object : PhoneStateListener() {
            @Deprecated("Deprecated in Java")
            override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                main.post { handleTelephonyState(state, phoneNumber) }
            }
        }
        try {
            @Suppress("DEPRECATION")
            manager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            telephonyManager = manager
            phoneStateListener = listener
            listening = true
            Log.i(TAG, "telephony call listener registered")
        } catch (error: Exception) {
            Log.w(TAG, "failed to register telephony call listener", error)
        }
    }

    fun stop() {
        val manager = telephonyManager
        val listener = phoneStateListener
        if (manager != null && listener != null) {
            runCatching { manager.listen(listener, PhoneStateListener.LISTEN_NONE) }
        }
        listening = false
        telephonyManager = null
        phoneStateListener = null
        restoreRingerMode()
        activeTelephonyCall = null
        clearVoipCallState()
        lastTelephonyState = TelephonyManager.CALL_STATE_IDLE
    }

    private fun handleTelephonyState(state: Int, number: String?) {
        val context = appContext ?: return
        Log.i(TAG, "onCallStateChanged state=$state number=${number?.takeIf { it.isNotBlank() } ?: "<hidden>"}")
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                val phoneNumber = number?.takeIf { it.isNotBlank() } ?: ""
                val token = ++telephonyGeneration
                val call = ActiveCall(phoneNumber, phoneNumber)
                activeTelephonyCall = call
                worker.execute {
                    val name = resolveContactName(context, phoneNumber)
                    main.post {
                        if (token != telephonyGeneration ||
                            lastTelephonyState != TelephonyManager.CALL_STATE_RINGING
                        ) return@post
                        call.contactName = name
                        val displayName = name.ifBlank {
                            phoneNumber.ifBlank { "Unknown caller" }
                        }
                        getFit3Controller().postIncomingCall(displayName, phoneNumber)
                    }
                }
            }

            TelephonyManager.CALL_STATE_OFFHOOK -> {
                restoreRingerMode()
                val call = activeTelephonyCall
                if (call != null && !call.answered) {
                    call.answered = true
                    getFit3Controller().postCallState(CallCodec.CallState.OFFHOOK)
                }
            }

            TelephonyManager.CALL_STATE_IDLE -> {
                restoreRingerMode()
                val call = activeTelephonyCall
                if (call != null) {
                    telephonyGeneration++
                    val displayName = call.contactName.ifBlank {
                        call.phoneNumber.ifBlank { "Unknown caller" }
                    }
                    getFit3Controller().postCallState(CallCodec.CallState.IDLE)
                    if (!call.answered) {
                        getFit3Controller().postMissedCall(
                            contactName = if (displayName == "Unknown caller") "" else displayName,
                            phoneNumber = call.phoneNumber,
                        )
                    }
                    activeTelephonyCall = null
                }
            }
        }
        lastTelephonyState = state
    }

    fun isVoipCallNotification(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        val context = appContext ?: return false
        val packageName = sbn.packageName ?: return false
        if (packageName == context.packageName) return false
        if (isSystemTelephonyPackage(packageName)) return false
        val extras = notification.extras
        if (notification.category == Notification.CATEGORY_CALL ||
            extras.containsKey("android.callType") ||
            extras.containsKey("android.callIsVideo") ||
            extras.containsKey("android.callPerson")
        ) return true
        if (notification.fullScreenIntent != null && sbn.isOngoing) {
            val text = buildString {
                append(extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty())
                append(' ')
                append(extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty())
            }.lowercase()
            if ("call" in text || "ringing" in text) return true
        }
        return false
    }

    private fun isSystemTelephonyPackage(packageName: String): Boolean =
        packageName == "com.android.server.telecom" ||
            packageName == "com.android.phone" ||
            packageName == "com.android.incallui" ||
            packageName.contains("dialer", ignoreCase = true) ||
            packageName.contains("incallui", ignoreCase = true) ||
            packageName.contains("telecom", ignoreCase = true)

    /** Must be called on the notification listener callback; returns quickly. */
    fun onVoipCallNotificationPosted(sbn: StatusBarNotification) {
        main.post { handleVoipCallPosted(sbn) }
    }

    private fun handleVoipCallPosted(sbn: StatusBarNotification) {
        val context = appContext ?: return
        val key = sbn.key ?: return
        val notification = sbn.notification ?: return
        if (activeVoipKey == key) {
            Log.d(TAG, "voip call notification update ignored key=$key")
            return
        }
        if (activeVoipKey != null) {
            Log.d(TAG, "another voip call already active key=$activeVoipKey; ignoring $key")
            return
        }
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val text = (
            extras.getCharSequence(Notification.EXTRA_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            )?.toString().orEmpty().trim()
        val titleLooksLikeNumber = LOOKS_LIKE_NUMBER.matches(title)
        val phoneNumber = if (titleLooksLikeNumber) {
            title
        } else {
            PHONE_IN_TEXT.find(text)?.value.orEmpty()
        }
        val rawName = if (titleLooksLikeNumber) "" else title
        activeVoipKey = key
        activeVoipNumber = phoneNumber
        activeVoipName = rawName
        activeVoipAnswered = false
        activeVoipDeclineIntent = findCallAction(notification, DECLINE_WORDS)
        activeVoipAnswerIntent = findCallAction(notification, ANSWER_WORDS)
        Log.i(
            TAG,
            "voip incoming call pkg=${sbn.packageName} name=\"$rawName\" number=$phoneNumber " +
                "declineAction=${activeVoipDeclineIntent != null} answerAction=${activeVoipAnswerIntent != null}",
        )
        if (rawName.isNotBlank()) {
            getFit3Controller().postIncomingCall(rawName, phoneNumber)
        } else if (phoneNumber.isNotBlank()) {
            worker.execute {
                val resolved = resolveContactName(context, phoneNumber)
                main.post {
                    if (activeVoipKey == key) {
                        activeVoipName = resolved.ifBlank { phoneNumber }
                        getFit3Controller().postIncomingCall(activeVoipName, activeVoipNumber)
                    }
                }
            }
        } else {
            getFit3Controller().postIncomingCall("Unknown caller", "")
        }
    }

    fun onVoipCallNotificationRemoved(sbn: StatusBarNotification) {
        val key = sbn.key ?: return
        main.post {
            if (activeVoipKey == key) {
                Log.i(TAG, "voip call notification removed key=$key")
                getFit3Controller().postCallState(CallCodec.CallState.IDLE)
                clearVoipCallState()
            }
        }
    }

    private fun clearVoipCallState() {
        activeVoipKey = null
        activeVoipName = ""
        activeVoipNumber = ""
        activeVoipAnswered = false
        activeVoipDeclineIntent = null
        activeVoipAnswerIntent = null
    }

    /** Handles a call action sent by the watch over service 3. */
    fun handleWatchCommand(command: CallCodec.BandCommand) {
        main.post {
            Log.i(TAG, "handleWatchCommand $command")
            when (command) {
                CallCodec.BandCommand.SilenceRinger -> silenceRinger()
                CallCodec.BandCommand.ShowCallLog -> openCallLog()
                CallCodec.BandCommand.RejectCall -> rejectCall(withMessage = null)
                CallCodec.BandCommand.MissedCallSync -> syncMissedCalls()
                CallCodec.BandCommand.ClearMissedCalls -> clearMissedCalls()
                is CallCodec.BandCommand.RejectWithMessage ->
                    rejectCall(withMessage = command.message)
                is CallCodec.BandCommand.RequestCall ->
                    handleRequestCall(command.phoneNumber)
            }
        }
    }

    private fun rejectCall(withMessage: String?) {
        val context = appContext ?: return
        val telephonyActive = activeTelephonyCall != null ||
            lastTelephonyState != TelephonyManager.CALL_STATE_IDLE
        val voipActive = activeVoipKey != null
        if (telephonyActive || !voipActive) {
            endTelecomCall(context)
        }
        if (withMessage != null) {
            val number = activeTelephonyCall?.phoneNumber?.takeIf { it.isNotBlank() }
                ?: activeVoipNumber.takeIf { it.isNotBlank() }
            if (number != null) sendRejectMessage(context, number, withMessage)
            else Log.w(TAG, "reject with message skipped: no phone number for active call")
        }
        if (voipActive) {
            declineVoipCall()
        }
    }

    private fun handleRequestCall(number: String) {
        val context = appContext ?: return
        val trimmed = number.trim()
        val telephonyRinging = lastTelephonyState == TelephonyManager.CALL_STATE_RINGING ||
            activeTelephonyCall != null
        if (telephonyRinging) {
            val activeNumber = activeTelephonyCall?.phoneNumber.orEmpty()
            if (trimmed.isBlank() || activeNumber.isBlank() || trimmed == activeNumber) {
                answerTelecomCall(context)
                return
            }
        }
        if (activeVoipKey != null) {
            if (trimmed.isBlank() || trimmed == activeVoipNumber) {
                if (answerVoipCall() || answerTelecomCall(context)) {
                    activeVoipAnswered = true
                    getFit3Controller().postCallState(CallCodec.CallState.OFFHOOK)
                }
                return
            }
        }
        placeCall(context, trimmed)
    }

    private fun answerTelecomCall(context: Context): Boolean {
        val telecom = context.getSystemService(TelecomManager::class.java)
        val result = runCatching { telecom?.acceptRingingCall(); true }
            .onFailure { Log.w(TAG, "acceptRingingCall failed", it) }
            .getOrDefault(false)
        Log.i(TAG, "acceptRingingCall result=$result")
        return result
    }

    private fun answerVoipCall(): Boolean {
        val intent = activeVoipAnswerIntent ?: return false
        return runCatching {
            intent.send()
            Log.i(TAG, "sent voip answer action")
            true
        }.onFailure { Log.w(TAG, "voip answer action failed", it) }.getOrDefault(false)
    }

    private fun placeCall(context: Context, number: String) {
        if (number.isBlank()) {
            Log.w(TAG, "request call ignored: empty number")
            return
        }
        val canCall = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val intent = Intent(if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL).apply {
            data = Uri.parse("tel:${Uri.encode(number)}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("android.phone.extra.CALL_DIRECTCALL", "OpenFit3")
        }
        runCatching { context.startActivity(intent) }
            .onFailure { Log.w(TAG, "failed to place call to $number", it) }
    }

    private fun endTelecomCall(context: Context) {
        val telecom = context.getSystemService(TelecomManager::class.java)
        val ended = runCatching { telecom?.endCall() == true }
            .onFailure { Log.w(TAG, "endCall failed", it) }
            .getOrDefault(false)
        Log.i(TAG, "endCall result=$ended")
    }

    private fun declineVoipCall() {
        val context = appContext ?: return
        val key = activeVoipKey
        val declineIntent = activeVoipDeclineIntent
        if (context.getSystemService(TelecomManager::class.java)?.let { telecom ->
                runCatching { telecom.endCall() }.getOrDefault(false)
            } != true && declineIntent != null
        ) {
            runCatching { declineIntent.send() }
                .onFailure { Log.w(TAG, "voip decline intent failed", it) }
                .onSuccess { Log.i(TAG, "sent voip decline action") }
        }
        if (key != null) {
            OpenFitNotificationListenerService.dismissPhoneNotification(key)
        }
        clearVoipCallState()
        getFit3Controller().postCallState(CallCodec.CallState.IDLE)
    }

    private fun sendRejectMessage(context: Context, number: String, message: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "reject with message skipped: SEND_SMS not granted")
            return
        }
        runCatching {
            val smsManager = SmsManager.getDefault()
            if (message.length > 160) {
                val parts = smsManager.divideMessage(message)
                smsManager.sendMultipartTextMessage(number, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(number, null, message, null, null)
            }
            Log.i(TAG, "sent reject SMS to $number")
        }.onFailure { Log.w(TAG, "failed to send reject SMS", it) }
    }

    private fun silenceRinger() {
        val context = appContext ?: return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        if (originalRingerMode < 0) originalRingerMode = audio.ringerMode
        if (lastTelephonyState != TelephonyManager.CALL_STATE_RINGING) {
            Log.i(TAG, "silence ringer ignored: not ringing (state=$lastTelephonyState)")
            return
        }
        runCatching {
            audio.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_MUTE, 0)
            audio.ringerMode = AudioManager.RINGER_MODE_SILENT
            Log.i(TAG, "ringtone silenced")
        }.onFailure { Log.w(TAG, "failed to silence ringer", it) }
    }

    private fun restoreRingerMode() {
        val context = appContext
        val mode = originalRingerMode
        originalRingerMode = -1
        if (context == null || mode < 0) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            audio.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_UNMUTE, 0)
            audio.ringerMode = mode
            Log.i(TAG, "ringer mode restored to $mode")
        }.onFailure { Log.w(TAG, "failed to restore ringer mode", it) }
    }

    private fun openCallLog() {
        val context = appContext ?: return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            type = "vnd.android.cursor.dir/calls"
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallback = Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .recoverCatching { context.startActivity(fallback) }
            .onFailure { Log.w(TAG, "failed to open call log", it) }
    }

    private fun clearMissedCalls() {
        val context = appContext ?: return
        val telecom = context.getSystemService(TelecomManager::class.java)
        val cleared = runCatching {
            val method = TelecomManager::class.java.getMethod("cancelMissedCallsNotification")
            method.invoke(telecom) == true
        }.getOrDefault(false)
        Log.i(TAG, "clear missed calls result=$cleared")
    }

    private fun syncMissedCalls() {
        val context = appContext ?: return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "missed call sync skipped: READ_CALL_LOG not granted")
            return
        }
        worker.execute {
            runCatching {
                val projection = arrayOf(
                    CallLog.Calls._ID,
                    CallLog.Calls.NUMBER,
                    CallLog.Calls.CACHED_NAME,
                    CallLog.Calls.DATE,
                    CallLog.Calls.NEW,
                )
                context.contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    projection,
                    "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.NEW} = 1",
                    arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
                    "${CallLog.Calls.DATE} DESC",
                )?.use { cursor ->
                    val idIndex = cursor.getColumnIndexOrThrow(CallLog.Calls._ID)
                    val numberIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
                    val nameIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
                    val dateIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)
                    var count = 0
                    while (cursor.moveToNext() && count < 10) {
                        val id = cursor.getLong(idIndex)
                        val number = cursor.getString(numberIndex).orEmpty()
                        val cachedName = cursor.getString(nameIndex).orEmpty()
                        val date = cursor.getLong(dateIndex)
                        val name = cachedName.ifBlank { resolveContactName(context, number) }
                        main.post {
                            getFit3Controller().postMissedCall(
                                contactName = name,
                                phoneNumber = number,
                            )
                        }
                        count++
                    }
                    Log.i(TAG, "synced $count missed call(s)")
                }
            }.onFailure { Log.w(TAG, "failed to read missed calls", it) }
        }
    }

    private fun resolveContactName(context: Context, number: String): String {
        if (number.isBlank()) return ""
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) return ""
        return runCatching {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(number),
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
    }

    private fun findCallAction(notification: Notification, words: List<String>): PendingIntent? {
        notification.actions?.forEach { action ->
            val title = action.title?.toString()?.lowercase().orEmpty()
            if (words.any { title.contains(it) }) return action.actionIntent
        }
        return null
    }

    private val LOOKS_LIKE_NUMBER = Regex("^[+]?[0-9][0-9\\s\\-()]{3,}$")
    private val PHONE_IN_TEXT = Regex("\\+?[0-9][0-9\\s\\-()]{5,}")
    private val DECLINE_WORDS = listOf("decline", "reject", "dismiss", "end", "hang up", "ignore")
    private val ANSWER_WORDS = listOf("answer", "accept")
}
