# DGG for Android: test checklist

[← Back to the main page](../README.md)

A blank result means it has not been tested yet.

Some parts can be tested on a computer, without a phone. Build the app once, then run `tests/run.sh`. It checks saving
chat settings to a made-up site, emote sizes, writing at the cursor, whispers that arrive while a conversation loads, and reconnecting to chat. The last one needs Chromium or Chrome.

Checked on a Pixel 8 Pro, Android 17, on 2026-12-24.

On 2026-12-29 the app moved to the phone's own browser engine. Checked again since then, on the same phone: logging in, streams,
full screen, the floating video, sound with the screen off, pausing for Spotify, and playing on behind Subscribe and Donate.
The other results are from before.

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
| Android closes the video page | The same stream comes back, with the app open, away or floating | Pass, by closing it on purpose |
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
| Title row | Goes away after 8 seconds; the thin line brings it back; "Keep the title showing" keeps it | Pass |
| Hiding the video | The X shows while nothing plays; chat gets the whole screen, upright and sideways; nothing plays while hidden, also after a restart; the TV button or choosing a stream brings it back | Pass upright, with a live stream and after a restart; sideways is untested |
| Rainbow names | Tier 5 names show every colour, in chat and on their card | Pass in chat; the card is untested |
| Settings, stars, notes and ignoring saved to the site | Only what changed is different there | Pass on the laptop with a made-up site, also offline and with errors; on a phone, loading them from the site passes |
| Who is in chat, same stream, starred emotes, link previews | | Pass; of the links, only YouTube was tried |
| Ignore from a held message | Their messages go, and they are in You > Ignored | Pass with a made-up person; the Ignored page is untested |
| linkers.ooo and AngelThump | Named properly in Streams, and play with sound | Pass, by typing `linkers/name` and `angelthump/name`. AngelThump took up to 40 seconds on a slow evening. Both float |
| AngelThump buttons | A loading circle shows instead of the big play button, and the controls go 3 seconds after a touch | Pass on the phone with a real stream |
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
| Log out from Profile | Logged out in the app | |
| Reply from a whisper alert | It is sent | The sending part passes with made-up data; not tried from a real alert |
| Add an event to your calendar | Calendar opens with it filled in | |
| Whispers tab | List, conversation, send, refused message | Pass with made-up whispers |
| `/w /r /me /ignore /unignore` | Do what they do on the site | Pass with a made-up connection |
| `/stalk /mentions /showpoll /baninfo /help` | Do what they do on the site | |
| Chat dies without closing, such as leaving Wi-Fi | It reconnects by itself within about two minutes | Pass on the phone, and with a sped-up clock in a browser |
| The same word or emote by several people | Only emotes become one line with a count | Pass |
| Download from the login or profile page | Says that it is downloading, and where it was saved | Not tried on a phone yet |
