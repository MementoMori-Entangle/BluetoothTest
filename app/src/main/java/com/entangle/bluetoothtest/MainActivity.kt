package com.entangle.bluetoothtest

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

class MainActivity : AppCompatActivity() {
    private lateinit var bluetoothAdapter: BluetoothAdapter
    private var bluetoothSocket: BluetoothSocket? = null
    private var outputStream: OutputStream? = null
    private var bleScanner: BluetoothLeScanner? = null
    private var bluetoothGatt: BluetoothGatt? = null
    private var bleCharacteristic: BluetoothGattCharacteristic? = null
    private var isBleMode = false
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    // BLEサービス・キャラクタリスティックUUID（例: UARTサービス）
    private val bleServiceUuid = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
    private val bleCharUuid = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var modeSwitch: androidx.appcompat.widget.SwitchCompat
    private lateinit var connectButton: Button
    private lateinit var sendButton: Button
    private lateinit var inputText: EditText
    private lateinit var deviceListView: ListView
    private lateinit var statusText: TextView
    private var deviceList: MutableList<BluetoothDevice> = mutableListOf()
    private lateinit var deviceAdapter: ArrayAdapter<String>
    private var selectedDevice: BluetoothDevice? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val bluetoothManager =
            getSystemService(BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter

        modeSwitch = findViewById(R.id.modeSwitch)
        connectButton = findViewById(R.id.connectButton)
        sendButton = findViewById(R.id.sendButton)
        inputText = findViewById(R.id.inputText)
        deviceListView = findViewById(R.id.deviceListView)
        statusText = findViewById(R.id.statusText)

        deviceAdapter = ArrayAdapter(this, R.layout.list_item_device, mutableListOf())
        deviceListView.adapter = deviceAdapter
        deviceListView.choiceMode = ListView.CHOICE_MODE_SINGLE

        modeSwitch.setOnCheckedChangeListener { _, isChecked ->
            isBleMode = isChecked
            scanDevices()
        }

        connectButton.setOnClickListener {
            if (selectedDevice != null) {
                connectToDevice(selectedDevice!!)
            } else {
                Toast.makeText(this, "デバイスを選択してください", Toast.LENGTH_SHORT).show()
            }
        }

        sendButton.setOnClickListener {
            val text = inputText.text.toString()
            if (text.isNotEmpty()) {
                sendData(text)
            }
        }

        deviceListView.setOnItemClickListener { _, _, position, _ ->
            deviceListView.setItemChecked(position, true)
            selectedDevice =
                if (position >= 0 && position < deviceList.size) deviceList[position] else null
        }

        checkPermissionsAndStart()
    }

    private fun checkPermissionsAndStart() {
        val permissions = mutableListOf(
            Manifest.permission.BLUETOOTH,
            Manifest.permission.BLUETOOTH_ADMIN,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN
        )
        val notGranted = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (notGranted.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, notGranted.toTypedArray(), 1)
        } else {
            scanDevices()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            scanDevices()
        } else {
            Toast.makeText(this, "必要な権限がありません", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun scanDevices() {
        deviceList.clear()
        deviceAdapter.clear()
        if (isBleMode) {
            bleScanner = bluetoothAdapter.bluetoothLeScanner
            if (bleScanner == null) {
                Toast.makeText(this, "BLE未対応端末です", Toast.LENGTH_LONG).show()
                return
            }
            if (ActivityCompat.checkSelfPermission(
                    this,
                    Manifest.permission.BLUETOOTH_SCAN
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                bleScanner?.startScan(bleScanCallback)
                handler.postDelayed({ bleScanner?.stopScan(bleScanCallback) }, 5000)
            } else {
                Toast.makeText(this, "BLEスキャン権限がありません", Toast.LENGTH_LONG).show()
            }
        } else {
            if (ActivityCompat.checkSelfPermission(
                    this,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                val pairedDevices = bluetoothAdapter.bondedDevices
                pairedDevices?.forEach {
                    try {
                        if (ActivityCompat.checkSelfPermission(
                                this,
                                Manifest.permission.BLUETOOTH_CONNECT
                            ) == PackageManager.PERMISSION_GRANTED
                        ) {
                            deviceList.add(it)
                            deviceAdapter.add(it.name + "\n" + it.address)
                        } else {
                            // 権限がない場合は何もしない、または必要に応じて通知
                        }
                    } catch (e: SecurityException) {
                        Toast.makeText(
                            this,
                            "ペアリングデバイス取得でSecurityException",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } else {
                Toast.makeText(this, "Bluetooth接続権限がありません", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val bleScanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            try {
                if (ActivityCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    result?.device?.let { device ->
                        if (!deviceList.any { it.address == device.address }) {
                            deviceList.add(device)
                            deviceAdapter.add(device.name ?: ("Unknown" + "\n" + device.address))
                        }
                    }
                } else {
                    // 権限がない場合は何もしない、または必要に応じて通知
                }
            } catch (e: SecurityException) {
                Toast.makeText(
                    this@MainActivity,
                    "スキャン結果取得でSecurityException",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun connectToDevice(device: BluetoothDevice) {
        statusText.text = "接続中..."
        if (isBleMode) {
            if (ActivityCompat.checkSelfPermission(
                    this,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                try {
                    bluetoothGatt = device.connectGatt(this, false, gattCallback)
                } catch (e: SecurityException) {
                    Toast.makeText(this, "BLE接続時にSecurityException", Toast.LENGTH_LONG).show()
                }
            } else {
                Toast.makeText(this, "BLE接続権限がありません", Toast.LENGTH_LONG).show()
            }
        } else {
            Thread {
                try {
                    if (ActivityCompat.checkSelfPermission(
                            this,
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        try {
                            try {
                                bluetoothAdapter.cancelDiscovery()
                            } catch (e: SecurityException) {
                                runOnUiThread {
                                    statusText.setText(R.string.cancel_discovery_security_exception)
                                    Toast.makeText(
                                        this,
                                        R.string.cancel_discovery_security_exception,
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                            bluetoothSocket = device.createRfcommSocketToServiceRecord(sppUuid)
                            bluetoothSocket?.connect()
                            outputStream = bluetoothSocket?.outputStream
                            runOnUiThread {
                                statusText.setText(R.string.spp_connect_success)
                                Toast.makeText(
                                    this,
                                    R.string.spp_connect_success,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } catch (e: Exception) {
                            android.util.Log.e("SPP_CONNECT", "接続失敗", e)
                            runOnUiThread {
                                statusText.text =
                                    getString(R.string.connection_failed, e.message ?: "")
                                Toast.makeText(
                                    this,
                                    getString(R.string.connection_failed, e.message ?: ""),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                            try {
                                bluetoothSocket?.close()
                            } catch (_: IOException) {
                            }
                        }
                    } else {
                        runOnUiThread {
                            statusText.setText(R.string.spp_permission_denied)
                            Toast.makeText(this, R.string.spp_permission_denied, Toast.LENGTH_LONG)
                                .show()
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        statusText.text = getString(R.string.connection_failed, e.message ?: "")
                        Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_LONG).show()
                    }
                    try {
                        bluetoothSocket?.close()
                    } catch (_: IOException) {
                    }
                }
            }.start()
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                runOnUiThread {
                    statusText.text = getString(R.string.ble_connect_success_discovering)
                }
                try {
                    if (ActivityCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        gatt.discoverServices()
                    } else {
                        runOnUiThread {
                            statusText.text =
                                getString(R.string.service_discovery_permission_denied)
                            Toast.makeText(
                                this@MainActivity,
                                R.string.service_discovery_permission_denied,
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                } catch (e: SecurityException) {
                    runOnUiThread {
                        statusText.text = getString(R.string.service_discovery_security_exception)
                        Toast.makeText(
                            this@MainActivity,
                            R.string.service_discovery_security_exception,
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                runOnUiThread {
                    statusText.text = getString(R.string.ble_disconnected)
                }
                bluetoothGatt = null
                bleCharacteristic = null
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            android.util.Log.i("BLE_GATT_DUMP", "onServicesDiscovered called. status=$status")
            // サービス一覧を権限チェック前に必ず出力
            val services = gatt.services
            for (service in services) {
                android.util.Log.i("BLE_GATT_DUMP", "Service UUID: ${service.uuid}")
                for (characteristic in service.characteristics) {
                    android.util.Log.i(
                        "BLE_GATT_DUMP",
                        "  Characteristic UUID: ${characteristic.uuid}, properties: ${characteristic.properties}"
                    )
                }
            }
            try {
                if (ActivityCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        // 追加: サービス・キャラクタリスティック一覧をログ出力
                        val service: BluetoothGattService? = gatt.getService(bleServiceUuid)
                        val characteristic = service?.getCharacteristic(bleCharUuid)
                        if (characteristic != null) {
                            bleCharacteristic = characteristic
                            val props = characteristic.properties
                            val hasWrite =
                                (props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                            val hasWriteNoResp =
                                (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                            android.util.Log.i(
                                "BLE_CHAR",
                                "Characteristic properties: $props, WRITE=$hasWrite, WRITE_NO_RESPONSE=$hasWriteNoResp"
                            )
                            runOnUiThread {
                                val msg = getString(R.string.ble_service_discovered) + "\n" +
                                        getString(R.string.write_property) + hasWrite + " " +
                                        getString(R.string.write_no_response_property) + hasWriteNoResp
                                statusText.text = msg
                                Toast.makeText(
                                    this@MainActivity,
                                    R.string.ble_connect_success,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } else {
                            runOnUiThread {
                                statusText.text = getString(R.string.characteristic_not_found)
                                Toast.makeText(
                                    this@MainActivity,
                                    R.string.characteristic_not_found,
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    } else {
                        runOnUiThread {
                            statusText.text = getString(R.string.service_discovery_failed)
                        }
                    }
                } else {
                    runOnUiThread {
                        statusText.text = getString(R.string.service_discovery_permission_not_found)
                        Toast.makeText(
                            this@MainActivity,
                            R.string.service_discovery_permission_not_found,
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (e: SecurityException) {
                runOnUiThread {
                    statusText.text = getString(R.string.service_discovery_security_exception2)
                    Toast.makeText(
                        this@MainActivity,
                        R.string.service_discovery_security_exception2,
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            runOnUiThread {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    Toast.makeText(this@MainActivity, "BLE送信成功", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "BLE送信失敗: status=$status",
                        Toast.LENGTH_LONG
                    ).show()
                    android.util.Log.e("BLE_WRITE", "onCharacteristicWrite failed: status=$status")
                }
            }
        }
    }

    private fun sendData(data: String) {
        if (isBleMode) {
            val gatt = bluetoothGatt
            val chara = bleCharacteristic
            android.util.Log.i("BLE_DEBUG", "sendData() called. data=$data")
            if (gatt != null && chara != null) {
                try {
                    android.util.Log.i("BLE_DEBUG", "Gatt instance: $gatt")
                    android.util.Log.i("BLE_DEBUG", "Characteristic instance: $chara")
                    android.util.Log.i(
                        "BLE_DEBUG",
                        "Characteristic UUID before write: ${chara.uuid}"
                    )
                    android.util.Log.i(
                        "BLE_DEBUG",
                        "Characteristic properties before write: ${chara.properties}"
                    )
                    if (ActivityCompat.checkSelfPermission(
                            this,
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        gatt.writeCharacteristic(
                            chara,
                            data.toByteArray(),
                            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        )
                        android.util.Log.i("BLE_WRITE", "writeCharacteristic: $data")
                        android.util.Log.i("BLE_WRITE", "Characteristic UUID: ${chara.uuid}")
                        android.util.Log.i(
                            "BLE_WRITE",
                            "Characteristic properties: ${chara.properties}"
                        )
                    } else {
                        Toast.makeText(this, "BLE送信権限がありません", Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(this, "BLE送信中にエラー: ${e.message}", Toast.LENGTH_LONG)
                        .show()
                    android.util.Log.e("BLE_DEBUG", "Exception in sendData: ${e.message}")
                }
            } else {
                android.util.Log.e(
                    "BLE_DEBUG",
                    "Gatt or Characteristic is null. gatt=$gatt, chara=$chara"
                )
                Toast.makeText(this, "BLE接続が確立されていません", Toast.LENGTH_LONG).show()
            }
        } else {
            // SPPモードでの送信処理
            try {
                if (ActivityCompat.checkSelfPermission(
                        this,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    if (outputStream != null) {
                        try {
                            outputStream?.write(data.toByteArray())
                            Toast.makeText(this, "SPP送信成功", Toast.LENGTH_SHORT).show()
                        } catch (e: SecurityException) {
                            Toast.makeText(
                                this,
                                "SPP送信権限(SecurityException)がありません",
                                Toast.LENGTH_LONG
                            ).show()
                        } catch (e: Exception) {
                            Toast.makeText(this, "SPP送信失敗: ${e.message}", Toast.LENGTH_LONG)
                                .show()
                        }
                    } else {
                        Toast.makeText(this, "SPP未接続です", Toast.LENGTH_LONG).show()
                    }
                } else {
                    Toast.makeText(this, "SPP送信権限がありません", Toast.LENGTH_LONG).show()
                }
            } catch (e: SecurityException) {
                Toast.makeText(
                    this,
                    "SPP送信権限(SecurityException)がありません",
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Toast.makeText(this, "SPP送信失敗: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // リソース解放
        try {
            bluetoothSocket?.close()
        } catch (e: IOException) {
            e.printStackTrace()
        }
        if (ActivityCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            bluetoothGatt?.close()
        } else {
            // 権限がない場合はSecurityExceptionを無視
            try {
                bluetoothGatt?.close()
            } catch (_: SecurityException) {
            }
        }
    }
}
