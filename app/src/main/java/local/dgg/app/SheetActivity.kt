package local.dgg.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowInsets
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebResponse

/** One page of the site on top of the app: login, profile, subscribing. Closes itself after a login. */
class SheetActivity : Activity() {
    private val files = Files(this)
    private val session = GeckoSession()
    private lateinit var view: GeckoView
    private lateinit var title: TextView
    private var canGoBack = false
    private val isLogin get() = intent.getBooleanExtra(LOGIN, false)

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
        view = GeckoView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF11141C.toInt())
            addView(bar)
            addView(view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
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

        session.navigationDelegate = Navigation()
        session.contentDelegate = Content()
        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int>? =
                GeckoResult.fromValue(ContentPermission.VALUE_DENY)
        }
        session.promptDelegate = Prompts(this, files)
        session.open((application as App).runtime)
        view.setSession(session)
        session.loadUri(intent.getStringExtra(URL) ?: Links.ROOT)
    }

    override fun onStart() {
        super.onStart()
        (application as App).screens++
    }

    override fun onStop() {
        (application as App).screens--
        super.onStop()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) = files.onResult(requestCode, data)

    @Deprecated("Enough for a plain screen like this one")
    override fun onBackPressed() {
        if (canGoBack) session.goBack() else finish()
    }

    override fun onDestroy() {
        files.cleanUp()
        view.releaseSession()
        session.close()
        super.onDestroy()
    }

    private inner class Navigation : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: List<ContentPermission>,
            hasUserGesture: Boolean,
        ) {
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

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            this@SheetActivity.canGoBack = canGoBack
        }

        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? = when (Links.kindOf(request.uri)) {
            Links.Kind.BLOCKED, Links.Kind.OTHER_APP -> GeckoResult.deny()
            else -> GeckoResult.allow()
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            if (Links.kindOf(uri) == Links.Kind.OUTSIDE && !isLogin) {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }
            } else if (Links.kindOf(uri) != Links.Kind.BLOCKED) {
                session.loadUri(uri)
            }
            return null
        }
    }

    private inner class Content : GeckoSession.ContentDelegate {
        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            toast("Downloading")
            files.save(response, ::toast)
        }

        private fun toast(text: String) = Toast.makeText(this@SheetActivity, text, Toast.LENGTH_LONG).show()

        override fun onCloseRequest(session: GeckoSession) = finish()
        override fun onCrash(session: GeckoSession) = finish()
        override fun onKill(session: GeckoSession) = finish()
    }

    companion object {
        private const val URL = "url"
        private const val LOGIN = "login"

        fun intent(context: Context, url: String, login: Boolean = false): Intent =
            Intent(context, SheetActivity::class.java).putExtra(URL, url).putExtra(LOGIN, login)
    }
}
