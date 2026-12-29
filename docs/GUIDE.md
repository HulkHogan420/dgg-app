# DGG for Android: full guide

[← Back to the main page](../README.md)

- [Build and install](#build-and-install)
- [Website view](#website-view)
- [What keeps working when the site changes](#what-keeps-working-when-the-site-changes)
- [Known limits](#known-limits)
- [Where things are](#where-things-are)

If something fails, look in **You > App log**. What has been tested is in [the test checklist](TESTING.md).

## Build and install

1. On the phone, turn on Developer options and USB debugging, then plug it in and accept the prompt.
2. On the laptop, run:

       ./build.sh install

The first run downloads Gradle, GeckoView and, if needed, the Android SDK. It needs JDK 17+.
Requires a 64-bit ARM phone on Android 11 or newer.

Back up `~/.android/debug.keystore`. Updates must be signed with the same key, or you will have
to uninstall first and lose your login and scripts.

## Website view

The older version of the app, which shows the whole site and runs userscripts. It is under **You > Website view**.

### The DGG button

Drag it anywhere. Tap it for reload, scripts, layout and the log.

### Set up scripts

1. DGG button > Install Violentmonkey > Allow.
2. DGG button > Violentmonkey settings > Settings > Blacklist. Add these lines before
   installing any scripts, so none can run on your Discord login:

       *://discord.com/*
       *://*.discord.com/*

3. In Violentmonkey settings, choose + > New, paste in `test-scripts/1-frame-test.user.js`, save.

Add any other login or payment site you use to the Violentmonkey blacklist too, if you run scripts
that match every website.

## What keeps working when the site changes

Emotes, badges, name colours, streams and videos are lists the app gets from the site each time it
starts, so new ones appear by themselves. These parts depend on how the site works today:

| Our part | If the site changes it |
|---|---|
| Chat message format | Unknown kinds of message are skipped; a big change needs an app update |
| Emote and badge list addresses | The last saved lists are used |
| Live stream list address | Streams stays empty; chat still works |
| Video box on `/bigscreen` | The biggest player on the page is used instead |
| Domain `destiny.gg` (`Links.kt`, helper manifest) | A new domain needs an app update |
| Compact layout (Website view) | Turns itself off; the site's own mobile layout shows |
| Live status address, for go-live alerts | You get an alert saying the check is broken |

## Known limits

- Alerts need Android's permission. Turn one on in You > Alerts and choose Allow.
- Chat settings, starred emotes, highlights, ignored people and notes are your own ones from the site, and changes are saved there.
  Without a connection they wait on the phone and are saved later.
- The site saves all settings at once. If destiny.gg has been open in a browser for a while and you change a setting there,
  it can undo something you just changed in the app. Reload that page first.
- Text size, whispers in chat, moving emotes, banned messages, the title, hiding the video and the settings for a phone on its side are only for the phone.
- Link previews load only when you tap a link. YouTube, X and well-known picture sites have one; other sites need
  "Preview pictures from any website" in Chat settings. Posts on X are looked up through fxtwitter.com, as on the site.
- Search covers what was said since the app connected, up to 3,000 messages.
- A stream that stops and starts again within 30 minutes counts as the same one, so there is no second alert.
- Gifts, Donations, Subscription and editing your details open the site's own pages.
- Opening a conversation marks it as read, as on the site.
- No moderator tools, such as muting or starting polls. Use Website view.
- Whisper and mention alerts need the app running in the background. Swiping it away, a force-stop
  or a reboot disconnects chat until you open the app again.
- Go-live checks survive swiping away and reboots, but not a force-stop. Battery saver can delay them.
- With You > Keep the sound on turned off, video pauses when the app leaves the screen, unless it is floating.
- Website view always pauses when it leaves the screen, unless it is floating.
- The first stream after opening the app may need one tap on play before it can float.
- Discord passkeys may not work. Use a password with an authenticator code.
- In Website view, landscape hides the site menu and the row with Change Platform. DGG button > Show site controls
  brings them back.

## Where things are

- `App.kt`: what lasts as long as the app itself: the browser engine and the log
- `HomeActivity.kt`: the main screen's link to Android: floating video, fullscreen, settings
- `Screens.kt`: colours, tabs, and the phone, sideways and tablet layouts. `Motion.kt`: animations
- `StreamsScreen.kt`: Streams. `YouScreen.kt`: You, profile and settings
- `Settings.kt`, `SettingsSync.kt`, `SiteCopy.kt`: chat settings and saving them to the site
- `PeopleScreen.kt`: who is in chat. `Preview.kt`: what is behind a link
- `ChatScreen.kt`: chat, message box, emote picker
- `ChatParts.kt`: polls, donations, user card, swipe to reply. `WhispersScreen.kt`: whispers and mentions
- `Inbox.kt`: loads and keeps whispers and mentions
- `Chat.kt`: understands chat messages. `ChatModel.kt`: what chat is made of, such as messages and polls
- `Tv.kt`, `TvLink.kt`, `TvDialog.kt`: sending streams to a PS5. `Streams.kt`: stream lists and pasted links
- `Drafts.kt`: puts emotes and names in at the cursor. `Whisper.kt`: keeps whispers that arrive while a conversation loads
- `res/values/strings.xml`: the app's name. `res/drawable/ic_launcher_*.xml`: its icon
- `Site.kt`: the hidden site page that plays video and carries chat
- `Images.kt`: emote and badge lists, pictures and their animation
- `Apng.kt`: takes animated PNGs apart, as Android can't play them. `EmoteShape.kt`: reads emote sizes and frames from the site's style
- `SheetActivity.kt`: login, profile and other site pages that open on top
- `MainActivity.kt`: Website view: popup pages, fullscreen, picture-in-picture, debug menu
- `Extensions.kt`: Violentmonkey and the site helper
- `Sound.kt`: taking turns with other apps' sound, and playing in the background
- `Words.kt`: finds links and names in messages
- `Alerts.kt`: notifications, their settings and replies
- `LiveCheck.kt`: the 15-minute go-live check
- `Updates.kt`: finding out about newer versions. It only says so, and never downloads anything
- `ChatService.kt`: keeps chat connected in the background
- `Links.kt`: site addresses and link types
- `Files.kt`: uploads and downloads
- `Prompts.kt`: dialogs and dropdowns
- `assets/helper/`: runs inside the site: compact layout, video only view, chat and stream data.
  `angelthump.js` runs in AngelThump's player and clears its buttons sooner. Raise `version` in its manifest after
  every change, or the app keeps using the old copy.
- `tests/`: tests that run on a computer, with `tests/run.sh`
- `src/demo/`: made-up chat events for testing, only built with `-Pdemo`. Once one has played, nothing is sent to
  the site until the app restarts. Install the normal build afterwards.
