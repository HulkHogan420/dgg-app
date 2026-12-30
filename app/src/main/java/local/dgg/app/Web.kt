package local.dgg.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.os.Message
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

// Pages of the web inside the app. Android brings the engine (WebView), and the phone keeps it up to date.

/**
 * A page that isn't paused just because it left the screen: whoever made it decides, with onPause and onResume.
 * Otherwise the sound would stop when the screen goes off.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class WebPage(context: Context) : WebView(context) {
    init {
        // Must be said before it is shown: a page that may choose its own height counts as having none, and then
        // everything on it that is as high as the screen, such as the video, can't be seen.
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val testing = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        // Only in test builds. Otherwise a computer could look inside the logged-in pages.
        setWebContentsDebuggingEnabled(testing)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // Take the width a page asks for, as a browser does.
            useWideViewPort = true
            loadWithOverviewMode = true
            // Pages have no business with the phone's files.
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(true)
        }
        setBackgroundColor(android.graphics.Color.BLACK)
    }

    override fun onWindowVisibilityChanged(visibility: Int) = super.onWindowVisibilityChanged(VISIBLE)

    /** Lets go of the page for good. */
    fun end() {
        (parent as? ViewGroup)?.removeView(this)
        destroy()
    }
}

/** What every page of the app has in common: no access to the camera, microphone and so on, and new windows go to [popup]. */
open class PageWindow(private val popup: (url: String) -> Unit) : WebChromeClient() {
    /** Protected video may ask for a key. Nothing else is allowed. */
    override fun onPermissionRequest(request: PermissionRequest) {
        val key = PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
        if (key in request.resources) request.grant(arrayOf(key)) else request.deny()
    }

    /** Android only tells the address of a new window once something loads in it, so give it an empty one to load it in. */
    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, result: Message): Boolean {
        if (!isUserGesture) return false
        val catcher = WebView(view.context)
        val client = object : WebViewClient() {
            private var caught = false
            private var gone = false

            /** Some windows never load anything, so they are also closed after a while. */
            val close = Runnable {
                if (!gone) catcher.destroy()
                gone = true
            }

            /** All pages share one engine. Without an answer here, Android would close the whole app along with it. */
            override fun onRenderProcessGone(window: WebView, detail: RenderProcessGoneDetail): Boolean {
                close.run()
                return true
            }

            override fun shouldOverrideUrlLoading(window: WebView, request: WebResourceRequest): Boolean {
                if (caught) return true
                caught = true
                popup(request.url.toString())
                mainHandler.post(close)
                return true
            }
        }
        catcher.webViewClient = client
        mainHandler.postDelayed(client.close, 30_000)
        (result.obj as WebView.WebViewTransport).webView = catcher
        result.sendToTarget()
        return true
    }

    /** Otherwise Android draws a grey play button of its own over videos that haven't started. */
    override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

    /** Pages write a lot, and it could contain addresses, so it stays out of the phone's log. */
    override fun onConsoleMessage(message: ConsoleMessage) = true
}

/** Forgets the login of the site. Other sites keep theirs. False if something of it is left. */
fun forgetLogin(): Boolean {
    val jar = CookieManager.getInstance()
    fun names() = jar.getCookie(Links.ROOT).orEmpty().split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }
    // Android can't remove the cookies of one site, but it does drop those whose time is over.
    for (name in names()) {
        for (where in listOf("", "; Domain=${Links.DOMAIN}", "; Domain=www.${Links.DOMAIN}")) {
            jar.setCookie(Links.ROOT, "$name=; Path=/; Max-Age=0; Secure$where")
        }
    }
    jar.flush()
    return names().isEmpty()
}
