package local.dgg.app

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowInsets
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** One page of the site on top of the app: login, profile, subscribing. Closes itself after a login. */
class SheetActivity : Activity() {
    private lateinit var page: WebPage
    private lateinit var title: TextView
    private val app get() = application as App
    private val home get() = app.home?.get()?.takeIf { !it.isDestroyed }
    private val isLogin get() = intent.getBooleanExtra(LOGIN, false)

    /** Where the page waits for files you pick. */
    private var picking: ValueCallback<Array<Uri>>? = null

    /** Builds a bar with a close button and the page under it. The page gets no permissions, such as the camera or alerts. */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density
        title = TextView(this).apply {
            textSize = 16f
            setTextColor(0xFFE9EDF5.toInt())
            isSingleLine = true
        }
        val close = ImageButton(this).apply {
            setImageResource(R.drawable.ic_close)
            background = null
            contentDescription = "Close"
            setOnClickListener { finish() }
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(close, LinearLayout.LayoutParams((52 * dp).toInt(), (52 * dp).toInt()))
            addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        page = WebPage(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF11141C.toInt())
            addView(bar)
            addView(page, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { v, insets ->
                val i = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout(),
                )
                v.setPadding(i.left, i.top, i.right, i.bottom)
                WindowInsets.CONSUMED
            }
        }
        window.setDecorFitsSystemWindows(false)
        setContentView(root)

        page.webViewClient = Navigation()
        page.webChromeClient = Window()
        page.setDownloadListener { url, agent, about, type, _ -> save(url, agent, about, type) }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val script = resources.assets.open("helper/login.js").bufferedReader().use { it.readText() }
            WebViewCompat.addDocumentStartJavaScript(page, script, setOf("https://${Links.DOMAIN}", "https://*.${Links.DOMAIN}"))
        }
        page.loadUrl(intent.getStringExtra(URL) ?: Links.ROOT)
    }

    override fun onStart() {
        super.onStart()
        app.screens++
        page.onResume()
        // The stream goes on behind this page, also when you left the app from here and come back to it.
        home?.site?.shown()
    }

    override fun onStop() {
        app.screens--
        page.onPause()
        home?.site?.hidden()
        super.onStop()
    }

    @Deprecated("Enough for a plain screen like this one")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != PICK) return
        val clip = data?.clipData
        val picked = if (clip != null) List(clip.itemCount) { clip.getItemAt(it).uri } else listOfNotNull(data?.data)
        picking?.onReceiveValue(picked.toTypedArray().ifEmpty { null })
        picking = null
    }

    @Deprecated("Enough for a plain screen like this one")
    override fun onBackPressed() {
        if (page.canGoBack()) page.goBack() else finish()
    }

    override fun onDestroy() {
        // A login that was just made must also be there if the app is closed right away.
        CookieManager.getInstance().flush()
        page.end()
        super.onDestroy()
    }

    /** Saves to the phone's Downloads folder. Android shows how far it is. */
    private fun save(url: String, agent: String?, about: String?, type: String?) {
        if (Uri.parse(url).scheme != "https") return toast("This file can't be downloaded here")
        val name = URLUtil.guessFileName(url, about, type)
        runCatching {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            CookieManager.getInstance().getCookie(url)?.let { request.addRequestHeader("Cookie", it) }
            agent?.let { request.addRequestHeader("User-Agent", it) }
            getSystemService(DownloadManager::class.java).enqueue(request)
        }.onSuccess { toast("Downloading $name") }.onFailure { toast("Download failed: ${it.message}") }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private inner class Navigation : WebViewClient() {
        /** Another page is showing now. */
        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            val uri = Uri.parse(url ?: return)
            // Always show who is asking, so a login page can't pretend to be another site.
            if (uri.host != null) title.text = uri.host
            val path = uri.path.orEmpty()
            val unfinished = path.startsWith("/login") || path.startsWith("/register") || path.startsWith("/auth")
            if (isLogin && Links.isSite(uri.host) && !unfinished) {
                setResult(RESULT_OK)
                finish()
            }
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
            Links.kindOf(request.url.toString()).let { it == Links.Kind.BLOCKED || it == Links.Kind.OTHER_APP }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            finish()
            return true
        }
    }

    private inner class Window : PageWindow(::opened) {
        override fun onCloseWindow(window: WebView) = finish()

        /** Shows Android's file picker. */
        override fun onShowFileChooser(view: WebView, done: ValueCallback<Array<Uri>>, asked: FileChooserParams): Boolean {
            picking?.onReceiveValue(null)
            picking = done
            // Pages ask for types in ways Android doesn't always understand, so allow any file.
            val intent = Intent(Intent.ACTION_GET_CONTENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, asked.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
            if (runCatching { startActivityForResult(intent, PICK) }.isFailure) {
                picking = null
                return false
            }
            return true
        }
    }

    /** The page wants a new window. */
    private fun opened(url: String) {
        val kind = Links.kindOf(url)
        if (kind == Links.Kind.OUTSIDE && !isLogin) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        } else if (kind != Links.Kind.BLOCKED) {
            page.loadUrl(url)
        }
    }

    companion object {
        private const val URL = "url"
        private const val LOGIN = "login"
        private const val PICK = 10

        fun intent(context: Context, url: String, login: Boolean = false): Intent =
            Intent(context, SheetActivity::class.java).putExtra(URL, url).putExtra(LOGIN, login)
    }
}
