# DGG

A personal Android app for destiny.gg. Chat, whispers, polls, emotes, badges, the stream list and the account
screen are native. The video players are the site's own, with everything around the picture hidden.
The older version, which shows the whole site and runs userscripts, is under You > Website view.

## Build and install

1. On the phone, turn on Developer options and USB debugging, then plug it in and accept the prompt.
2. On the laptop, run:

       ./build.sh install

The first run downloads Gradle, GeckoView and, if needed, the Android SDK. It needs JDK 17+.
Requires a 64-bit ARM phone on Android 11 or newer.

Back up `~/.android/debug.keystore`. Updates must be signed with the same key, or you will have
to uninstall first and lose your login and scripts.

## The DGG button (Website view)

Drag it anywhere. Tap it for reload, scripts, layout and the log.

## Set up scripts (Website view)

1. DGG button > Install Violentmonkey > Allow.
2. DGG button > Violentmonkey settings > Settings > Blacklist. Add these lines before
   installing any scripts, so none can run on your Discord login:

       *://discord.com/*
       *://*.discord.com/*

3. In Violentmonkey settings, choose + > New, paste in `test-scripts/1-frame-test.user.js`, save.

## Test checklist

Checked on a Pixel 8 Pro, Android 17, on 2026-12-24.

| Test | Pass when | Result |
|---|---|---|
| Open the app | Chat connects by itself, still logged in | Pass, about 8 seconds from fully closed |
| Chat display | Emotes, badges, name colours, combos and pinned message show | Pass |
| Read back in chat | List stays put; "Jump to newest" returns | Pass |
| Long-press a message | Mention, Whisper, About, Copy menu | Menu opens; the choices are untested |
| Swipe a message right | Their name goes in the message box | Pass |
| Tap a name | User card with real details | Pass; older messages and Highlight tested with made-up data |
| Emote picker and suggestions | All emotes show; typing suggests names and emotes | Pass |
| Kick and YouTube | Play with sound; X returns to Destiny | Pass |
| Floating video | Only the video, still playing, after going home | Pass; its play/pause button is untested |
| Sideways | Video left, chat right; a button hides chat; the message box stays visible while typing | Pass |
| Tablet, upright and sideways | Streams in columns; sideways, the stream list sits under the video | Pass in an imitated tablet size on the phone; no real tablet tried |
| Turn the phone during a video | It keeps playing | Pass |
| Animations | Smooth when changing tabs and pages | Half of frames took 7 ms or less, 10% were late |
| Android closes the video page | The same stream comes back, with the app open, away or floating, and in Website view | Pass, by closing it on purpose |
| People in chat | The number follows people joining and leaving | Pass, same as the site's own number |
| Site settings can't be loaded | The last known ones stay in use | Pass with made-up settings |
| Refused message, vote or reply | Only the refused text comes back; a failed reply while floating gives an alert | Pass with made-up errors |
| Sound and other apps | Pauses for a call and carries on after. Pauses for other music and stays paused | Pass with stand-ins for a call and music |
| Leaving the app without floating | Sound keeps playing, with play and pause on the lock screen. Closing the floating video stops it | Pass, in the background with the screen on |
| Sleep timer | Stops the video, and it stays stopped on return | Pass |
| Links in chat | Right address without the full stop or brackets, and a Play button where the app can show it | Pass |
| Search, tappable names and notes | | Pass with made-up messages |
| Send a message or whisper | It appears in chat | |
| Log out, then log in | Login page closes itself and chat reconnects as you | |
| Moving emotes | All animated ones move; tapping a message or a combo plays them again; "Keep emotes moving" works | Pass; 5 of the animated ones were watched on the phone, the 18 animated PNGs were all read on a computer |
| Long pinned message | Opens to be read in full, hides with X, comes back with the pin button | Pass |
| Chat on the left, and its width | The video moves over and keeps playing | Moves over; not tried with a video playing |
| Pop-ups while chat is hidden | Your name, a new poll, and a whisper without its text | Pass with made-up events |
| Tap a mention | Their name goes in the message box | Pass with a made-up mention |
| Twitch | Tap a `#twitch/name` link in chat | |
| Destiny live | LIVE badge; switching platform works | |
| Video fullscreen | Turns sideways; Back leaves it | |
| Whisper and mention alerts | Alert while floating or in another app, none with the app open | Needs notifications allowed first |
| Go-live alert | Within 15 to 30 minutes of going live | |
| Mute, ban, poll, donation, sub messages | Each shows sensibly | Pass with made-up events; no real ones seen yet |
| Vote in a poll | Your choice is marked | Pass with a made-up poll |
| Streams tab | Live streams, events, past streams and videos show | Pass |
| Play a past stream, or a pasted YouTube link | It plays | Pass; other kinds of link were only checked as text |
| Hold a stream | Watch, chat message, open outside, copy | Watch passes; the others are untested |
| Destiny live and hosting cards | Platforms, time, viewers | Pass with made-up data |
| Chat settings | Each changes chat at once, and Undo works | Pass for size, time, badges, NSFW, bad words, links; others untested |
| Profile | Shows your details | Pass |
| Log out from Profile | Logged out in the app and in Website view | |
| Reply from a whisper alert | It is sent | The sending part passes with made-up data; not tried from a real alert |
| Add an event to your calendar | Calendar opens with it filled in | |
| Whispers tab | List, conversation, send, refused message | Pass with made-up whispers |
| `/w /r /me /ignore /unignore` | Do what they do on the site | Pass with a made-up connection |
| `/stalk /mentions /showpoll /baninfo /help` | Do what they do on the site | |
| Website view | Opens with chat logged in | Pass |
| Scripts in Website view | `test-scripts/1-frame-test.user.js` labels PAGE and CHAT; `2-broken.user.js` can be recovered with "Turn all scripts OFF" | |

If something fails, look in You > App log.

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

Add any other login or payment site you use to the Violentmonkey blacklist too, if you run scripts
that match every website.

## Known limits

- Alerts need Android's permission. Turn one on in You > Alerts and choose Allow.
- Chat settings start from the ones on the site. Changes in the app stay on the phone.
- Notes on people start from your tags on the site. Changes in the app stay on the phone.
- Favourite emotes from the site aren't in the app yet. Use Website view.
- Search covers what was said since the app connected, up to 3,000 messages.
- A stream that stops and starts again within 30 minutes counts as the same one, so there is no second alert.
- Gifts, Donations, Subscription and editing your details open the site's own pages.
- Ignoring someone in the app stays on the phone. It does not change your list on the site.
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

- `HomeActivity.kt`: the main screen's link to Android: floating video, fullscreen, settings
- `Screens.kt`: colours, tabs, and the phone, sideways and tablet layouts. `Motion.kt`: animations
- `StreamsScreen.kt`: Streams. `YouScreen.kt`: You, profile and settings
- `ChatScreen.kt`: chat, message box, emote picker
- `ChatParts.kt`: polls, donations, user card, swipe to reply. `WhispersScreen.kt`: whispers and mentions
- `Inbox.kt`: loads and keeps whispers and mentions
- `Chat.kt`: understands chat messages. `Streams.kt`: stream lists and pasted links
- `Settings.kt`: chat settings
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
- `ChatService.kt`: keeps chat connected in the background
- `Links.kt`: site addresses and link types
- `Files.kt`: uploads and downloads
- `Prompts.kt`: dialogs and dropdowns
- `assets/helper/`: runs inside the site: compact layout, video only view, chat and stream data. Raise `version` in its manifest after
  every change, or the app keeps using the old copy.
- `src/demo/`: made-up chat events for testing, only built with `-Pdemo`. Once one has played, nothing is sent to
  the site until the app restarts. Install the normal build afterwards.
