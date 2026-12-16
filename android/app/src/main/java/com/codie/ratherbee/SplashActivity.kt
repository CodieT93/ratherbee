package com.codie.ratherbee

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import com.codie.ratherbee.databinding.ActivitySplashBinding
import com.codie.ratherbee.updater.UpdateChecker

class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding
    private val handler = Handler(Looper.getMainLooper())
    private var proceeded = false
    private var startTimeMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        startTimeMs = System.currentTimeMillis()
        UpdateChecker.checkBeforeLaunch(
            activity = this,
            onStatus = { msg ->
                if (!isFinishing && !isDestroyed) {
                    binding.splashStatus.text = msg
                }
            },
            onProceed = { launchMainWithMinDelay() }
        )
    }

    private fun launchMainWithMinDelay() {
        val elapsed = System.currentTimeMillis() - startTimeMs
        val remaining = (450L - elapsed).coerceAtLeast(0L)
        handler.postDelayed({
            if (proceeded || isFinishing || isDestroyed) return@postDelayed
            proceeded = true
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }, remaining)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
