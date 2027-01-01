// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.blackshadowde.foldo.ui.Stage
import java.io.File

class MainActivity : ComponentActivity() {
    private val state get() = (application as FoldoApp).state
    private var asked = false
    private val notices = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) show(intent)
        setContent { Stage(state, ::allow) { moveTaskToBack(true) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        show(intent)
    }

    /** A notification or the sheet for received files leads to a folder. */
    private fun show(intent: Intent?) {
        val folder = intent?.getStringExtra(FOLDER) ?: return
        if (File(folder).isDirectory && (state.top.page as? Page.Folder)?.path != folder) state.go(Page.Folder(folder))
    }

    override fun onStart() {
        super.onStart()
        state.wake()
        // For the progress of copies while another app is open.
        if (state.allowed && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !asked) {
            asked = true
            notices.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun allow() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: ActivityNotFoundException) {
            // Some makers only have the list of all apps.
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    companion object {
        const val FOLDER = "folder"
    }
}
