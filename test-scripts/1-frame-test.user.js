// ==UserScript==
// @name         DGG App frame test
// @namespace    dgg-app
// @version      1.1
// @match        https://www.destiny.gg/*
// @grant        GM_setValue
// @grant        GM_getValue
// @grant        GM_registerMenuCommand
// @run-at       document-end
// ==/UserScript==
(() => {
  const where = location.pathname.startsWith("/embed/chat") ? "CHAT" : "PAGE";
  const runs = GM_getValue("runs-" + where, 0) + 1;
  GM_setValue("runs-" + where, runs);
  const tag = document.createElement("div");
  tag.textContent = `script OK in ${where} (run ${runs})`;
  tag.style.cssText = "position:fixed;left:4px;bottom:" + (where === "CHAT" ? "90px" : "4px") +
    ";z-index:99999;background:#0a0;color:#fff;padding:3px 6px;font:12px sans-serif;pointer-events:none";
  document.body.append(tag);
  GM_registerMenuCommand("Test menu command", () => { tag.style.background = "#06c"; });
})();
