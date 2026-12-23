package de.felixdieterle.babaphone

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import de.felixdieterle.babaphone.adapter.DeviceAdapter
import de.felixdieterle.babaphone.databinding.ActivityMainBinding
import de.felixdieterle.babaphone.network.ConnectionManager
import de.felixdieterle.babaphone.network.DeviceInfo
import de.felixdieterle.babaphone.network.HotspotManager
import de.felixdieterle.babaphone.network.NetworkDiscoveryManager
import de.felixdieterle.babaphone.service.AudioMonitorService

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var monitorService: AudioMonitorService? = null
    private var isServiceBound = false
    private var isMonitoring = false
    private var isDeviceConnected = false
    private var pendingStart = false
    private var selectedDevice: DeviceInfo? = null
    private lateinit var deviceAdapter: DeviceAdapter
    private lateinit var sharedPreferences: SharedPreferences
    private var defaultButtonTint: ColorStateList? = null

    private lateinit var connectionManager: ConnectionManager
    private lateinit var hotspotManager: HotspotManager
    private var isHotspotActive = false
    private var activeHotspotConfig: HotspotManager.HotspotConfig? = null

    private var discoveryManager: NetworkDiscoveryManager? = null
    private var isPreStartDiscoveryActive = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as AudioMonitorService.LocalBinder
            monitorService = binder.getService()
            isServiceBound = true

            loadAndApplySettings()

            monitorService?.setAudioLevelCallback { level ->
                runOnUiThread {
                    binding.audioLevelBar.progress = (level * 100).toInt().coerceIn(0, 100)
                }
            }

            monitorService?.setConnectionStateCallback { connected ->
                runOnUiThread {
                    if (isMonitoring) {
                        isDeviceConnected = connected
                        updateUI()
                    }
                }
            }

            updateUI()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            monitorService = null
            isServiceBound = false
        }
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasRequiredPermissions()) {
            if (pendingStart) {
                pendingStart = false
                startMonitoring()
            }
        } else {
            pendingStart = false
            Toast.makeText(this, getString(R.string.grant_permissions), Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        sharedPreferences = getSharedPreferences("BabaPhonePrefs", Context.MODE_PRIVATE)

        connectionManager = ConnectionManager(this)
        hotspotManager = HotspotManager(this)

        restoreSelection()
        setupUI()
        setupNetworkManagers()
        checkAndRequestPermissions()
        loadAndApplySettings()
    }

    private fun setupUI() {
        defaultButtonTint = binding.startStopButton.backgroundTintList

        deviceAdapter = DeviceAdapter(mutableListOf()) { device ->
            onDeviceSelected(device)
        }
        binding.devicesRecyclerView.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = deviceAdapter
        }
        deviceAdapter.setSelected(selectedDevice)

        val isChildMode = sharedPreferences.getString(PREF_MODE, MODE_PARENT) == MODE_CHILD
        binding.modeToggleGroup.check(if (isChildMode) R.id.childModeButton else R.id.parentModeButton)
        applyMode(isChildMode)

        binding.modeToggleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked && !isMonitoring) {
                val childMode = checkedId == R.id.childModeButton
                sharedPreferences.edit()
                    .putString(PREF_MODE, if (childMode) MODE_CHILD else MODE_PARENT)
                    .apply()
                clearSelection()
                deviceAdapter.clear()
                applyMode(childMode)
                syncDiscovery()
            }
        }

        binding.startStopButton.setOnClickListener {
            if (isMonitoring) stopMonitoring() else requestStartMonitoring()
        }

        binding.copyHotspotButton.setOnClickListener {
            copyHotspotCredentials()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isMonitoring) {
                    moveTaskToBack(true)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun onResume() {
        super.onResume()
        loadAndApplySettings()
        connectionManager.startMonitoring()
        updateConnectionStatus()
        syncMonitoringState()
        syncDiscovery()
        updateUI()
    }

    override fun onPause() {
        super.onPause()
        connectionManager.stopMonitoring()
        stopPreStartDiscovery()
        deviceAdapter.clear()
    }

    private fun setupNetworkManagers() {
        connectionManager.setConnectionStateListener(object : ConnectionManager.ConnectionStateListener {
            override fun onConnectionModeChanged(mode: ConnectionManager.ConnectionMode) {
                runOnUiThread {
                    updateConnectionStatus()
                }
            }
        })

        hotspotManager.setHotspotStateListener(object : HotspotManager.HotspotStateListener {
            override fun onHotspotEnabled(config: HotspotManager.HotspotConfig) {
                runOnUiThread {
                    isHotspotActive = true
                    showHotspotInfo(config)
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.hotspot_active),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

            override fun onHotspotDisabled() {
                runOnUiThread {
                    isHotspotActive = false
                    hideHotspotInfo()
                }
            }

            override fun onHotspotFailed(errorCode: Int) {
                runOnUiThread {
                    val errorMsg = when (errorCode) {
                        HotspotManager.ERROR_NOT_SUPPORTED -> getString(R.string.hotspot_not_supported)
                        HotspotManager.ERROR_NO_CHANNEL -> getString(R.string.hotspot_error_no_channel)
                        HotspotManager.ERROR_GENERIC -> getString(R.string.hotspot_error_generic)
                        HotspotManager.ERROR_INCOMPATIBLE_MODE -> getString(R.string.hotspot_error_incompatible)
                        HotspotManager.ERROR_TETHERING_DISALLOWED -> getString(R.string.hotspot_error_tethering)
                        HotspotManager.ERROR_SECURITY -> getString(R.string.hotspot_error_security)
                        else -> getString(R.string.hotspot_error_unknown)
                    }
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.hotspot_failed, errorMsg),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        })
    }

    private fun updateConnectionStatus() {
        val mode = connectionManager.getCurrentConnectionMode()
        val modeText = when (mode) {
            ConnectionManager.ConnectionMode.WIFI -> getString(R.string.wifi_mode)
            ConnectionManager.ConnectionMode.HOTSPOT -> getString(R.string.hotspot_mode)
            ConnectionManager.ConnectionMode.MOBILE_DATA -> getString(R.string.mobile_data_mode)
            ConnectionManager.ConnectionMode.NONE -> getString(R.string.no_connection)
        }
        binding.connectionModeText.text = getString(R.string.connection_mode) + " " + modeText
    }

    private fun showHotspotInfo(config: HotspotManager.HotspotConfig) {
        activeHotspotConfig = config
        binding.hotspotInfoCard.visibility = View.VISIBLE
        binding.hotspotSsidText.text = getString(R.string.hotspot_ssid_format, config.ssid)
        binding.hotspotPasswordText.text = getString(R.string.hotspot_password_format, config.password)
    }

    private fun hideHotspotInfo() {
        activeHotspotConfig = null
        binding.hotspotInfoCard.visibility = View.GONE
    }

    private fun copyHotspotCredentials() {
        val config = activeHotspotConfig ?: return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = getString(R.string.hotspot_clipboard_format, config.ssid, config.password)
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.hotspot_active), text))
        Toast.makeText(this, getString(R.string.credentials_copied), Toast.LENGTH_SHORT).show()
    }

    private fun isChildModeSelected(): Boolean {
        return binding.modeToggleGroup.checkedButtonId == R.id.childModeButton
    }

    private fun applyMode(isChildMode: Boolean) {
        binding.modeIcon.setImageResource(
            if (isChildMode) R.drawable.ic_child_mode else R.drawable.ic_parent_mode
        )
        binding.modeDescriptionText.setText(
            if (isChildMode) R.string.child_mode_description else R.string.parent_mode_description
        )
        binding.childAudioSection.visibility = if (isChildMode) View.VISIBLE else View.GONE
        updateUI()
    }

    private fun loadAndApplySettings() {
        val sensitivity = sharedPreferences.getInt(SettingsActivity.PREF_SENSITIVITY, 50)
        val volume = sharedPreferences.getInt(SettingsActivity.PREF_VOLUME, 80)

        monitorService?.setSensitivity(sensitivityToThreshold(sensitivity))
        monitorService?.setVolume(volume / 100f)
    }

    private fun sensitivityToThreshold(sensitivityPercent: Int): Float {
        val sensitivity = sensitivityPercent.coerceIn(0, 100) / 100f
        return MAX_SENSITIVITY_THRESHOLD * (1f - sensitivity)
    }

    private fun restoreSelection() {
        val address = sharedPreferences.getString(PREF_SELECTED_ADDRESS, null)
        val port = sharedPreferences.getInt(PREF_SELECTED_PORT, 0)
        val name = sharedPreferences.getString(PREF_SELECTED_NAME, null)
        if (!address.isNullOrEmpty() && port > 0 && !name.isNullOrEmpty()) {
            selectedDevice = DeviceInfo(name = name, address = address, port = port)
        }
    }

    private fun onDeviceSelected(device: DeviceInfo) {
        if (isMonitoring) return
        selectedDevice = device
        deviceAdapter.setSelected(device)
        sharedPreferences.edit()
            .putString(PREF_SELECTED_NAME, device.name)
            .putString(PREF_SELECTED_ADDRESS, device.address)
            .putInt(PREF_SELECTED_PORT, device.port)
            .apply()
        updateUI()
    }

    private fun clearSelection() {
        selectedDevice = null
        deviceAdapter.setSelected(null)
        sharedPreferences.edit()
            .remove(PREF_SELECTED_NAME)
            .remove(PREF_SELECTED_ADDRESS)
            .remove(PREF_SELECTED_PORT)
            .apply()
    }

    private fun startPreStartDiscovery() {
        if (isPreStartDiscoveryActive || isMonitoring || isChildModeSelected()) return
        val manager = discoveryManager ?: NetworkDiscoveryManager(this).also { discoveryManager = it }
        manager.setDeviceDiscoveryListener(object : NetworkDiscoveryManager.DeviceDiscoveryListener {
            override fun onDeviceFound(device: DeviceInfo) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        deviceAdapter.addDevice(device)
                        updateUI()
                    }
                }
            }

            override fun onDeviceLost(device: DeviceInfo) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        if (selectedDevice?.address == device.address &&
                            selectedDevice?.port == device.port
                        ) {
                            clearSelection()
                        }
                        deviceAdapter.removeDevice(device)
                        updateUI()
                    }
                }
            }
        })
        manager.startDiscovery()
        isPreStartDiscoveryActive = true
        updateUI()
    }

    private fun stopPreStartDiscovery() {
        if (!isPreStartDiscoveryActive) return
        discoveryManager?.stopDiscovery()
        isPreStartDiscoveryActive = false
    }

    private fun syncDiscovery() {
        if (!isMonitoring && !isChildModeSelected()) {
            startPreStartDiscovery()
        } else {
            stopPreStartDiscovery()
        }
    }

    private fun syncMonitoringState() {
        val prefActive = sharedPreferences.getBoolean(AudioMonitorService.PREF_MONITORING_ACTIVE, false)
        if (prefActive && !isMonitoring) {
            isMonitoring = true
            if (!isServiceBound) {
                bindService(
                    Intent(this, AudioMonitorService::class.java),
                    serviceConnection,
                    Context.BIND_AUTO_CREATE
                )
            }
        } else if (!prefActive && isMonitoring) {
            isMonitoring = false
            isDeviceConnected = false
            if (isServiceBound) {
                try {
                    unbindService(serviceConnection)
                } catch (e: IllegalArgumentException) {
                    android.util.Log.w("MainActivity", "Service not bound", e)
                }
                isServiceBound = false
            }
            monitorService = null
            isHotspotActive = false
            hideHotspotInfo()
        }
    }

    private fun checkAndRequestPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.MODIFY_AUDIO_SETTINGS,
            Manifest.permission.INTERNET,
            Manifest.permission.ACCESS_NETWORK_STATE,
            Manifest.permission.ACCESS_WIFI_STATE,
            Manifest.permission.CHANGE_WIFI_STATE,
            Manifest.permission.CHANGE_NETWORK_STATE,
            Manifest.permission.ACCESS_FINE_LOCATION
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val permissionsToRequest = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (permissionsToRequest.isNotEmpty()) {
            requestPermissionLauncher.launch(permissionsToRequest.toTypedArray())
        }
    }

    private fun requestStartMonitoring() {
        if (!isChildModeSelected() && selectedDevice == null) {
            Toast.makeText(this, getString(R.string.select_device_first), Toast.LENGTH_SHORT).show()
            return
        }

        if (!hasRequiredPermissions()) {
            pendingStart = true
            checkAndRequestPermissions()
            return
        }

        startMonitoring()
    }

    private fun startMonitoring() {
        val isParentMode = !isChildModeSelected()

        val currentConnectionMode = connectionManager.getCurrentConnectionMode()

        if (currentConnectionMode == ConnectionManager.ConnectionMode.NONE && !isParentMode) {
            if (hotspotManager.isHotspotSupported()) {
                Toast.makeText(this, getString(R.string.creating_hotspot), Toast.LENGTH_SHORT).show()
                val deviceName = Build.MODEL.replace(" ", "-")
                hotspotManager.startHotspot(deviceName)
            } else {
                Toast.makeText(this, getString(R.string.hotspot_not_supported), Toast.LENGTH_LONG).show()
                return
            }
        }

        val intent = Intent(this, AudioMonitorService::class.java).apply {
            putExtra("MODE", if (isParentMode) "PARENT" else "CHILD")
            selectedDevice?.let {
                putExtra("DEVICE_ADDRESS", it.address)
                putExtra("DEVICE_PORT", it.port)
                putExtra("DEVICE_NAME", it.name)
            }
        }

        stopPreStartDiscovery()
        deviceAdapter.clear()
        sharedPreferences.edit()
            .putBoolean(AudioMonitorService.PREF_MONITORING_ACTIVE, true)
            .apply()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }

        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)

        isMonitoring = true
        isDeviceConnected = false
        updateUI()
    }

    private fun stopMonitoring() {
        if (isServiceBound) {
            try {
                unbindService(serviceConnection)
            } catch (e: IllegalArgumentException) {
                android.util.Log.w("MainActivity", "Service not bound", e)
            }
            isServiceBound = false
        }

        stopService(Intent(this, AudioMonitorService::class.java))
        monitorService = null
        isMonitoring = false
        isDeviceConnected = false
        sharedPreferences.edit()
            .putBoolean(AudioMonitorService.PREF_MONITORING_ACTIVE, false)
            .apply()
        clearSelection()
        deviceAdapter.clear()

        if (isHotspotActive) {
            hotspotManager.stopHotspot()
            isHotspotActive = false
        }
        hideHotspotInfo()

        updateUI()
        syncDiscovery()
    }

    private fun updateUI() {
        val isChildMode = isChildModeSelected()
        val hasDevices = deviceAdapter.itemCount > 0

        binding.startStopButton.text =
            getString(if (isMonitoring) R.string.stop_monitoring else R.string.start_monitoring)
        binding.startStopButton.backgroundTintList = if (isMonitoring) {
            ColorStateList.valueOf(ContextCompat.getColor(this, R.color.stop_red))
        } else {
            defaultButtonTint
        }

        binding.modeToggleGroup.isEnabled = !isMonitoring
        binding.parentModeButton.isEnabled = !isMonitoring
        binding.childModeButton.isEnabled = !isMonitoring

        binding.statusText.text = when {
            isMonitoring && isChildMode -> getString(R.string.status_child_active)
            isMonitoring -> {
                val name = selectedDevice?.name
                when {
                    isDeviceConnected && name != null -> getString(R.string.connected_to, name)
                    name != null -> getString(R.string.status_connecting, name)
                    else -> getString(R.string.listening)
                }
            }
            isChildMode -> getString(R.string.status_ready_child)
            selectedDevice != null -> getString(R.string.status_selected, selectedDevice!!.name)
            else -> getString(R.string.searching_devices)
        }

        binding.parentDeviceSection.visibility =
            if (!isChildMode && !isMonitoring) View.VISIBLE else View.GONE
        binding.deviceEmptyText.visibility = if (hasDevices) View.GONE else View.VISIBLE
        binding.devicesRecyclerView.visibility = if (hasDevices) View.VISIBLE else View.GONE
        binding.childAudioSection.visibility = if (isChildMode) View.VISIBLE else View.GONE
    }

    private fun hasRequiredPermissions(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isServiceBound) {
            try {
                unbindService(serviceConnection)
            } catch (e: IllegalArgumentException) {
                android.util.Log.w("MainActivity", "Service not bound", e)
            }
            isServiceBound = false
        }
        connectionManager.stopMonitoring()
        stopPreStartDiscovery()
        if (isHotspotActive && !isMonitoring) {
            hotspotManager.stopHotspot()
            isHotspotActive = false
        }
    }

    companion object {
        private const val PREF_MODE = "device_mode"
        private const val MODE_PARENT = "parent"
        private const val MODE_CHILD = "child"
        private const val PREF_SELECTED_NAME = "selected_device_name"
        private const val PREF_SELECTED_ADDRESS = "selected_device_address"
        private const val PREF_SELECTED_PORT = "selected_device_port"
        private const val MAX_SENSITIVITY_THRESHOLD = 0.25f
    }
}
