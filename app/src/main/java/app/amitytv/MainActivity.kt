package app.amitytv

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private var chooserCb: ValueCallback<Array<Uri>>? = null

    // File picker for "Load M3U file" / "Load guide file"
    private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uris = WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data)
        chooserCb?.onReceiveValue(uris)
        chooserCb = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        web = WebView(this)
        setContentView(web)
        hideBars()

        // Stable https origin => localStorage and IndexedDB (playlist, guide, settings) persist across launches and updates.
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            allowFileAccess = false
            allowContentAccess = true
        }
        web.setBackgroundColor(Color.BLACK)
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        web.addJavascriptInterface(Bridge(), "AmityApp")

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val u = request.url
                if (u.host == HOST) {
                    when (u.path) {
                        "/api/ping" -> return Proxy.text(200, "ok")
                        "/proxy" -> return Proxy.handle(request)
                    }
                }
                return loader.shouldInterceptRequest(u)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                w: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams
            ): Boolean {
                chooserCb?.onReceiveValue(null)
                chooserCb = cb
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                return try {
                    chooser.launch(i); true
                } catch (e: Exception) {
                    chooserCb = null; cb.onReceiveValue(null); false
                }
            }
        }

        // Back button / remote Back goes to the page (closes panels, leaves full screen); it never exits the launcher.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                js("window.amityBack&&amityBack()")
            }
        })

        web.loadUrl("https://$HOST/assets/index.html")
        web.requestFocus()
    }

    private fun js(code: String) = web.post { web.evaluateJavascript(code, null) }

    private fun hideBars() {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.hide(WindowInsetsCompat.Type.systemBars())
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    override fun onStart() { super.onStart(); js("window.amityShown&&amityShown()") }
    override fun onStop() { super.onStop(); js("window.amityHidden&&amityHidden()") }

    // Pressing Home while AmityTV is the launcher: close panels / leave full screen.
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.hasCategory(Intent.CATEGORY_HOME) == true) js("window.amityHome&&amityHome()")
    }

    /** Remote colour keys, guide/info/channel keys and gamepad buttons are mapped to the page's own key names. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val name = when (e.keyCode) {
            KeyEvent.KEYCODE_PROG_RED -> "Red"
            KeyEvent.KEYCODE_PROG_GREEN -> "Green"
            KeyEvent.KEYCODE_PROG_YELLOW -> "Yellow"
            KeyEvent.KEYCODE_PROG_BLUE -> "Blue"
            KeyEvent.KEYCODE_GUIDE -> "Guide"
            KeyEvent.KEYCODE_INFO -> "Info"
            KeyEvent.KEYCODE_CHANNEL_UP -> "ChUp"
            KeyEvent.KEYCODE_CHANNEL_DOWN -> "ChDn"
            KeyEvent.KEYCODE_MENU -> "Menu"
            KeyEvent.KEYCODE_BUTTON_A -> "Enter"
            KeyEvent.KEYCODE_BUTTON_B -> "Back"
            KeyEvent.KEYCODE_BUTTON_X -> "Search"
            KeyEvent.KEYCODE_BUTTON_Y -> "Menu"
            KeyEvent.KEYCODE_BUTTON_L1 -> "PgUp"
            KeyEvent.KEYCODE_BUTTON_R1 -> "PgDn"
            KeyEvent.KEYCODE_BUTTON_L2 -> "Red"
            KeyEvent.KEYCODE_BUTTON_R2 -> "Green"
            KeyEvent.KEYCODE_BUTTON_START -> "Menu"
            KeyEvent.KEYCODE_BUTTON_SELECT -> "Cats"
            else -> null
        } ?: return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) js("window.amityKey&&amityKey('$name')")
        return true
    }

    /** Exposed to the page as window.AmityApp */
    inner class Bridge {
        @JavascriptInterface
        fun listApps(): String {
            val pm = packageManager
            val seen = HashSet<String>()
            val apps = ArrayList<Pair<String, String>>()
            for (cat in listOf(Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER)) {
                val i = Intent(Intent.ACTION_MAIN).addCategory(cat)
                for (ri in pm.queryIntentActivities(i, 0)) {
                    val pkg = ri.activityInfo.packageName
                    if (pkg == packageName || !seen.add(pkg)) continue
                    apps.add(ri.loadLabel(pm).toString() to pkg)
                }
            }
            apps.sortBy { it.first.lowercase() }
            val arr = JSONArray()
            apps.forEach { arr.put(JSONObject().put("n", it.first).put("p", it.second)) }
            return arr.toString()
        }

        @JavascriptInterface
        fun launchApp(pkg: String): Boolean {
            val pm = packageManager
            val i = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg) ?: return false
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runOnUiThread { try { startActivity(i) } catch (e: Exception) {} }
            return true
        }

        @JavascriptInterface
        fun openSystemSettings() = runOnUiThread {
            try { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
        }

        @JavascriptInterface
        fun openHomeSettings() = runOnUiThread {
            try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (e: Exception) { try { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }
        }

        @JavascriptInterface
        fun keepAwake(on: Boolean) = runOnUiThread { web.keepScreenOn = on }
    }

    companion object {
        const val HOST = "appassets.androidplatform.net"
    }
}
