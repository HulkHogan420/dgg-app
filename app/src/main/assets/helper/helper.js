"use strict";
// Runs in the site's page behind the native screens. If the site changes and a part no longer fits, that part
// does nothing. It never reads cookies or login details. It passes chat lines between the site and the app on
// this phone, and nowhere else.
(() => {
// The native screens show only the video of this page.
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

/** Lets the video fill the page. Frames are only restyled, never moved: moving one would restart the stream. */
function showOnlyVideo() {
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
}

function whenReady(fn) {
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", fn, { once: true });
  } else {
    fn();
  }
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
  const port = window.dggApp;
  const tell = (event, data) => port.postMessage(JSON.stringify({ event, data }));
  const send = (msg) => port.postMessage(JSON.stringify(msg));
  const page = window;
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
    // In the background the engine itself lets this run only once a minute, which isn't sleep.
    if (now - lookedAt > 75000) heardAt = Math.max(heardAt, now - 90000);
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
      const reply = await page.fetch(location.origin + path, options);
      status = reply.status;
      body = await reply.text();
    } catch {
      // Status 0 tells the app it failed.
    }
    tell("REPLY", JSON.stringify({ id, status, body }));
  }

  port.onmessage = (e) => {
    const msg = JSON.parse(e.data);
    if (msg.cmd === "send") {
      if (chat && chat.readyState === 1) chat.send(msg.text);
      else tell("ERR", JSON.stringify({ description: "notconnected" }));
    } else if (msg.cmd === "reconnect") {
      connectChat();
    } else if (msg.cmd === "people") {
      tell("USERS", JSON.stringify([...people.values()]));
    } else if (msg.cmd === "looks") {
      const found = JSON.parse(msg.text).map((nick) => people.get(nick.toLowerCase())).filter(Boolean);
      tell("LOOKS", JSON.stringify(found.map(({ nick, features }) => ({ nick, features }))));
    } else if (msg.cmd === "watch") {
      location.hash = msg.text;
    } else if (msg.cmd === "fetch") {
      ask(JSON.parse(msg.text));
    } else if (msg.cmd === "prefer") {
      // The site's own memory of where to open Destiny's stream.
      localStorage.setItem("savedPlatform", msg.text);
    } else if (msg.cmd === "switch") {
      // The site's button goes to the next one each time.
      const there = () => (document.querySelector("#embed iframe")?.src || "").split("/")[2]?.includes(msg.text + ".");
      for (let i = 0; i < 4 && !there(); i++) document.querySelector("#change-platform-btn")?.click();
    } else if (msg.cmd === "platform") {
      document.querySelector("#change-platform-btn")?.click();
    }
  };
  tell("HELLO", "");
  unmuteLinkers();
  connectChat();
  connectStreams();
  whenReady(() => {
    document.querySelectorAll('iframe[src*="/embed/chat"]').forEach((f) => f.remove());
    showOnlyVideo();
  });
}

if (window === window.top) {
  if (window.dggApp) startNative();
} else if (location.pathname.includes("/chat")) {
  // The site's own chat isn't needed next to the app's.
  window.stop();
}
})();
