// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import android.app.Application
import android.content.res.Configuration
import com.comcinco.callscribe.data.CallStore
import com.comcinco.callscribe.data.SettingsStore
import com.comcinco.callscribe.data.UNHEARD
import com.comcinco.callscribe.models.ModelStore
import com.comcinco.callscribe.update.AppUpdater

class App : Application() {
    val store by lazy { CallStore(this) }
    val settings by lazy { SettingsStore(this) }
    val models by lazy { ModelStore(this) }
    val handover by lazy { HandoverImporter(this) }

    val updater by lazy { AppUpdater(this) }
    val backup by lazy { Backup(this) }

    override fun onCreate() {
        super.onCreate()
        self = this
        UNHEARD = tr(R.string.unheard)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val mark = tr(R.string.unheard)
        if (mark != UNHEARD) {
            UNHEARD = mark
            store.reload()
        }
    }

    companion object {
        lateinit var self: App
            private set
    }
}
