package com.lgremote.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.java_websocket.client.WebSocketClient
import org.java_websocket.handshake.ServerHandshake
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class MainActivity : Activity() {
    private lateinit var ipInput: EditText
    private lateinit var status: TextView
    private var tvSocket: WebSocketClient? = null
    private var pointerSocket: WebSocketClient? = null
    private val callbacks = ConcurrentHashMap<String, (JSONObject) -> Unit>()
    private val prefs by lazy { getSharedPreferences("LGRemote", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    private fun buildScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(20, 20, 20, 24)
            setBackgroundColor(Color.rgb(16, 24, 32))
        }

        page.addView(TextView(this).apply {
            text = "LG REMOTE"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 18)
        })

        ipInput = EditText(this).apply {
            setSingleLine(true)
            hint = "TV IP address"
            setText(prefs.getString("tv_ip", "192.168.1.50"))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
        }
        page.addView(ipInput, matchWidth())

        addButton(page, "CONNECT TO TV") { connectToTv() }

        status = TextView(this).apply {
            text = "Not connected"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.YELLOW)
            setPadding(0, 12, 0, 14)
        }
        page.addView(status)

        addButton(page, "VOL +") { sendButton("VOLUMEUP") }
        addButton(page, "VOL -") { sendButton("VOLUMEDOWN") }
        addButton(page, "MUTE") { sendButton("MUTE") }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        addSmallButton(row1, "◀") { sendButton("LEFT") }
        addSmallButton(row1, "OK") { sendButton("ENTER") }
        addSmallButton(row1, "▶") { sendButton("RIGHT") }
        page.addView(row1)

        addButton(page, "▲") { sendButton("UP") }
        addButton(page, "▼") { sendButton("DOWN") }
        addButton(page, "HOME") { sendButton("HOME") }
        addButton(page, "BACK") { sendButton("BACK") }
        addButton(page, "TV SETTINGS") { launchApp("com.webos.app.settings") }

        setContentView(ScrollView(this).apply { addView(page) })
    }

    private fun matchWidth() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun addButton(parent: LinearLayout, label: String, action: () -> Unit) {
        val b = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        }
        parent.addView(b, matchWidth())
    }

    private fun addSmallButton(parent: LinearLayout, label: String, action: () -> Unit) {
        val b = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        }
        parent.addView(b, LinearLayout.LayoutParams(0, 54, 1f))
    }

    private fun showStatus(message: String) {
        runOnUiThread { if (::status.isInitialized) status.text = message }
    }

    private fun connectToTv() {
        val ip = ipInput.text.toString().trim()
        if (ip.isBlank()) {
            showStatus("Enter the TV IP address")
            return
        }
        prefs.edit().putString("tv_ip", ip).apply()
        try {
            pointerSocket?.close()
            tvSocket?.close()
        } catch (_: Exception) {}
        callbacks.clear()
        showStatus("Connecting to $ip ...")

        val socket = object : WebSocketClient(URI("ws://$ip:3000/")) {
            override fun onOpen(handshake: ServerHandshake?) {
                val permissions = JSONArray()
                    .put("LAUNCH")
                    .put("LAUNCH_WEBAPP")
                    .put("CONTROL_AUDIO")
                    .put("CONTROL_INPUT_JOYSTICK")
                    .put("CONTROL_INPUT_MEDIA_PLAYBACK")
                    .put("READ_APP_STATUS")
                    .put("READ_RUNNING_APPS")

                val manifest = JSONObject()
                    .put("manifestVersion", 1)
                    .put("appVersion", "1.0")
                    .put("permissions", permissions)

                val payload = JSONObject()
                    .put("forcePairing", false)
                    .put("pairingType", "PROMPT")
                    .put("manifest", manifest)

                prefs.getString("client_key", null)?.let { payload.put("client-key", it) }

                send(JSONObject()
                    .put("type", "register")
                    .put("id", UUID.randomUUID().toString())
                    .put("payload", payload)
                    .toString())
            }

            override fun onMessage(message: String?) {
                if (message.isNullOrBlank()) return
                try {
                    val obj = JSONObject(message)
                    when (obj.optString("type")) {
                        "registered" -> {
                            val key = obj.optJSONObject("payload")?.optString("client-key")
                            if (!key.isNullOrBlank()) {
                                prefs.edit().putString("client_key", key).apply()
                            }
                            showStatus("TV connected. Preparing remote ...")
                            openPointerSocket()
                        }
                        "response" -> {
                            val id = obj.optString("id")
                            callbacks.remove(id)?.invoke(obj.optJSONObject("payload") ?: JSONObject())
                        }
                        "error" -> showStatus("TV returned an error")
                    }
                } catch (_: Exception) {
                    showStatus("Received an unreadable TV response")
                }
            }

            override fun onClose(code: Int, reason: String?, remote: Boolean) {
                showStatus("Connection closed")
            }

            override fun onError(ex: Exception?) {
                showStatus("Connection error: ${ex?.message ?: "unknown"}")
            }
        }
        tvSocket = socket
        Thread {
            try { socket.connectBlocking() }
            catch (e: Exception) { showStatus("Connection error: ${e.message}") }
        }.start()
    }

    private fun sendRequest(uri: String, payload: JSONObject = JSONObject(),
                            callback: ((JSONObject) -> Unit)? = null) {
        val socket = tvSocket
        if (socket == null || !socket.isOpen) {
            showStatus("Connect to TV first")
            return
        }
        val id = UUID.randomUUID().toString()
        if (callback != null) callbacks[id] = callback
        val message = JSONObject()
            .put("type", "request")
            .put("id", id)
            .put("uri", uri)
            .put("payload", payload)
        try {
            socket.send(message.toString())
        } catch (e: Exception) {
            callbacks.remove(id)
            showStatus("Send error: ${e.message}")
        }
    }

    private fun openPointerSocket() {
        sendRequest("ssap://com.webos.service.networkinput/getPointerInputSocket") { payload ->
            val path = payload.optString("socketPath")
            if (path.isBlank()) {
                showStatus("TV connected, but pointer socket was not provided")
                return@sendRequest
            }
            val ip = ipInput.text.toString().trim()
            val address = if (path.startsWith("ws://") || path.startsWith("wss://")) {
                path
            } else {
                "ws://$ip:3000$path"
            }
            try {
                val ws = object : WebSocketClient(URI(address)) {
                    override fun onOpen(handshake: ServerHandshake?) {
                        showStatus("Remote ready")
                    }
                    override fun onMessage(message: String?) {}
                    override fun onClose(code: Int, reason: String?, remote: Boolean) {
                        showStatus("Remote input disconnected")
                    }
                    override fun onError(ex: Exception?) {
                        showStatus("Input error: ${ex?.message ?: "unknown"}")
                    }
                }
                pointerSocket = ws
                Thread {
                    try { ws.connectBlocking() }
                    catch (e: Exception) { showStatus("Input connection error: ${e.message}") }
                }.start()
            } catch (e: Exception) {
                showStatus("Pointer socket error: ${e.message}")
            }
        }
    }

    private fun sendButton(key: String) {
        val ws = pointerSocket
        if (ws == null || !ws.isOpen) {
            showStatus("Connect to TV first")
            return
        }
        try {
            ws.send("type:button\nname:$key\n\n")
        } catch (e: Exception) {
            showStatus("Button error: ${e.message}")
        }
    }

    private fun launchApp(appId: String) {
        sendRequest("ssap://system.launcher/launch", JSONObject().put("id", appId))
    }

    override fun onDestroy() {
        try {
            pointerSocket?.close()
            tvSocket?.close()
        } catch (_: Exception) {}
        super.onDestroy()
    }
}
