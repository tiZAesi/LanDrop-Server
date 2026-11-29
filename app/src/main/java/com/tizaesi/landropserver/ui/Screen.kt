package com.tizaesi.landropserver.ui

import android.view.View
import androidx.appcompat.app.AppCompatActivity

/** 底栏的一个页面。页面自己构建视图，容器只负责切换。 */
abstract class Screen(val activity: AppCompatActivity) {
    abstract fun create(): View
    /** 每次切到该页或 Activity 回到前台时调用。 */
    open fun refresh() {}
    open fun onDestroy() {}
}
