"use strict";
// Runs in the site's pages and in its chat iframe. Everything here is optional: if the site
// changes and a part no longer fits, that part switches itself off and the normal page shows.
// It never reads cookies or login details. For the native screens it passes chat lines between the
// site and the app on this phone, and nowhere else.

const send = (msg) => browser.runtime.sendNativeMessage("dgg", msg).catch(() => null);
const isTop = window === window.top;

const COMPACT_CSS = `
@media (orientation: portrait) and (max-width: 767px) {
  /* Hide the title and badges, but keep the row with Change Platform and Close Embed. */
  #bigscreen #stream-controls .stream-controls__group { display: none !important; }
  /* The site stacks those buttons in a column on phones, which leaves a gap above chat. */
  #bigscreen #stream-controls { padding: 4px 8px !important; }
  #bigscreen #stream-controls > :not(.stream-controls__group) { flex-direction: row !important; }
}
@media (orientation: landscape) and (max-height: 500px) {
  :root:not(.dgg-app-controls) #bigscreen #stream-panel > .header,
  :root:not(.dgg-app-controls) #bigscreen #stream-controls { display: none !important; }
  :root:not(.dgg-app-controls) #bigscreen #stream-wrap { padding: 0 !important; justify-content: center !important; }
  :root:not(.dgg-app-controls) #bigscreen #embed { width: 100% !important; max-width: none !important; margin: 0 !important; }
  /* On short screens the site hides this row itself, so it has to be asked for. */
  :root.dgg-app-controls #bigscreen #stream-controls { display: flex !important; flex-shrink: 0; padding: 4px 8px !important; }
  :root.dgg-app-controls #bigscreen #stream-controls .stream-controls__group { display: none !important; }
  :root.dgg-app-controls #bigscreen #stream-wrap { padding: 0 !important; overflow-y: auto !important; justify-content: flex-start !important; }
}`;

/** True only if the page is still built the way the compact layout expects. */
function compactFits() {
  const needed = ["#stream-panel > .header", "#stream-wrap", "#embed", "#stream-controls .stream-controls__group"];
  if (!needed.every((s) => document.querySelector("#bigscreen " + s))) return false;
  // Never hide buttons in portrait, and never hide the video or chat.
  const groups = [...document.querySelectorAll("#stream-controls .stream-controls__group")];
  const hidden = [...document.querySelectorAll("#stream-panel > .header, #stream-controls")];
  return !groups.some((g) => g.querySelector("button, a, input")) && !hidden.some((h) => h.querySelector("iframe, video"));
}

function applyCompact() {
  if (!compactFits()) return send({ type: "warning", text: "Site layout changed, so the compact layout is off" });
  const style = document.createElement("style");
  style.id = "dgg-app-compact";
  style.textContent = COMPACT_CSS;
  document.head.append(style);
  return true;
}

// Picture-in-picture shrinks the whole app, so for that time only the video may show.
const PIP_CSS = `
[data-dgg-pip="video"] {
  position: fixed !important; inset: 0 !important; z-index: 2147483647 !important;
  width: 100vw !important; height: 100vh !important; max-width: none !important; max-height: none !important;
  margin: 0 !important; padding: 0 !important; background: #000 !important;
}
[data-dgg-pip="video"] iframe { width: 100% !important; height: 100% !important; }
/* Hidden parts must not stick out either: that makes the page wider than the small window. */
[data-dgg-pip="hidden"] { visibility: hidden !important; min-width: 0 !important; max-width: 100% !important; overflow: clip !important; }
[data-dgg-pip="hidden"] * { visibility: hidden !important; }
[data-dgg-pip="parent"] {
  transform: none !important; filter: none !important; contain: none !important;
  min-width: 0 !important; max-width: 100% !important; overflow: clip !important;
}`;

/** The site's video box or, if that was renamed, the biggest frame that isn't chat. */
function findVideo() {
  const box = document.querySelector("#embed");
  if (box) return box;
  const area = (f) => f.clientWidth * f.clientHeight;
  return [...document.querySelectorAll("iframe, video")]
    .filter((f) => !(f.src || "").includes("/chat"))
    .sort((a, b) => area(b) - area(a))[0];
}

function setPip(on) {
  // Frames are only restyled, never moved: moving one would restart the stream.
  document.querySelectorAll("[data-dgg-pip]").forEach((e) => e.removeAttribute("data-dgg-pip"));
  if (!on || document.fullscreenElement) return;
  const video = findVideo();
  if (!video) return;
  if (!document.querySelector("#dgg-app-pip")) {
    const style = document.createElement("style");
    style.id = "dgg-app-pip";
    style.textContent = PIP_CSS;
    document.head.append(style);
  }
  video.setAttribute("data-dgg-pip", "video");
  for (let e = video; e.parentElement && e !== document.body; e = e.parentElement) {
    for (const other of e.parentElement.children) {
      if (other !== e) other.setAttribute("data-dgg-pip", "hidden");
    }
    e.parentElement.setAttribute("data-dgg-pip", "parent");
  }
  setTimeout(() => {
    const box = video.getBoundingClientRect();
    const sizes = [innerWidth, innerHeight, box.width, box.height, visualViewport.width, visualViewport.height];
    send({ type: "log", text: "Floating: page, video, visible = " + sizes.map(Math.round).join(" ") });
  }, 1500);
}

/** Lets the app change the layout without a reload. */
function listen(compact) {
  const port = browser.runtime.connectNative("dgg");
  let pip = false;
  port.onMessage.addListener((msg) => {
    document.documentElement.classList.toggle("dgg-app-controls", msg.showControls === true);
    if (msg.pip !== pip) setPip((pip = msg.pip));
  });
  port.postMessage({ frame: "page", compact });
}

/**
 * Chat only sends whisper and mention alerts while its page is hidden. A floating video counts as
 * visible, so tell chat it is hidden for that time. Undone as soon as the full app is back.
 */
function setChatHidden(on) {
  // wrappedJSObject is the page's own view of the document, which chat's code reads.
  const page = document.wrappedJSObject;
  if (on) {
    const fake = (value) => cloneInto({ configurable: true, get: () => value }, window, { cloneFunctions: true });
    window.wrappedJSObject.Object.defineProperty(page, "visibilityState", fake("hidden"));
    window.wrappedJSObject.Object.defineProperty(page, "hidden", fake(true));
  } else {
    delete page.visibilityState;
    delete page.hidden;
  }
  document.dispatchEvent(new Event("visibilitychange"));
}

function listenInChat() {
  let pip = false;
  const port = browser.runtime.connectNative("dgg");
  port.onMessage.addListener((msg) => {
    if (msg.pip !== pip) setChatHidden((pip = msg.pip));
  });
  port.postMessage({ frame: "chat" });
}

function whenReady(fn) {
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", fn, { once: true });
  } else {
    fn();
  }
}

function whenLoaded(fn) {
  if (document.readyState === "complete") fn();
  else addEventListener("load", fn, { once: true });
}

/**
 * linkers.ooo starts every stream muted, and a muted video can't float or play in the background.
 * Its player takes requests from the page around it, so ask for sound once each time it loads.
 * After that, muting is up to you.
 */
function unmuteLinkers() {
  const asked = new WeakSet();
  document.addEventListener("load", (e) => asked.delete(e.target), true);
  addEventListener("message", (e) => {
    if (e.origin !== "https://linkers.ooo" || e.data?.type !== "linkers:stream-player" || !e.data.ready) return;
    const frame = [...document.querySelectorAll("iframe")].find((f) => f.contentWindow === e.source);
    if (!frame || asked.has(frame)) return;
    asked.add(frame);
    e.source.postMessage({ type: "linkers:stream-command", command: "setMuted", value: false }, e.origin);
  });
}

/**
 * The native app shows only this page's video. Chat and stream lists travel to the app as data,
 * over the same connections the site uses, so the login works the same way.
 */
function startNative() {
  const port = browser.runtime.connectNative("dgg");
  const tell = (event, data) => port.postMessage({ event, data });
  // "content" is the page's own version, so the server sees an ordinary visit to the site.
  const page = typeof content === "object" && content ? content : window;
  let chat = null;
  let failures = 0;
  let timer = 0;
  let checkedLogin = false;

  function connectChat() {
    clearTimeout(timer);
    if (chat) {
      chat.onclose = null;
      chat.close();
    }
    tell("CONNECTING", "");
    chat = new page.WebSocket("wss://chat." + location.hostname.replace(/^www\./, "") + "/ws");
    const stuck = giveUpIfStuck(chat, failures);
    let openedAt = 0;
    const began = Date.now();
    const log = (text) => send({ type: "log", text: `Chat ${text} after ${Date.now() - began} ms` });
    chat.onopen = () => {
      openedAt = heardAt = Date.now();
      log("opened");
    };
    chat.onmessage = (e) => {
      heardAt = Date.now();
      receive(String(e.data));
    };
    chat.onclose = (e) => {
      log(`closed (code ${e.code})`);
      failures = openedAt && Date.now() - openedAt > 30000 ? 0 : failures + 1;
      const wait = 500 + Math.random() * (stuck.quick ? 500 : Math.min(60000, 3000 * 2 ** failures));
      tell("CLOSE", String(Math.round(wait / 1000)));
      timer = setTimeout(connectChat, wait);
    };
  }

  // Switching between Wi-Fi and mobile data can kill a connection without closing it. Chat always
  // says something within a minute or so, if only to check that we're here.
  let heardAt = 0;
  let lookedAt = Date.now();
  setInterval(() => {
    const now = Date.now();
    // The phone slept, so silence means little yet. Give it a moment to catch up.
    if (now - lookedAt > 45000) heardAt = Math.max(heardAt, now - 90000);
    lookedAt = now;
    if (!chat || chat.readyState !== 1 || now - heardAt < 120000) return;
    send({ type: "log", text: "Chat went silent, so connecting again" });
    connectChat();
    // The list of streams was on the same network. Closing it makes the usual retry happen.
    if (streams) streams.close();
  }, 15000);

  function receive(line) {
    const name = line.split(" ", 1)[0];
    const data = line.slice(name.length + 1);
    if (name === "PING") return chat.send("PONG " + data);
    // Thousands of people come and go. The app only needs the list of names, then how many there are.
    if (name === "JOIN" || name === "QUIT" || name === "USERSDELTA") return countPeople(name, JSON.parse(data));
    if (name === "NAMES") {
      const { users, connectioncount } = JSON.parse(data);
      people = new Map();
      users.forEach(remember);
      return tell(name, JSON.stringify({ connectioncount, nicks: users.map((u) => u.nick) }));
    }
    if (name === "UPDATEUSER" && people.has(JSON.parse(data).nick.toLowerCase())) remember(JSON.parse(data));
    if (name === "ME" && data === "null" && !checkedLogin) checkLogin();
    tell(name, data);
  }

  /** Everyone in chat by lower case name, with only what the list of people shows. */
  let people = new Map();
  const remember = ({ nick, features, watching }) => people.set(nick.toLowerCase(), { nick, features, watching });
  let countTimer = 0;
  function countPeople(name, data) {
    const added = name === "JOIN" ? [data] : data.users || data.added || [];
    const removed = name === "QUIT" ? [data] : data.removed || [];
    added.forEach(remember);
    removed.forEach((u) => people.delete(u.nick.toLowerCase()));
    // At most every few seconds, so a busy chat doesn't redraw the title all the time.
    countTimer = countTimer || setTimeout(() => {
      countTimer = 0;
      if (chat.readyState === 1) tell("PEOPLE", String(people.size));
    }, 3000);
  }

  /** Right after the app starts, "Remember Me" may log you in just after chat connected. */
  async function checkLogin() {
    checkedLogin = true;
    await new Promise((r) => setTimeout(r, 1000));
    const me = await page.fetch("/api/chat/me", { credentials: "include" }).catch(() => null);
    if (me && me.ok) connectChat();
  }

  /**
   * Now and then a connection never opens. Closing it makes the usual retry happen, and quickly the first few
   * times, as sooner or later one works. Later tries get longer, to leave room for slow mobile data.
   */
  function giveUpIfStuck(socket, failures) {
    const stuck = { quick: false };
    setTimeout(() => {
      if (socket.readyState !== 0) return;
      stuck.quick = failures < 6;
      socket.close();
    }, [3000, 3000, 6000][failures] || 8000);
    return stuck;
  }

  let streams = null;
  let streamFailures = 0;
  function connectStreams() {
    streams = new page.WebSocket("wss://live." + location.hostname.replace(/^www\./, ""));
    const stuck = giveUpIfStuck(streams, streamFailures);
    streams.onmessage = (e) => {
      streamFailures = 0;
      const { type, data } = JSON.parse(String(e.data));
      if (/:(streamInfo|embeds|hosting|videos|youtubeVods|events)$/.test(type)) tell(type, JSON.stringify(data));
    };
    streams.onclose = () => {
      const wait = 500 + Math.random() * (stuck.quick ? 500 : Math.min(60000, 2000 * 2 ** streamFailures));
      // The site refuses for a while after many connections from one home, so say why the list is empty.
      if (++streamFailures > 2) tell("dggApi:waiting", "");
      send({ type: "log", text: `Stream list disconnected, retrying in ${Math.round(wait / 1000)} s` });
      setTimeout(connectStreams, wait);
    };
  }

  /** Whispers, mentions and user details come from the site's own data addresses. */
  async function ask({ id, path, post, body: sent }) {
    let status = 0;
    let body = "";
    try {
      if (!path.startsWith("/api/")) throw new Error("not a data address");
      const options = { credentials: "include" };
      if (post) Object.assign(options, { method: "POST", headers: { "X-CSRF-Guard": "YEE" }, ...(sent ? { body: sent } : {}) });
      const reply = await page.fetch(location.origin + path, cloneInto(options, page));
      status = reply.status;
      body = await reply.text();
    } catch {
      // Status 0 tells the app it failed.
    }
    tell("REPLY", JSON.stringify({ id, status, body }));
  }

  port.onMessage.addListener((msg) => {
    if (msg.cmd === "send") {
      if (chat && chat.readyState === 1) chat.send(msg.text);
      else tell("ERR", JSON.stringify({ description: "notconnected" }));
    } else if (msg.cmd === "reconnect") {
      connectChat();
    } else if (msg.cmd === "people") {
      tell("USERS", JSON.stringify([...people.values()]));
    } else if (msg.cmd === "watch") {
      location.hash = msg.text;
    } else if (msg.cmd === "fetch") {
      ask(JSON.parse(msg.text));
    } else if (msg.cmd === "platform") {
      document.querySelector("#change-platform-btn")?.click();
    }
  });
  unmuteLinkers();
  connectChat();
  connectStreams();
  whenReady(() => {
    document.querySelectorAll('iframe[src*="/embed/chat"]').forEach((f) => f.remove());
    setPip(true);
  });
}

// Staying logged in is what you'd expect from an app, so tick the site's own "Remember Me" box.
if (isTop) {
  whenReady(() => document.querySelectorAll('input[name="rememberme"]').forEach((box) => (box.checked = true)));
}

if (!isTop && location.pathname.includes("/chat")) whenReady(listenInChat);

// Every frame says hello; the app answers with its settings.
send({ type: "hello", frame: isTop ? "page" : "frame", path: location.pathname }).then((reply) => {
  if (!reply) return;
  const settings = JSON.parse(reply);
  if (settings.native) {
    if (isTop) startNative();
    else if (location.pathname.includes("/chat")) window.stop();
    return;
  }
  if (settings.reconnectChat) return whenLoaded(() => setTimeout(() => location.reload(), 500));
  if (!isTop) return;
  whenReady(() => {
    if (location.pathname === settings.homePath) {
      const status = performance.getEntriesByType("navigation")[0]?.responseStatus;
      // The Big Screen address was removed or renamed.
      if (status === 404 || status === 410) return send({ type: "homeMissing" });
    }
    const compact = settings.compact && document.querySelector("#bigscreen") && applyCompact() === true;
    listen(Boolean(compact));
  });
});
