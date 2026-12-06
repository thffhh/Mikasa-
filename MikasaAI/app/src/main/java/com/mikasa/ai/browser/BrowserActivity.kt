package com.mikasa.ai.browser

import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Environment
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceError
import android.webkit.PermissionRequest
import android.webkit.GeolocationPermissions
import android.graphics.Bitmap
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.mikasa.ai.R
import com.mikasa.ai.security.SecurePrefs

/** Small in-app browser with HTTPS-first navigation, WebView safe browsing and isolated tabs. */
class BrowserActivity : AppCompatActivity() {
    private data class BrowserTab(val webView: WebView, var title: String, var url: String)

    private lateinit var prefs: SecurePrefs
    private lateinit var address: EditText
    private lateinit var tabStrip: LinearLayout
    private lateinit var browserHost: android.widget.FrameLayout
    private lateinit var progress: TextView
    private val tabs = mutableListOf<BrowserTab>()
    private val gson = Gson()
    private var activeIndex = -1
    private var fileChooserCallback: android.webkit.ValueCallback<Array<Uri>>? = null

    private val fileChooser = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        fileChooserCallback?.onReceiveValue(uri?.let { arrayOf(it) })
        fileChooserCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_browser)
        prefs = SecurePrefs(this)
        address = findViewById(R.id.etBrowserAddress)
        tabStrip = findViewById(R.id.browserTabStrip)
        browserHost = findViewById(R.id.browserHost)
        progress = findViewById(R.id.tvBrowserProgress)

        findViewById<Button>(R.id.btnBrowserBack).setOnClickListener { currentWebView()?.goBack() }
        findViewById<Button>(R.id.btnBrowserForward).setOnClickListener { currentWebView()?.goForward() }
        findViewById<Button>(R.id.btnBrowserReload).setOnClickListener { currentWebView()?.reload() }
        findViewById<Button>(R.id.btnBrowserNewTab).setOnClickListener { newTab(HOME_URL) }
        findViewById<Button>(R.id.btnBrowserBookmark).setOnClickListener { toggleBookmark() }
        findViewById<Button>(R.id.btnBrowserHistory).setOnClickListener { showSavedItems("History", readList(prefs.browserHistoryJson)) }
        findViewById<Button>(R.id.btnBrowserExternal).setOnClickListener { openExternal() }
        findViewById<Button>(R.id.btnBrowserGo).setOnClickListener { navigateAddress() }
        address.setOnEditorActionListener { _, action, event ->
            if (action == EditorInfo.IME_ACTION_GO || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                navigateAddress()
                true
            } else false
        }
        CookieManager.getInstance().setAcceptCookie(true)
        newTab(intent.getStringExtra(EXTRA_URL) ?: HOME_URL)
    }

    private fun newTab(url: String) {
        if (tabs.size >= MAX_TABS) {
            Toast.makeText(this, "Maximum $MAX_TABS tabs open", Toast.LENGTH_SHORT).show()
            return
        }
        val webView = WebView(this)
        webView.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        configure(webView)
        tabs.add(BrowserTab(webView, "New tab", url))
        activateTab(tabs.lastIndex)
        webView.loadUrl(url)
    }

    private fun configure(webView: WebView) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            safeBrowsingEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            userAgentString = WebSettings.getDefaultUserAgent(this@BrowserActivity)
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                return if (uri.scheme.equals("https", true)) {
                    false
                } else {
                    if (uri.scheme.equals("http", true)) {
                        progress.text = "INSECURE HTTP PAGE BLOCKED"
                        return true
                    }
                    if (uri.scheme?.lowercase() in setOf("mailto", "tel", "sms")) openExternalUri(uri)
                    true
                }
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                val index = tabs.indexOfFirst { it.webView === view }
                if (index >= 0) {
                    tabs[index].url = url.orEmpty()
                    if (index == activeIndex) {
                        address.setText(url.orEmpty())
                        progress.text = "LOADING…"
                    }
                    renderTabs()
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                val index = tabs.indexOfFirst { it.webView === view }
                if (index >= 0) {
                    tabs[index].url = url.orEmpty()
                    tabs[index].title = view.title?.takeIf(String::isNotBlank) ?: hostOf(url)
                    if (index == activeIndex) {
                        address.setText(url.orEmpty())
                        progress.text = "READY · ${hostOf(url)}"
                    }
                    rememberHistory(url)
                    renderTabs()
                }
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
                if (view === currentWebView()) progress.text = "TLS CERTIFICATE ERROR · BLOCKED"
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && view === currentWebView()) {
                    progress.text = "PAGE LOAD FAILED · ${error.description}"
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                removeTab(tabs.indexOfFirst { it.webView === view })
                progress.text = "BROWSER TAB RESTARTED AFTER A CRASH"
                return true
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (view === currentWebView() && newProgress < 100) progress.text = "LOADING · $newProgress%"
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                val index = tabs.indexOfFirst { it.webView === view }
                if (index >= 0) {
                    tabs[index].title = title?.takeIf(String::isNotBlank)?.take(40) ?: "Web page"
                    renderTabs()
                }
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: android.webkit.ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                this@BrowserActivity.fileChooserCallback?.onReceiveValue(null)
                this@BrowserActivity.fileChooserCallback = filePathCallback
                return try {
                    fileChooser.launch("*/*")
                    true
                } catch (_: Exception) {
                    this@BrowserActivity.fileChooserCallback = null
                    false
                }
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                request.deny()
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
                callback?.invoke(origin, false, false)
            }
        }
        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            enqueueDownload(url, userAgent, contentDisposition, mimeType)
        })
    }

    private fun activateTab(index: Int) {
        if (index !in tabs.indices) return
        activeIndex = index
        browserHost.removeAllViews()
        val view = tabs[index].webView
        if (view.parent is ViewGroup) (view.parent as ViewGroup).removeView(view)
        browserHost.addView(view)
        address.setText(tabs[index].url)
        renderTabs()
    }

    private fun renderTabs() {
        tabStrip.removeAllViews()
        tabs.forEachIndexed { index, tab ->
            val tabItem = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            tabItem.addView(TextView(this).apply {
                text = (if (index == activeIndex) "● " else "") + tab.title.take(18)
                setTextColor(if (index == activeIndex) 0xFF80D8FF.toInt() else 0xFF9BB5C0.toInt())
                textSize = 12f
                setPadding(dp(10), dp(8), dp(4), dp(8))
                setOnClickListener { activateTab(index) }
            })
            tabItem.addView(TextView(this).apply {
                text = "×"
                setTextColor(0xFF9BB5C0.toInt())
                textSize = 16f
                setPadding(dp(6), dp(6), dp(10), dp(6))
                setOnClickListener { if (tabs.size > 1) removeTab(index) }
            })
            tabStrip.addView(tabItem)
        }
    }

    private fun navigateAddress() {
        val raw = address.text.toString().trim()
        if (raw.isBlank()) return
        val candidate = when {
            raw.startsWith("https://", true) -> raw
            raw.startsWith("http://", true) -> {
                progress.text = "INSECURE HTTP PAGE BLOCKED · USE HTTPS"
                return
            }
            raw.contains(' ') || !raw.contains('.') -> "https://www.google.com/search?q=${Uri.encode(raw)}"
            else -> "https://$raw"
        }
        val uri = runCatching { Uri.parse(candidate) }.getOrNull()
        if (uri == null || uri.host.isNullOrBlank() || !uri.scheme.equals("https", true)) {
            progress.text = "ONLY HTTPS PAGES ARE ALLOWED"
            return
        }
        currentWebView()?.loadUrl(uri.toString())
    }

    private fun toggleBookmark() {
        val url = currentWebView()?.url ?: return
        val bookmarks = readList(prefs.browserBookmarksJson).toMutableList()
        val existed = url in bookmarks
        if (existed) bookmarks.remove(url) else bookmarks.add(0, url)
        prefs.browserBookmarksJson = gson.toJson(bookmarks.distinct().take(100))
        Toast.makeText(this, if (existed) "Bookmark removed" else "Bookmark saved", Toast.LENGTH_SHORT).show()
    }

    private fun showSavedItems(title: String, items: List<String>) {
        if (items.isEmpty()) {
            Toast.makeText(this, "No $title saved", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(items.toTypedArray()) { _, index -> currentWebView()?.loadUrl(items[index]) }
            .setNeutralButton("Clear") { _, _ ->
                if (title == "History") prefs.browserHistoryJson = "[]" else prefs.browserBookmarksJson = "[]"
                Toast.makeText(this, "$title cleared", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun readList(json: String): List<String> = runCatching {
        val type = object : TypeToken<List<String>>() {}.type
        gson.fromJson<List<String>>(json, type).orEmpty()
    }.getOrDefault(emptyList())

    private fun rememberHistory(url: String?) {
        if (url.isNullOrBlank() || !url.startsWith("https://")) return
        prefs.browserHistoryJson = gson.toJson((listOf(url) + readList(prefs.browserHistoryJson)).distinct().take(MAX_HISTORY))
    }

    private fun enqueueDownload(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        if (!url.startsWith("https://", true)) {
            progress.text = "HTTPS DOWNLOADS ONLY"
            return
        }
        try {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                .replace(Regex("[^a-zA-Z0-9._-]"), "_").take(120).ifBlank { "download" }
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription("Downloaded from Mikasa Browser")
                setMimeType(mimeType)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                userAgent?.let { addRequestHeader("User-Agent", it) }
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
            }
            getSystemService(DownloadManager::class.java).enqueue(request)
            progress.text = "DOWNLOAD STARTED · CHECK ANDROID DOWNLOADS"
        } catch (_: Exception) {
            progress.text = "DOWNLOAD COULD NOT START"
        }
    }

    private fun openExternal() {
        currentWebView()?.url?.let { openExternalUri(Uri.parse(it)) }
    }

    private fun openExternalUri(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Exception) {
            Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && currentWebView()?.canGoBack() == true) {
            currentWebView()?.goBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun currentWebView(): WebView? = tabs.getOrNull(activeIndex)?.webView
    private fun hostOf(url: String?): String = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")

    private fun removeTab(index: Int) {
        if (index !in tabs.indices) return
        val tab = tabs.removeAt(index)
        browserHost.removeView(tab.webView)
        tab.webView.stopLoading()
        tab.webView.destroy()
        if (tabs.isEmpty()) {
            activeIndex = -1
            newTab(HOME_URL)
        } else {
            activateTab((index - 1).coerceAtLeast(0).coerceAtMost(tabs.lastIndex))
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        fileChooserCallback?.onReceiveValue(null)
        tabs.forEach { it.webView.stopLoading(); it.webView.destroy() }
        tabs.clear()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "com.mikasa.ai.browser.URL"
        private const val HOME_URL = "https://www.google.com"
        private const val MAX_TABS = 5
        private const val MAX_HISTORY = 100
    }
}

