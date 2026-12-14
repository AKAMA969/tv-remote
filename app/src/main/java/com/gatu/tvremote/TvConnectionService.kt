package com.gatu.tvremote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.gatu.tvremote.data.atv.AtvCertificateStore
import com.gatu.tvremote.data.atv.AtvRemoteClient
import com.gatu.tvremote.data.atv.AtvKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class TvConnectionService : Service() {

    inner class LocalBinder : Binder() {
        fun getService() = this@TvConnectionService
    }

    private val binder = LocalBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val disconnectEvents = Channel<Unit>(Channel.CONFLATED)

    private val _connection = MutableStateFlow(ConnectionState.Unknown)
    val connection = _connection.asStateFlow()

    private val _powered = MutableStateFlow(false)
    val powered = _powered.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    private var client: AtvRemoteClient? = null
    private var connectJob: Job? = null
    private var host: String = ""

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                disconnect()
                return START_NOT_STICKY
            }
            ACTION_CONNECT -> {
                startForeground(NOTIFICATION_ID, notification())
                val requestedHost = intent.getStringExtra(EXTRA_HOST).orEmpty()
                if (requestedHost.isNotBlank()) connectTo(requestedHost)
            }
        }
        return START_STICKY
    }

    fun connectTo(target: String) {
        if (target.isBlank()) return
        if (host == target && connectJob?.isActive == true) return

        host = target
        connectJob?.cancel()
        client?.close()
        while (disconnectEvents.tryReceive().isSuccess) { }

        val identity = AtvCertificateStore.identity(applicationContext)
        client = AtvRemoteClient(
            host = target,
            identity = identity,
            onPowerState = { _powered.value = it },
            onDisconnect = { reason ->
                _connection.value = ConnectionState.Error
                _message.value = reason
                disconnectEvents.trySend(Unit)
            }
        )

        connectJob = scope.launch {
            var retryDelay = 1_000L

            while (isActive) {
                val activeClient = client ?: break
                _connection.value = ConnectionState.Connecting

                activeClient.connect().fold(
                    onSuccess = {
                        _connection.value = ConnectionState.Connected
                        _powered.value = activeClient.isOn
                        _message.value = null
                        retryDelay = 1_000L
                    },
                    onFailure = {
                        _connection.value = ConnectionState.Error
                        _message.value = it.message ?: "Cannot reach the TV"
                    }
                )

                if (activeClient.isConnected) {
                    disconnectEvents.receive()
                }

                if (isActive) {
                    delay(retryDelay)
                    retryDelay = (retryDelay * 2).coerceAtMost(30_000L)
                }
            }
        }
    }

    fun sendKey(keyCode: Int) {
        client?.takeIf { it.isConnected }?.sendKey(keyCode)
    }

    fun launchApp(link: String) {
        client?.takeIf { it.isConnected }?.launchAppLink(link)
    }

    fun setPower(on: Boolean) {
        val activeClient = client ?: return
        if (!activeClient.isConnected || activeClient.isOn == on) return
        activeClient.sendKey(AtvKey.POWER)
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        client?.close()
        client = null
        host = ""
        _connection.value = ConnectionState.Unknown
        _message.value = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TV connection",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun notification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("TCL TV Remote")
            .setContentText("Maintaining your TV connection")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    override fun onDestroy() {
        connectJob?.cancel()
        client?.close()
        client = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_CONNECT = "com.gatu.tvremote.CONNECT"
        const val ACTION_DISCONNECT = "com.gatu.tvremote.DISCONNECT"
        const val EXTRA_HOST = "tv_host"
        private const val CHANNEL_ID = "tv_connection"
        private const val NOTIFICATION_ID = 6466
    }
}
