package com.openfit3.band

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import moe.shizuku.server.IShizukuService
import org.json.JSONArray
import org.json.JSONObject
import rikka.shizuku.Shizuku

/**
 * Optional Shizuku integration for toggling Digital Wellbeing's real Bedtime mode.
 *
 * Digital Wellbeing exposes Bedtime mode only through a privileged AppFunction, so regular
 * apps cannot call it. With Shizuku running as shell (UID 2000) the privileged `cmd
 * app_function` bridge can invoke it. When Shizuku is unavailable, permission is denied, or
 * the user declines the explanation prompt, [PhoneBedtime] uses its app-owned Bedtime rule.
 */
object ShizukuBedtime {
    private const val TAG = "OpenFitNotify"
    private const val REQUEST_CODE = 4217
    private const val PREFS_NAME = "openfit3_bedtime"
    private const val KEY_PERMISSION_DENIED = "shizuku_permission_denied"
    private const val WELLBEING_PACKAGE = "com.google.android.apps.wellbeing"
    private const val SET_FUNCTION =
        "com.google.android.apps.wellbeing.appfunctions.BaseWellbeingAppFunctionService#setDeviceStateItem"
    private const val GET_FUNCTION =
        "com.google.android.apps.wellbeing.appfunctions.BaseWellbeingAppFunctionService#getWellbeingDeviceState"
    private const val BEDTIME_KEY = "bedtimeModeState"
    private const val CMD = "/system/bin/cmd"

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var promptPresenter: (() -> Unit)? = null
    private var promptPending = false
    private var pendingEnabled: Boolean? = null
    private var permissionRequested = false

    init {
        runCatching {
            Shizuku.addRequestPermissionResultListener(
                Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
                    if (requestCode == REQUEST_CODE) {
                        val pending = synchronized(lock) {
                            permissionRequested = false
                            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                                pendingEnabled.also { pendingEnabled = null }
                            } else {
                                pendingEnabled = null
                                null
                            }
                        }
                        if (grantResult != PackageManager.PERMISSION_GRANTED) {
                            appContext?.let { markPermissionDenied(it) }
                            Log.i(TAG, "Shizuku permission denied; keeping OpenFit3 Bedtime fallback")
                        }
                        if (pending != null) {
                            val context = appContext
                            Thread(
                                {
                                    if (context != null) {
                                        PhoneBedtime.setEnabled(context, pending)
                                    } else {
                                        setBedtimeViaShizuku(pending)
                                    }
                                },
                                "OpenFit3-ShizukuBedtime",
                            ).start()
                        }
                    }
                },
            )
        }.onFailure { error ->
            Log.d(TAG, "Shizuku permission listener unavailable: ${error.message}")
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun isAvailable(): Boolean =
        runCatching { Shizuku.pingBinder() && Shizuku.getBinder() != null }.getOrDefault(false)

    fun hasPermission(): Boolean =
        runCatching {
            isAvailable() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    /** Must be called from an Activity so the explanation dialog can be presented. */
    fun setPromptPresenter(presenter: (() -> Unit)?) {
        promptPresenter = presenter
        if (presenter != null) presentPromptIfNeeded()
    }

    /** Called after the user confirms our explanation dialog; opens Shizuku's permission UI. */
    fun confirmPermissionRequest(context: Context) {
        init(context)
        val shouldRequest = synchronized(lock) {
            if (permissionRequested) {
                false
            } else {
                permissionRequested = true
                promptPending = false
                true
            }
        }
        if (!shouldRequest) return
        runCatching {
            Shizuku.requestPermission(REQUEST_CODE)
            Log.i(TAG, "requested Shizuku permission for Bedtime sync")
        }.onFailure { error ->
            synchronized(lock) {
                permissionRequested = false
                pendingEnabled = null
            }
            Log.w(TAG, "unable to request Shizuku permission: ${error.message}")
        }
    }

    /** Called when the user declines our explanation dialog. */
    fun denyPermission(context: Context) {
        init(context)
        markPermissionDenied(context)
        synchronized(lock) {
            promptPending = false
            pendingEnabled = null
        }
        Log.i(TAG, "Shizuku Bedtime permission declined by user; using OpenFit3 Bedtime fallback")
    }

    /**
     * Returns true when Shizuku applied the real Digital Wellbeing Bedtime state.
     * Otherwise queues the explanation prompt (if allowed) and returns false so the caller
     * immediately applies the app-owned fallback.
     */
    fun trySetEnabled(context: Context, enabled: Boolean): Boolean {
        init(context)
        if (!isAvailable()) return false
        if (!hasPermission()) {
            if (!isPermissionDenied(context)) {
                synchronized(lock) {
                    pendingEnabled = enabled
                    if (!permissionRequested) promptPending = true
                }
                presentPromptIfNeeded()
            }
            return false
        }
        return setBedtimeViaShizuku(enabled)
    }

    /** Returns the real Digital Wellbeing Bedtime state, or null when unavailable. */
    fun isBedtimeEnabled(): Boolean? {
        if (!hasPermission()) return null
        val result = runAppFunction(
            function = GET_FUNCTION,
            parameters = JSONObject().put("getWellbeingDeviceStateParams", JSONObject()).toString(),
        ) ?: return null
        return parseBedtimeState(result.stdout)
    }

    private fun presentPromptIfNeeded() {
        val shouldPresent = synchronized(lock) {
            if (!promptPending || permissionRequested) {
                false
            } else {
                promptPending = false
                true
            }
        }
        if (!shouldPresent) return
        val presenter = promptPresenter
        if (presenter != null) {
            mainHandler.post { presenter() }
        } else {
            synchronized(lock) {
                if (!permissionRequested) promptPending = true
            }
        }
    }

    private fun isPermissionDenied(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PERMISSION_DENIED, false)

    private fun markPermissionDenied(context: Context) {
        prefs(context).edit().putBoolean(KEY_PERMISSION_DENIED, true).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun setBedtimeViaShizuku(enabled: Boolean): Boolean {
        if (!hasPermission()) return false
        val parameters = JSONObject()
            .put(
                "setDeviceStateItemParams",
                JSONObject()
                    .put("key", BEDTIME_KEY)
                    .put("value", enabled.toString()),
            )
            .toString()
        val result = runAppFunction(SET_FUNCTION, parameters) ?: return false
        val applied = result.exitCode == 0 && parseSetSuccess(result.stdout)
        Log.i(
            TAG,
            "Shizuku Bedtime set enabled=$enabled exit=${result.exitCode} applied=$applied " +
                "out=${result.stdout.take(300)} err=${result.stderr.take(200)}",
        )
        return applied
    }

    private fun parseSetSuccess(stdout: String): Boolean = runCatching {
        val root = JSONObject(stdout)
        val response = root.optJSONArray("androidAppfunctionsReturnValue")?.optJSONObject(0)
            ?: return false
        when (val success = response.opt("isSuccessful")) {
            is Boolean -> success
            is JSONArray -> success.optBoolean(0, false)
            else -> false
        }
    }.getOrDefault(false)

    private fun parseBedtimeState(stdout: String): Boolean? = runCatching {
        val root = JSONObject(stdout)
        val screens = root.optJSONArray("androidAppfunctionsReturnValue")
            ?.optJSONObject(0)
            ?.optJSONArray("perScreenDeviceStates")
            ?: return null
        for (i in 0 until screens.length()) {
            val items = screens.optJSONObject(i)?.optJSONArray("deviceStateItems") ?: continue
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                val key = item.optJSONArray("key")?.optString(0)
                if (key != BEDTIME_KEY) continue
                val raw = item.optJSONArray("jsonValue")?.optString(0)?.trim('"')
                return when (raw) {
                    "ON" -> true
                    "OFF" -> false
                    else -> null
                }
            }
        }
        null
    }.getOrNull()

    private data class CommandResult(val exitCode: Int, val stdout: String, val stderr: String)

    private fun runAppFunction(function: String, parameters: String): CommandResult? =
        runCatching {
            val service = IShizukuService.Stub.asInterface(Shizuku.getBinder())
                ?: return null
            val remote = service.newProcess(
                arrayOf(
                    CMD,
                    "app_function",
                    "execute-app-function",
                    "--package",
                    WELLBEING_PACKAGE,
                    "--function",
                    function,
                    "--parameters",
                    parameters,
                ),
                null,
                null,
            ) ?: return null
            val stdout = ParcelFileDescriptor.AutoCloseInputStream(remote.inputStream)
                .bufferedReader()
                .use { it.readText() }
            val stderr = ParcelFileDescriptor.AutoCloseInputStream(remote.errorStream)
                .bufferedReader()
                .use { it.readText() }
            val exit = remote.waitFor()
            CommandResult(exit, stdout, stderr)
        }.getOrElse { error ->
            Log.w(TAG, "Shizuku app function command failed: ${error.message}")
            null
        }
}
