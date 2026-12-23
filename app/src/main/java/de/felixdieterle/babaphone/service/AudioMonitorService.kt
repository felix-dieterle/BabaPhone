package de.felixdieterle.babaphone.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import de.felixdieterle.babaphone.MainActivity
import de.felixdieterle.babaphone.R
import de.felixdieterle.babaphone.network.AudioStreamManager
import de.felixdieterle.babaphone.network.DeviceInfo
import de.felixdieterle.babaphone.network.NetworkDiscoveryManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.sqrt

class AudioMonitorService : Service() {
    
    private val binder = LocalBinder()
    private var isRunning = AtomicBoolean(false)
    private var sensitivity = 0.5f
    private var volume = 0.8f
    private var mode = "CHILD"
    
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var recordingThread: Thread? = null
    
    private var networkDiscovery: NetworkDiscoveryManager? = null
    private var audioStreamManager: AudioStreamManager? = null
    private var audioLevelCallback: ((Float) -> Unit)? = null
    private var connectionStateCallback: ((Boolean) -> Unit)? = null
    private var deviceDiscoveryCallback: Pair<((DeviceInfo) -> Unit), ((DeviceInfo) -> Unit)>? = null
    
    private var deviceName: String = ""
    private var deviceAddress: String = ""
    private var devicePort: Int = NetworkDiscoveryManager.DEFAULT_PORT
    
    companion object {
        const val PREFS_NAME = "BabaPhonePrefs"
        const val PREF_MONITORING_ACTIVE = "monitoring_active"
        const val ACTION_STOP = "de.felixdieterle.babaphone.action.STOP"
        private const val CHANNEL_ID = "AudioMonitorChannel"
        private const val NOTIFICATION_ID = 1
        private const val SAMPLE_RATE = 44100
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }
    
    inner class LocalBinder : Binder() {
        fun getService(): AudioMonitorService = this@AudioMonitorService
    }
    
    override fun onBind(intent: Intent): IBinder {
        return binder
    }
    
    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }
    
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            isRunning.set(false)
            markMonitoringActive(false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        mode = intent?.getStringExtra("MODE") ?: "CHILD"
        deviceAddress = intent?.getStringExtra("DEVICE_ADDRESS") ?: ""
        devicePort = intent?.getIntExtra("DEVICE_PORT", NetworkDiscoveryManager.DEFAULT_PORT) ?: NetworkDiscoveryManager.DEFAULT_PORT
        deviceName = intent?.getStringExtra("DEVICE_NAME") ?: Build.MODEL
        
        startForeground(NOTIFICATION_ID, createNotification())
        markMonitoringActive(true)
        
        if (!isRunning.get()) {
            startAudioMonitoring()
        }
        
        return START_STICKY
    }

    private fun markMonitoringActive(active: Boolean) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putBoolean(PREF_MONITORING_ACTIVE, active)
            .apply()
    }
    
    private fun startAudioMonitoring() {
        isRunning.set(true)
        
        // Initialize network components
        networkDiscovery = NetworkDiscoveryManager(this)
        audioStreamManager = AudioStreamManager()
        
        if (mode == "CHILD") {
            startChildMode()
        } else {
            startParentMode()
        }
    }
    
    private fun startChildMode() {
        // Child mode: Record audio and stream it
        // First, register as a discoverable service
        networkDiscovery?.registerService(deviceName, NetworkDiscoveryManager.DEFAULT_PORT)
        
        // Start audio streaming server
        audioStreamManager?.startServer(NetworkDiscoveryManager.DEFAULT_PORT) {
            // Server ready
        }
        
        recordingThread = thread(start = true) {
            try {
                // Check for RECORD_AUDIO permission
                if (ContextCompat.checkSelfPermission(
                        this@AudioMonitorService,
                        Manifest.permission.RECORD_AUDIO
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    // Permission not granted, stop the service
                    stopSelf()
                    return@thread
                }
                
                val bufferSize = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    CHANNEL_CONFIG,
                    AUDIO_FORMAT
                )
                
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    audioRecord = AudioRecord.Builder()
                        .setAudioSource(MediaRecorder.AudioSource.MIC)
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AUDIO_FORMAT)
                                .setSampleRate(SAMPLE_RATE)
                                .setChannelMask(CHANNEL_CONFIG)
                                .build()
                        )
                        .setBufferSizeInBytes(bufferSize)
                        .build()
                } else {
                    @Suppress("DEPRECATION")
                    audioRecord = AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        SAMPLE_RATE,
                        CHANNEL_CONFIG,
                        AUDIO_FORMAT,
                        bufferSize
                    )
                }
                
                audioRecord?.startRecording()
                
                val buffer = ShortArray(bufferSize / 2)
                
                while (isRunning.get()) {
                    val readResult = audioRecord?.read(buffer, 0, buffer.size) ?: 0
                    if (readResult > 0) {
                        // Check audio level against sensitivity
                        val audioLevel = calculateAudioLevel(buffer, readResult)
                        
                        // Update UI with audio level
                        audioLevelCallback?.invoke(audioLevel)
                        
                        if (audioLevel > sensitivity) {
                            // Convert to bytes and send over network
                            val byteBuffer = ByteBuffer.allocate(readResult * 2)
                            byteBuffer.order(ByteOrder.LITTLE_ENDIAN)
                            for (i in 0 until readResult) {
                                byteBuffer.putShort(buffer[i])
                            }
                            audioStreamManager?.sendAudioData(byteBuffer.array())
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                audioRecord?.stop()
                audioRecord?.release()
                audioRecord = null
            }
        }
    }
    
    private fun startParentMode() {
        // Parent mode: Discover child devices and receive audio
        networkDiscovery?.setDeviceDiscoveryListener(object : NetworkDiscoveryManager.DeviceDiscoveryListener {
            override fun onDeviceFound(device: DeviceInfo) {
                deviceDiscoveryCallback?.first?.invoke(device)
            }
            
            override fun onDeviceLost(device: DeviceInfo) {
                deviceDiscoveryCallback?.second?.invoke(device)
            }
        })
        networkDiscovery?.startDiscovery()
        
        // Set up audio stream receiver
        audioStreamManager?.setAudioDataListener(object : AudioStreamManager.AudioDataListener {
            override fun onAudioDataReceived(data: ByteArray, size: Int) {
                // Validate size is even (2 bytes per short)
                if (size % 2 != 0) {
                    android.util.Log.w("AudioMonitorService", "Received odd-sized audio buffer: $size bytes")
                    return
                }
                
                // Convert bytes back to shorts and play
                val shortBuffer = ShortArray(size / 2)
                val byteBuffer = ByteBuffer.wrap(data)
                byteBuffer.order(ByteOrder.LITTLE_ENDIAN)
                for (i in shortBuffer.indices) {
                    shortBuffer[i] = byteBuffer.short
                }
                audioTrack?.write(shortBuffer, 0, shortBuffer.size)
            }
        })
        
        // If a specific device is selected, connect to it
        if (deviceAddress.isNotEmpty()) {
            audioStreamManager?.connectToDevice(deviceAddress, devicePort) {
                connectionStateCallback?.invoke(true)
            }
        }
        
        recordingThread = thread(start = true) {
            try {
                val bufferSize = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AUDIO_FORMAT
                )
                
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    audioTrack = AudioTrack.Builder()
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AUDIO_FORMAT)
                                .setSampleRate(SAMPLE_RATE)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(bufferSize)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()
                } else {
                    @Suppress("DEPRECATION")
                    audioTrack = AudioTrack(
                        AudioManager.STREAM_MUSIC,
                        SAMPLE_RATE,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AUDIO_FORMAT,
                        bufferSize,
                        AudioTrack.MODE_STREAM
                    )
                }
                
                audioTrack?.setVolume(volume)
                audioTrack?.play()
                
                // Keep service running
                while (isRunning.get()) {
                    Thread.sleep(100)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                audioTrack?.stop()
                audioTrack?.release()
                audioTrack = null
            }
        }
    }
    
    private fun calculateAudioLevel(buffer: ShortArray, size: Int): Float {
        var sum = 0L
        for (i in 0 until size) {
            sum += (buffer[i] * buffer[i]).toLong()
        }
        val rms = kotlin.math.sqrt((sum / size).toDouble())
        return (rms / Short.MAX_VALUE).toFloat()
    }
    
    fun setSensitivity(value: Float) {
        sensitivity = value
    }
    
    fun setVolume(value: Float) {
        volume = value
        audioTrack?.setVolume(volume)
    }
    
    fun setAudioLevelCallback(callback: (Float) -> Unit) {
        audioLevelCallback = callback
    }

    fun setConnectionStateCallback(callback: (Boolean) -> Unit) {
        connectionStateCallback = callback
    }
    
    fun setDeviceDiscoveryCallback(
        onDeviceFound: (DeviceInfo) -> Unit,
        onDeviceLost: (DeviceInfo) -> Unit
    ) {
        deviceDiscoveryCallback = Pair(onDeviceFound, onDeviceLost)
    }
    
    override fun onDestroy() {
        super.onDestroy()
        isRunning.set(false)
        markMonitoringActive(false)
        recordingThread?.join(1000)
        
        audioRecord?.stop()
        audioRecord?.release()
        audioRecord = null
        
        audioTrack?.stop()
        audioTrack?.release()
        audioTrack = null
        
        networkDiscovery?.stopDiscovery()
        networkDiscovery?.unregisterService()
        networkDiscovery = null
        
        audioStreamManager?.stop()
        audioStreamManager = null
    }
    
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.audio_monitoring)
            }
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }
    }
    
    private fun createNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AudioMonitorService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        
        val isChild = mode == "CHILD"
        val title = getString(
            if (isChild) R.string.notification_child_title else R.string.notification_parent_title
        )
        val text = getString(
            if (isChild) R.string.notification_child_text else R.string.notification_parent_text
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.notification_stop_action),
                stopIntent
            )
            .build()
    }
}
