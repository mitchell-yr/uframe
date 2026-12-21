package com.coke.nestspace.container

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

internal class LocalServices(private val create: (ServiceInfo) -> Service) {
    private class Channel(val intent: Intent, val binder: IBinder?) {
        var clients = 0
        var rebind = false
    }

    private class Record(val service: Service) {
        var started = false
        @Volatile var lastStartId = 0
        val channels = mutableMapOf<Intent.FilterComparison, Channel>()
    }

    private class Request(val client: ServiceConnection) {
        @Volatile var canceled = false
        var release: (() -> Unit)? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val records = ConcurrentHashMap<String, Record>()
    private val requests = mutableListOf<Request>()
    @Volatile private var closed = false

    private fun obtain(info: ServiceInfo): Record? {
        if (closed) return null
        return records.getOrPut(info.name) { Record(create(info).also { it.onCreate() }) }
    }

    fun start(info: ServiceInfo, intent: Intent) {
        val copy = Intent(intent)
        main.post { startNow(info, copy) }
    }

    fun startNow(info: ServiceInfo, intent: Intent): Boolean {
        try {
            val record = obtain(info) ?: return false
            record.service.onStartCommand(intent, 0, ++record.lastStartId)
            record.started = true
            return true
        } catch (failure: Throwable) {
            report("Service start failed: ${info.name}", failure)
            records[info.name]?.let { destroyIfIdle(info.name, it) }
            return false
        }
    }

    fun stop(name: String) {
        main.post { stopNow(name) }
    }

    fun stopSelf(name: String, owner: Service, startId: Int): Boolean {
        fun current(): Boolean {
            val record = records[name] ?: return false
            return owner === record.service && (startId < 0 || startId == record.lastStartId)
        }
        if (closed || (startId >= 0 && !current())) return false
        return main.post { if (current()) stopNow(name) }
    }

    fun stopNow(name: String): Boolean {
        val record = records[name] ?: return false
        record.started = false
        destroyIfIdle(name, record)
        return true
    }

    fun dispatchConfigurationChanged(configuration: android.content.res.Configuration) {
        val dispatch = Runnable {
            records.values.forEach { record ->
                runCatching {
                    record.service.onConfigurationChanged(configuration)
                }.onFailure {
                    report("Service configuration change failed: ${record.service.javaClass.name}", it)
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) dispatch.run() else main.post(dispatch)
    }

    fun bind(info: ServiceInfo, intent: Intent, client: ServiceConnection): Boolean {
        val copy = Intent(intent)
        val request = Request(client)
        synchronized(requests) {
            if (closed) return false
            requests.add(request)
        }
        main.post {
            if (request.canceled || closed) return@post
            val component = ComponentName(info.packageName, info.name)
            val channel = connect(info, copy)
            if (channel != null) request.release = { disconnect(info.name, copy) }
            main.post deliver@{
                if (request.canceled || closed) return@deliver
                try {
                    when {
                        channel == null -> {
                            if (Build.VERSION.SDK_INT >= 26) client.onBindingDied(component)
                            else client.onServiceDisconnected(component)
                        }
                        channel.binder != null -> client.onServiceConnected(component, channel.binder)
                        Build.VERSION.SDK_INT >= 28 -> client.onNullBinding(component)
                    }
                } catch (failure: Throwable) {
                    report("Service connection callback failed: ${info.name}", failure)
                }
            }
        }
        return true
    }

    fun unbind(client: ServiceConnection): Boolean {
        val removed = synchronized(requests) {
            val matches = requests.filter { it.client === client }
            matches.forEach { it.canceled = true }
            requests.removeAll(matches.toSet())
            matches
        }
        if (removed.isEmpty()) return false
        main.post { removed.forEach { it.release?.invoke() } }
        return true
    }

    fun bindDirect(info: ServiceInfo, intent: Intent): IBinder? = connect(info, intent)?.binder

    private fun connect(info: ServiceInfo, intent: Intent): Channel? {
        try {
            val record = obtain(info) ?: return null
            val key = Intent.FilterComparison(intent)
            val channel = record.channels.getOrPut(key) {
                Channel(intent, record.service.onBind(Intent(intent)))
            }
            if (channel.clients == 0 && channel.rebind) {
                record.service.onRebind(Intent(intent))
                channel.rebind = false
            }
            channel.clients++
            return channel
        } catch (failure: Throwable) {
            report("Service binding failed: ${info.name}", failure)
            records[info.name]?.let { destroyIfIdle(info.name, it) }
            return null
        }
    }

    fun disconnect(name: String, intent: Intent): Boolean {
        val record = records[name] ?: return false
        val channel = record.channels[Intent.FilterComparison(intent)] ?: return false
        if (channel.clients == 0) return false
        if (--channel.clients == 0) {
            channel.rebind = onUnbind(record, channel)
            destroyIfIdle(name, record)
        }
        return true
    }

    private fun onUnbind(record: Record, channel: Channel): Boolean = try {
        record.service.onUnbind(Intent(channel.intent))
    } catch (failure: Throwable) {
        report("onUnbind failed: ${record.service.javaClass.name}", failure)
        false
    }

    private fun destroyIfIdle(name: String, record: Record) {
        if (record.started || record.channels.values.any { it.clients > 0 }) return
        if (records[name] !== record) return
        records.remove(name)
        try {
            record.service.onDestroy()
        } catch (failure: Throwable) {
            report("onDestroy failed: $name", failure)
        }
    }

    fun close() {
        synchronized(requests) {
            closed = true
            requests.forEach { it.canceled = true }
            requests.clear()
        }
        if (Looper.myLooper() === main.looper) releaseAll() else main.post { releaseAll() }
    }

    private fun releaseAll() {
        records.values.forEach { record ->
            record.channels.values.filter { it.clients > 0 }.forEach { onUnbind(record, it) }
        }
        records.clear()
    }

    private companion object {
        const val TAG = "UFrameService"

        fun report(message: String, failure: Throwable) {
            if (failure is VirtualMachineError || failure is ThreadDeath) throw failure
            Log.w(TAG, message, failure)
        }
    }
}
