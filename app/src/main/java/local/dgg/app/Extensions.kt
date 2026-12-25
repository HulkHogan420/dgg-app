package local.dgg.app

import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/** Installs and controls the site helper and Violentmonkey. */
class Extensions(
    private val activity: Activity,
    runtime: GeckoRuntime,
    private val isCompact: () -> Boolean,
    private val isPip: () -> Boolean,
    private val openTab: (GeckoSession) -> Unit,
    private val closeTab: (GeckoSession) -> Unit,
    private val openMenu: (GeckoSession) -> Unit,
    private val onHomeMissing: () -> Unit,
) {
    private val controller: WebExtensionController = runtime.webExtensionController
    private val sessions = LinkedHashSet<GeckoSession>()
    private var helper: WebExtension? = null

    /** What the app has told one page to show. */
    private class Layout(val port: WebExtension.Port, val compact: Boolean) {
        var controls = false
        var pip = false

        fun send() = port.postMessage(JSONObject().put("showControls", controls).put("pip", pip))
    }

    private val layouts = HashMap<GeckoSession, Layout>()

    /** Connections to the chat frame inside a page. */
    private val chats = HashMap<GeckoSession, WebExtension.Port>()

    /**
     * After the app starts, "Remember Me" logs you in while the page is already loading, and chat
     * connects too early to notice. So chat is loaded a second time, once per app start.
     */
    private var chatReconnected = false

    /** True if the page uses the compact layout, which hides the site's controls in landscape. */
    fun canToggleControls(session: GeckoSession) = layouts[session]?.compact == true

    fun controlsShown(session: GeckoSession) = layouts[session]?.controls == true

    fun toggleControls(session: GeckoSession) {
        val layout = layouts[session] ?: return
        layout.controls = !layout.controls
        layout.send()
    }

    /** Shows only the page's video, for picture-in-picture, or the normal page again. */
    fun setPip(session: GeckoSession, on: Boolean) {
        // Chat then sends its whisper and mention alerts, as it does when the app is off screen.
        chats[session]?.postMessage(JSONObject().put("pip", on))
        val layout = layouts[session] ?: return
        layout.pip = on
        layout.send()
    }

    /** Violentmonkey's toolbar button. Clicking it opens the script menu. */
    private var menuAction: WebExtension.Action? = null

    var violentmonkey: WebExtension? = null
        private set

    val scriptsOn: Boolean get() = violentmonkey?.metaData?.enabled == true

    private val messages = object : WebExtension.MessageDelegate {
        override fun onMessage(
            nativeApp: String,
            message: Any,
            sender: WebExtension.MessageSender,
        ): GeckoResult<Any>? {
            val json = message as? JSONObject ?: return null
            when (json.optString("type")) {
                "hello" -> {
                    EventLog.add("Helper loaded in ${json.optString("frame")} ${json.optString("path")}")
                    val settings = JSONObject().put("compact", isCompact()).put("homePath", Uri.parse(Links.HOME).path)
                    if (json.optString("frame") == "frame" && json.optString("path").contains("/chat") && !chatReconnected) {
                        chatReconnected = true
                        settings.put("reconnectChat", true)
                    }
                    // Replies can't be JSON objects, only simple values, so send text.
                    return GeckoResult.fromValue<Any>(settings.toString())
                }
                "homeMissing" -> onHomeMissing()
                "log" -> EventLog.add(json.optString("text"))
                "warning" -> EventLog.add("Helper warning: ${json.optString("text")}")
            }
            return null
        }

        // Pages and their chat frame connect once loaded. Their first message says which they are.
        override fun onConnect(port: WebExtension.Port) {
            val session = port.sender.session ?: return
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                    val json = message as? JSONObject ?: return
                    if (json.optString("frame") == "chat") {
                        chats[session] = port
                    } else {
                        layouts[session] = Layout(port, json.optBoolean("compact"))
                    }
                    if (isPip()) setPip(session, true)
                }

                override fun onDisconnect(port: WebExtension.Port) {
                    // After a reload, the new page may connect before the old one disconnects.
                    if (layouts[session]?.port === port) layouts -= session
                    if (chats[session] === port) chats -= session
                }
            })
        }
    }

    private val tabs = object : WebExtension.TabDelegate {
        override fun onNewTab(
            source: WebExtension,
            createDetails: WebExtension.CreateTabDetails,
        ): GeckoResult<GeckoSession>? {
            // GeckoView opens the session itself, so it must be returned unopened.
            val session = GeckoSession()
            openTab(session)
            return GeckoResult.fromValue(session)
        }

        override fun onOpenOptionsPage(source: WebExtension) = openOptions()
    }

    private val sessionTabs = object : WebExtension.SessionTabDelegate {
        override fun onCloseTab(source: WebExtension?, session: GeckoSession): GeckoResult<AllowOrDeny> {
            closeTab(session)
            return GeckoResult.allow()
        }

        override fun onUpdateTab(
            extension: WebExtension,
            session: GeckoSession,
            details: WebExtension.UpdateTabDetails,
        ): GeckoResult<AllowOrDeny> = GeckoResult.allow()
    }

    private val actions = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            // A null session means the default button, which acts on the active page.
            if (session == null) menuAction = action
        }

        override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action) = newMenu()

        override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action) = newMenu()

        /** Unlike a new tab, a menu page must already be open when it is handed back. */
        private fun newMenu(): GeckoResult<GeckoSession> {
            val session = GeckoSession()
            openMenu(session)
            session.open((activity.application as App).runtime)
            return GeckoResult.fromValue(session)
        }
    }

    init {
        controller.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse>? {
                val result = GeckoResult<WebExtension.PermissionPromptResponse>()
                ask("Install ${extension.metaData.name}?", describe(permissions, origins)) { yes ->
                    result.complete(WebExtension.PermissionPromptResponse(yes, false, false))
                }
                return result
            }

            override fun onUpdatePrompt(
                extension: WebExtension,
                newPermissions: Array<out String>,
                newOrigins: Array<out String>,
                newDataCollectionPermissions: Array<out String>,
            ) = allowOrDeny("${extension.metaData.name} update wants more access", newPermissions, newOrigins)

            override fun onOptionalPrompt(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>,
            ) = allowOrDeny("${extension.metaData.name} asks for access", permissions, origins)
        })
    }

    /** Loads the helper and finds an existing Violentmonkey install, then calls [ready] either way. */
    fun start(ready: () -> Unit) {
        controller.ensureBuiltIn("resource://android/assets/helper/", HELPER_ID).accept(
            { ext ->
                helper = ext
                sessions.forEach(::attach)
                EventLog.add("Site helper ready")
                findViolentmonkey(ready)
            },
            { error ->
                EventLog.add("Site helper FAILED: $error")
                findViolentmonkey(ready)
            },
        )
    }

    private fun findViolentmonkey(done: () -> Unit) {
        controller.list().accept(
            { list ->
                list?.firstOrNull { it.id == VIOLENTMONKEY_ID }?.let(::useViolentmonkey)
                EventLog.add("Violentmonkey: " + if (violentmonkey == null) "not installed" else if (scriptsOn) "on" else "off")
                done()
            },
            { error ->
                EventLog.add("Listing extensions FAILED: $error")
                done()
            },
        )
    }

    /** Call for every session, before it is opened. */
    fun register(session: GeckoSession) {
        sessions += session
        attach(session)
    }

    fun unregister(session: GeckoSession) {
        sessions -= session
        layouts -= session
        chats -= session
    }

    fun setActive(session: GeckoSession, active: Boolean) = controller.setTabActive(session, active)

    private fun attach(session: GeckoSession) {
        helper?.let { session.webExtensionController.setMessageDelegate(it, messages, "dgg") }
        violentmonkey?.let { session.webExtensionController.setTabDelegate(it, sessionTabs) }
    }

    private fun useViolentmonkey(ext: WebExtension) {
        violentmonkey = ext
        ext.setTabDelegate(tabs)
        ext.setActionDelegate(actions)
        sessions.forEach(::attach)
    }

    fun installViolentmonkey(done: (String) -> Unit) {
        controller.install(VIOLENTMONKEY_URL, WebExtensionController.INSTALLATION_METHOD_MANAGER).accept(
            { ext ->
                ext?.let(::useViolentmonkey)
                report("Violentmonkey installed", done)
            },
            { error -> report("Install failed: $error", done) },
        )
    }

    fun updateViolentmonkey(done: (String) -> Unit) {
        val ext = violentmonkey ?: return done("Violentmonkey isn't installed")
        controller.update(ext).accept(
            { updated ->
                updated?.let(::useViolentmonkey)
                report(if (updated == null) "Already up to date" else "Violentmonkey updated", done)
            },
            { error -> report("Update failed: $error", done) },
        )
    }

    /** Turns the whole script manager on or off. This is the recovery switch for broken scripts. */
    fun setScripts(on: Boolean, done: (String) -> Unit) {
        val ext = violentmonkey ?: return done("Violentmonkey isn't installed")
        val source = WebExtensionController.EnableSource.USER
        if (!on) menuAction = null
        val change = if (on) controller.enable(ext, source) else controller.disable(ext, source)
        change.accept(
            { updated ->
                updated?.let(::useViolentmonkey)
                report(if (on) "Scripts on" else "All scripts off", done)
            },
            { error -> report("Couldn't change scripts: $error", done) },
        )
    }

    /** Opens Violentmonkey's menu for the page on screen. Returns false if it isn't ready yet. */
    fun openScriptMenu(): Boolean {
        val action = menuAction ?: return false
        action.click()
        return true
    }

    fun openOptions() {
        val url = violentmonkey?.metaData?.optionsPageUrl ?: return EventLog.add("No options page found")
        val session = GeckoSession()
        openTab(session)
        session.open((activity.application as App).runtime)
        session.loadUri(url)
    }

    private fun report(text: String, done: (String) -> Unit) {
        EventLog.add(text)
        done(text)
    }

    private fun allowOrDeny(
        title: String,
        permissions: Array<out String>,
        origins: Array<out String>,
    ): GeckoResult<AllowOrDeny> {
        val result = GeckoResult<AllowOrDeny>()
        ask(title, describe(permissions, origins)) { yes ->
            result.complete(if (yes) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
        }
        return result
    }

    private fun describe(permissions: Array<out String>, origins: Array<out String>) =
        "It will be able to use:\n\n" + (permissions.toList() + origins.toList()).joinToString("\n") { "• $it" }

    private fun ask(title: String, text: String, answer: (Boolean) -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton("Allow") { _, _ -> answer(true) }
            .setNegativeButton("Cancel") { _, _ -> answer(false) }
            .setOnCancelListener { answer(false) }
            .show()
    }

    companion object {
        const val HELPER_ID = "helper@dgg.local"
        const val VIOLENTMONKEY_ID = "{aecec67f-0d10-4fa7-b7c7-609a2db280cf}"
        /** Always the newest release. */
        const val VIOLENTMONKEY_URL =
            "https://addons.mozilla.org/firefox/downloads/latest/violentmonkey/latest.xpi"
    }
}
