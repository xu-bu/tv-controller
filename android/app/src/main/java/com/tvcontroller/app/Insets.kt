package com.tvcontroller.app

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

// targetSdk 35+ 强制全面屏：给根布局留出状态栏/导航栏/挖孔，再加上基础内边距。
fun View.padForSystemBars(basePx: Int) {
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        v.updatePadding(basePx + bars.left, basePx + bars.top, basePx + bars.right, basePx + bars.bottom)
        WindowInsetsCompat.CONSUMED
    }
    ViewCompat.requestApplyInsets(this)
}
