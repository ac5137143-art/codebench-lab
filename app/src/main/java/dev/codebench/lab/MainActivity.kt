package dev.codebench.lab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.codebench.lab.ui.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Log unexpected exceptions instead of crashing the whole UI on background-thread hiccups;
        // the process still terminates for fatal errors (OutOfMemoryError etc.).
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            if (e is OutOfMemoryError || e is StackOverflowError) {
                previous?.uncaughtException(t, e)
            } else {
                android.util.Log.e("CodeBench", "uncaught in ${t.name}", e)
            }
        }
        enableEdgeToEdge()
        setContent { App() }
    }
}
