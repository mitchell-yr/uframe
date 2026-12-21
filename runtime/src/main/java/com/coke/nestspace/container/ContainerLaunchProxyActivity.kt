package com.coke.nestspace.container

import android.app.Activity
import android.os.Bundle
import com.coke.nestspace.AppGraph
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ContainerLaunchProxyActivity : Activity() {
    private val scope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val target = intent.getStringExtra(EXTRA_PACKAGE)
        val instance = intent.getStringExtra(EXTRA_INSTANCE)
        if (target.isNullOrBlank() || instance.isNullOrBlank()) {
            finish()
            return
        }
        val space = intent.getStringExtra(EXTRA_SPACE_ID) ?: "virtual-1"
        scope.launch {
            try {
                AppGraph.engine(applicationContext).launch(space, target, instance)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("UFrameLite", "Notification launch failed", failure)
            } finally {
                if (!isFinishing && !isDestroyed) finish()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SPACE_ID = "space_id"
        const val EXTRA_PACKAGE = "package"
        const val EXTRA_INSTANCE = "instance"
    }
}
