package com.soorajux.migrainelog

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.soorajux.migrainelog.data.LogDatabase
import com.soorajux.migrainelog.data.Settings
import com.soorajux.migrainelog.ui.App
import com.soorajux.migrainelog.ui.LogViewModel

/** The app's front door. Everything you see is drawn by App() in ui/App.kt. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val factory = viewModelFactory {
            initializer { LogViewModel(LogDatabase.get(applicationContext).dao(), Settings(applicationContext)) }
        }
        setContent { App(viewModel(factory = factory)) }
    }
}
