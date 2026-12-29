package com.indra.wifimanager

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.security.SecureRandom

class MainActivity : AppCompatActivity() {

    private val defaultRouterIp = "http://192.168.1.1"
    private val defaultSsid24 = "fh_8b4538"
    private val defaultSsid5 = "fh_8b4538_5G"
    private val defaultWifiKey = "wlanu7a2nh"
    private val defaultAdminUser = "user"
    private val defaultAdminPass = "user1234"

    private var activeBand = "24"

    private lateinit var panelControl: View
    private lateinit var panelWeb: View
    private lateinit var webView: WebView
    private lateinit var etSsid: EditText
    private lateinit var etPassword: EditText
    private lateinit var etAdminUser: EditText
    private lateinit var etAdminPass: EditText
    private lateinit var ivQrCode: ImageView

    private val prefs by lazy {
        getSharedPreferences("hg6045f3_prefs", Context.MODE_PRIVATE)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        panelControl = findViewById(R.id.panelControl)
        panelWeb = findViewById(R.id.panelWeb)
        webView = findViewById(R.id.webViewRouter)
        etSsid = findViewById(R.id.etSsid)
        etPassword = findViewById(R.id.etPassword)
        etAdminUser = findViewById(R.id.etAdminUser)
        etAdminPass = findViewById(R.id.etAdminPass)
        ivQrCode = findViewById(R.id.ivQrCode)

        // Setup WebView untuk panel FiberHome HG6045F3
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = true
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                injectAutoFillLogin()
            }
        }

        etAdminUser.setText(prefs.getString("admin_user", defaultAdminUser))
        etAdminPass.setText(prefs.getString("admin_pass", defaultAdminPass))
        loadBand("24")

        findViewById<Button>(R.id.btnBand24).setOnClickListener { loadBand("24") }
        findViewById<Button>(R.id.btnBand5).setOnClickListener { loadBand("5") }

        findViewById<Button>(R.id.btnGenerate).setOnClickListener {
            etPassword.setText(generateStrongPassword(12))
        }

        findViewById<Button>(R.id.btnCopy).setOnClickListener { copyPassword() }
        findViewById<Button>(R.id.btnCopyNewPass).setOnClickListener { copyPassword() }

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            val ssid = etSsid.text.toString().trim()
            val pass = etPassword.text.toString().trim()
            if (ssid.isEmpty() || pass.length < 8) {
                toast("SSID wajib diisi & sandi minimal 8 karakter")
                return@setOnClickListener
            }
            prefs.edit()
                .putString("ssid_$activeBand", ssid)
                .putString("pass_$activeBand", pass)
                .putString("admin_user", etAdminUser.text.toString().trim().ifEmpty { defaultAdminUser })
                .putString("admin_pass", etAdminPass.text.toString().trim().ifEmpty { defaultAdminPass })
                .apply()
            renderWifiQr(ssid, pass)
            toast("Profil ${if (activeBand == "24") "2.4 GHz" else "5 GHz"} disimpan")
        }

        findViewById<Button>(R.id.btnOpenRouter).setOnClickListener {
            panelControl.visibility = View.GONE
            panelWeb.visibility = View.VISIBLE
            webView.loadUrl(defaultRouterIp)
        }

        findViewById<Button>(R.id.btnBackControl).setOnClickListener {
            panelWeb.visibility = View.GONE
            panelControl.visibility = View.VISIBLE
        }

        findViewById<Button>(R.id.btnAutoFill).setOnClickListener {
            injectAutoFillLogin()
            toast("Mencoba mengisi login...")
        }
    }

    private fun loadBand(band: String) {
        activeBand = band
        val fallbackSsid = if (band == "24") defaultSsid24 else defaultSsid5
        val ssid = prefs.getString("ssid_$band", fallbackSsid) ?: fallbackSsid
        val pass = prefs.getString("pass_$band", defaultWifiKey) ?: defaultWifiKey
        etSsid.setText(ssid)
        etPassword.setText(pass)
        renderWifiQr(ssid, pass)
    }

    private fun injectAutoFillLogin() {
        val user = etAdminUser.text.toString().replace("'", "\\'")
        val pass = etAdminPass.text.toString().replace("'", "\\'")
        val js = """
            (function() {
                var u = document.querySelector('input[type="text"], #UserName, #username, input[name*="user" i]');
                var p = document.querySelector('input[type="password"], #Password, #password, input[name*="pass" i]');
                if (u && p) {
                    u.value = '$user';
                    p.value = '$pass';
                }
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun copyPassword() {
        val pass = etPassword.text.toString()
        if (pass.isEmpty()) {
            toast("Sandi masih kosong")
            return
        }
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("WiFi Password", pass))
        toast("Sandi disalin ke clipboard")
    }

    private fun generateStrongPassword(length: Int): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789@#%&*"
        val rnd = SecureRandom()
        return (1..length).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
    }

    private fun renderWifiQr(ssid: String, password: String) {
        val payload = "WIFI:T:WPA;S:${escapeQr(ssid)};P:${escapeQr(password)};;"
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 512, 512)
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.RGB_565)
        for (x in 0 until 512) {
            for (y in 0 until 512) {
                bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        ivQrCode.setImageBitmap(bmp)
    }

    private fun escapeQr(v: String): String =
        v.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:")

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
