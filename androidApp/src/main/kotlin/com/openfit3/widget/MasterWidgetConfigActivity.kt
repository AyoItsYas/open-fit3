package com.openfit3.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.openfit3.R

/** Lets the user pick which health tiles the master widget cycles through. */
class MasterWidgetConfigActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val appWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val selected = MasterWidgetPreferences
            .selectedTypes(this, appWidgetId)
            .toMutableSet()
        val initialCycleMinutes = MasterWidgetPreferences.cycleMinutes(this, appWidgetId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        val wrapContent = ViewGroup.LayoutParams.MATCH_PARENT to
            ViewGroup.LayoutParams.WRAP_CONTENT

        root.addView(
            TextView(this).apply {
                text = getString(R.string.widget_master_config_title)
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(wrapContent.first, wrapContent.second),
        )
        root.addView(
            TextView(this).apply {
                text = getString(R.string.widget_master_config_subtitle)
                textSize = 14f
            },
            LinearLayout.LayoutParams(wrapContent.first, wrapContent.second).apply {
                topMargin = dp(8)
            },
        )

        val saveButton = Button(this).apply {
            text = getString(R.string.widget_master_config_save)
            isEnabled = selected.isNotEmpty()
        }

        HealthWidgetType.entries.forEach { type ->
            val checkBox = CheckBox(this).apply {
                text = type.displayName
                isChecked = type in selected
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selected += type else selected -= type
                    saveButton.isEnabled = selected.isNotEmpty()
                }
            }
            root.addView(
                checkBox,
                LinearLayout.LayoutParams(wrapContent.first, wrapContent.second).apply {
                    topMargin = dp(4)
                },
            )
        }

        root.addView(
            TextView(this).apply {
                text = getString(R.string.widget_master_config_cycle_label)
                textSize = 14f
            },
            LinearLayout.LayoutParams(wrapContent.first, wrapContent.second).apply {
                topMargin = dp(16)
            },
        )
        val cycleInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(String.format("%d", initialCycleMinutes))
            contentDescription = getString(R.string.widget_master_config_cycle_label)
        }
        root.addView(
            cycleInput,
            LinearLayout.LayoutParams(wrapContent.first, wrapContent.second).apply {
                topMargin = dp(4)
            },
        )

        root.addView(
            saveButton,
            LinearLayout.LayoutParams(wrapContent.first, wrapContent.second).apply {
                topMargin = dp(20)
            },
        )
        val cancelButton = Button(this).apply {
            text = getString(R.string.widget_master_config_cancel)
            setOnClickListener { finish() }
        }
        root.addView(
            cancelButton,
            LinearLayout.LayoutParams(wrapContent.first, wrapContent.second).apply {
                topMargin = dp(8)
            },
        )

        saveButton.setOnClickListener {
            val cycleMinutes = cycleInput.text.toString().toIntOrNull()
            if (cycleMinutes == null ||
                cycleMinutes !in MasterWidgetPreferences.MIN_CYCLE_MINUTES..
                MasterWidgetPreferences.MAX_CYCLE_MINUTES
            ) {
                cycleInput.error = getString(R.string.widget_master_config_cycle_error)
                return@setOnClickListener
            }
            MasterWidgetPreferences.saveSelectedTypes(this, appWidgetId, selected)
            MasterWidgetPreferences.saveCycleMinutes(this, appWidgetId, cycleMinutes)
            HealthWidgetUpdater.updateMaster(this, intArrayOf(appWidgetId))
            setResult(
                RESULT_OK,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
            )
            finish()
        }

        setContentView(ScrollView(this).apply { addView(root) })
    }
}
