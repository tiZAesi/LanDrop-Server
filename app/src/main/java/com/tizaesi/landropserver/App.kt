package com.tizaesi.landropserver

import android.app.Application
import com.google.android.material.color.DynamicColors

class App : Application() {

    companion object {
        /** 进程级 Context：供工具层启动/停止服务使用。 */
        lateinit var context: App
            private set
    }

    override fun onCreate() {
        context = this
        super.onCreate()
        Prefs.init(this)
        Prefs.applyNightMode()
        // 选了固定主题色时不要再用壁纸取色，否则颜色会被 Monet 覆盖
        // 选了固定主题色时不套用壁纸取色（固定色由 MainActivity 的 ThemeOverlay 覆盖）
        if (Accents.isAuto()) {
            DynamicColors.applyToActivitiesIfAvailable(this)
        }
    }
}
