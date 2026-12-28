package com.tvcontroller.app

import android.content.Context
import androidx.annotation.StringRes

/** 主按钮可切换的打开目标，记住上次选择。 */
enum class OpenTarget(@StringRes val label: Int) {
    BILIBILI(R.string.btn_open_bili),
    YOUTUBE(R.string.btn_open_youtube),
    TV(R.string.btn_open_tv);

    companion object {
        private const val PREFS_NAME = "main"
        private const val KEY_TARGET = "open_target"

        fun load(context: Context): OpenTarget {
            val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_TARGET, null)
            return entries.find { it.name == saved } ?: BILIBILI
        }

        fun save(context: Context, target: OpenTarget) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_TARGET, target.name).apply()
        }
    }
}
