"use strict";
// Runs in Kick's own player. It can leave its name and buttons over the video, so this puts them away: a moment
// after your last touch while it plays, and always in the floating window, which has its own button. If Kick
// changes its player, this does nothing.
(() => {
  const STAY = 3000;
  let timer = 0;
  let touched = 0;

  /** Everything that lies over the video. A style sheet made this way also works where a site allows no others. */
  const sheet = new CSSStyleSheet();
  sheet.replaceSync(`
    :root[data-dgg-quiet] :has(> video) > :not(video), :root[data-dgg-quiet] :has(> video) > :not(video) *,
    :root[data-dgg-floating] :has(> video) > :not(video), :root[data-dgg-floating] :has(> video) > :not(video) * {
      visibility: hidden !important;
    }`);

  function look() {
    clearTimeout(timer);
    const video = document.querySelector("video");
    const left = touched + STAY - Date.now();
    const quiet = Boolean(video) && !video.paused && left <= 0;
    document.documentElement.toggleAttribute("data-dgg-quiet", quiet);
    if (left > 0) timer = setTimeout(look, left + 50);
  }

  addEventListener("DOMContentLoaded", () => {
    document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
  });
  for (const touch of ["pointerdown", "pointerup", "pointermove"]) {
    document.addEventListener(touch, () => {
      touched = Date.now();
      look();
    }, true);
  }
  for (const event of ["play", "playing", "pause"]) document.addEventListener(event, look, true);
})();
