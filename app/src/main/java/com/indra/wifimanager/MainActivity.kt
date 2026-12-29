package com.indra.wifimanager

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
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

    // State untuk proses ganti sandi otomatis di belakang layar
    private val handler = Handler(Looper.getMainLooper())
    private var isAutoUpdating = false
    private var autoStep = 0 // 0=idle, 1=login, 2=open network, 3=open advanced, 4=apply password
    private var autoRetryCount = 0
    private var targetSsid = ""
    private var targetPass = ""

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

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = true
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (isAutoUpdating) {
                    handler.postDelayed({ runAutoStep() }, 700)
                }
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
            val adminUser = etAdminUser.text.toString().trim().ifEmpty { defaultAdminUser }
            val adminPass = etAdminPass.text.toString().trim().ifEmpty { defaultAdminPass }

            if (ssid.isEmpty() || pass.length < 8) {
                toast("SSID wajib diisi & sandi minimal 8 karakter")
                return@setOnClickListener
            }

            prefs.edit()
                .putString("ssid_$activeBand", ssid)
                .putString("pass_$activeBand", pass)
                .putString("admin_user", adminUser)
                .putString("admin_pass", adminPass)
                .apply()

            renderWifiQr(ssid, pass)
            startAutoChangeOnRouter(ssid, pass)
        }

        findViewById<Button>(R.id.btnOpenRouter).setOnClickListener {
            isAutoUpdating = false
            autoStep = 0
            panelControl.visibility = View.GONE
            panelWeb.visibility = View.VISIBLE
            webView.loadUrl(defaultRouterIp)
        }

        findViewById<Button>(R.id.btnBackControl).setOnClickListener {
            panelWeb.visibility = View.GONE
            panelControl.visibility = View.VISIBLE
        }

        findViewById<Button>(R.id.btnAutoFill).setOnClickListener {
            injectAutoFillLogin(submit = false)
            toast("Mengisi username & password...")
        }
    }

    private fun startAutoChangeOnRouter(ssid: String, pass: String) {
        targetSsid = ssid
        targetPass = pass
        isAutoUpdating = true
        autoStep = 1
        autoRetryCount = 0

        toast("Menghubungkan ke router (${if (activeBand == "24") "2.4 GHz" else "5 GHz"})...")
        webView.loadUrl(defaultRouterIp)
    }

    private fun runAutoStep() {
        if (!isAutoUpdating) return

        when (autoStep) {
            1 -> {
                // Coba login otomatis jika masih di halaman login, atau langsung lanjut jika sudah masuk
                injectAutoFillLogin(submit = true) { result ->
                    val status = result.replace("\"", "")
                    when (status) {
                        "SUBMITTED" -> {
                            autoStep = 2
                            autoRetryCount = 0
                            toast("Login ke router...")
                            handler.postDelayed({ runAutoStep() }, 1800)
                        }
                        "ALREADY_IN" -> {
                            autoStep = 2
                            autoRetryCount = 0
                            runAutoStep()
                        }
                        else -> retryOrFail("Halaman login router tidak ditemukan")
                    }
                }
            }
            2 -> {
                // Klik tab Network
                val js = """
                    (function() {
                        function getDocs(win, arr) {
                            try {
                                arr.push(win.document);
                                for (var i = 0; i < win.frames.length; i++) {
                                    getDocs(win.frames[i], arr);
                                }
                            } catch (e) {}
                            return arr;
                        }
                        var docs = getDocs(window, []);
                        for (var d = 0; d < docs.length; d++) {
                            var els = docs[d].querySelectorAll('a, li, td, div, span');
                            for (var i = 0; i < els.length; i++) {
                                var txt = (els[i].textContent || '').trim();
                                if (txt === 'Network' && els[i].children.length === 0) {
                                    els[i].click();
                                    return 'CLICKED';
                                }
                            }
                        }
                        return 'WAIT';
                    })();
                """.trimIndent()

                webView.evaluateJavascript(js) { res ->
                    if (res.contains("CLICKED")) {
                        autoStep = 3
                        autoRetryCount = 0
                        toast("Membuka menu Network...")
                        handler.postDelayed({ runAutoStep() }, 1500)
                    } else {
                        retryOrFail("Menu Network belum siap")
                    }
                }
            }
            3 -> {
                // Klik 2.4G Advanced atau 5G Advanced
                val menuName = if (activeBand == "24") "2.4G Advanced" else "5G Advanced"
                val js = """
                    (function() {
                        function getDocs(win, arr) {
                            try {
                                arr.push(win.document);
                                for (var i = 0; i < win.frames.length; i++) {
                                    getDocs(win.frames[i], arr);
                                }
                            } catch (e) {}
                            return arr;
                        }
                        var docs = getDocs(window, []);
                        for (var d = 0; d < docs.length; d++) {
                            var els = docs[d].querySelectorAll('a, li, td, div, span');
                            for (var i = 0; i < els.length; i++) {
                                var txt = (els[i].textContent || '').trim();
                                if (txt === '$menuName' && els[i].children.length === 0) {
                                    els[i].click();
                                    return 'CLICKED';
                                }
                            }
                        }
                        return 'WAIT';
                    })();
                """.trimIndent()

                webView.evaluateJavascript(js) { res ->
                    if (res.contains("CLICKED")) {
                        autoStep = 4
                        autoRetryCount = 0
                        toast("Membuka $menuName...")
                        handler.postDelayed({ runAutoStep() }, 1500)
                    } else {
                        retryOrFail("Menu $menuName belum ditemukan")
                    }
                }
            }
            4 -> {
                // Pastikan SSID Choice = 1, isi Passphrase (dan SSID jika ada), lalu klik Apply
                val safePass = escapeJs(targetPass)
                val safeSsid = escapeJs(targetSsid)
                val js = """
                    (function() {
                        function getDocs(win, arr) {
                            try {
                                arr.push(win.document);
                                for (var i = 0; i < win.frames.length; i++) {
                                    getDocs(win.frames[i], arr);
                                }
                            } catch (e) {}
                            return arr;
                        }
                        var docs = getDocs(window, []);
                        for (var d = 0; d < docs.length; d++) {
                            var doc = docs[d];
                            var passInput = doc.querySelector('input[type="password"], input[name*="psk" i], input[name*="pass" i]');
                            var applyBtn = doc.querySelector('input[type="button"][value*="Apply" i], input[type="submit"][value*="Apply" i], button[value*="Apply" i]');
                            if (!applyBtn) {
                                var btns = doc.querySelectorAll('button, input[type="button"], input[type="submit"]');
                                for (var b = 0; b < btns.length; b++) {
                                    var lbl = (btns[b].value || btns[b].textContent || '').trim().toLowerCase();
                                    if (lbl === 'apply' || lbl === 'save') {
                                        applyBtn = btns[b];
                                        break;
                                    }
                                }
                            }

                            if (passInput && applyBtn) {
                                // Isi SSID jika kolomnya ada di halaman ini
                                var ssidInput = doc.querySelector('input[name*="ssid" i], input[id*="ssid" i]');
                                if (ssidInput && ssidInput.type === 'text') {
                                    ssidInput.value = '$safeSsid';
                                    ssidInput.dispatchEvent(new Event('input', { bubbles: true }));
                                    ssidInput.dispatchEvent(new Event('change', { bubbles: true }));
                                }

                                passInput.value = '$safePass';
                                passInput.dispatchEvent(new Event('input', { bubbles: true }));
                                passInput.dispatchEvent(new Event('change', { bubbles: true }));

                                applyBtn.click();
                                return 'APPLIED';
                            }
                        }
                        return 'WAIT';
                    })();
                """.trimIndent()

                webView.evaluateJavascript(js) { res ->
                    if (res.contains("APPLIED")) {
                        isAutoUpdating = false
                        autoStep = 0
                        toast("Berhasil dikirim ke router! Sambungkan ulang WiFi pakai sandi baru.")
                    } else {
                        retryOrFail("Kolom Passphrase/Apply belum ditemukan")
                    }
                }
            }
        }
    }

    private fun retryOrFail(reason: String) {
        if (!isAutoUpdating) return
        autoRetryCount++
        if (autoRetryCount <= 8) {
            handler.postDelayed({ runAutoStep() }, 1000)
        } else {
            isAutoUpdating = false
            autoStep = 0
            toast("Gagal otomatis ($reason). Cek lewat tombol biru.")
        }
    }

    private fun injectAutoFillLogin(submit: Boolean, onDone: ((String) -> Unit)? = null) {
        val user = escapeJs(etAdminUser.text.toString().trim())
        val pass = escapeJs(etAdminPass.text.toString().trim())
        val doSubmit = if (submit) "true" else "false"

        val js = """
            (function() {
                function getDocs(win, arr) {
                    try {
                        arr.push(win.document);
                        for (var i = 0; i < win.frames.length; i++) {
                            getDocs(win.frames[i], arr);
                        }
                    } catch (e) {}
                    return arr;
                }
                var docs = getDocs(window, []);
                for (var d = 0; d < docs.length; d++) {
                    var doc = docs[d];
                    var u = doc.querySelector('#UserName, #username, input[name*="user" i], input[type="text"]');
                    var p = doc.querySelector('#Password, #password, input[name*="pass" i], input[type="password"]');
                    if (u && p) {
                        u.value = '$user';
                        u.dispatchEvent(new Event('input', { bubbles: true }));
                        u.dispatchEvent(new Event('change', { bubbles: true }));
                        p.value = '$pass';
                        p.dispatchEvent(new Event('input', { bubbles: true }));
                        p.dispatchEvent(new Event('change', { bubbles: true }));
                        if ($doSubmit) {
                            var btn = doc.querySelector('#btnLogin, input[type="submit"], input[type="button"][value*="Login" i], button[type="submit"], button');
                            if (btn) {
                                btn.click();
                                return 'SUBMITTED';
                            }
                        }
                        return 'FILLED';
                    }
                    // Jika sudah di dalam dashboard (ada teks Network)
                    if ((doc.body && doc.body.textContent || '').indexOf('Network') !== -1 &&
                        (doc.body && doc.body.textContent || '').indexOf('Status') !== -1) {
                        return 'ALREADY_IN';
                    }
                }
                return 'NOT_FOUND';
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { res ->
            onDone?.invoke(res ?: "NOT_FOUND")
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

    private fun escapeJs(v: String): String =
        v.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "")

    private fun escapeQr(v: String): String =
        v.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:")

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
