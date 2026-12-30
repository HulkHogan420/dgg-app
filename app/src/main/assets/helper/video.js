"use strict";
// Runs in every frame of the video page. Tells the app when a video plays or pauses, as Android's engine
// doesn't say so itself, and plays or pauses it when the app asks. Frames without a video stay silent.
(() => {
  const app = window.dggVideo;
  if (!app) return;
  const id = Math.random().toString(36).slice(2);
  const BEAT = 4000;
  let said = "";
  let timer = 0;

  const isPlaying = (v) => !v.paused && !v.ended;
  const area = (v) => v.clientWidth * v.clientHeight;
  /** The one that plays or, if there are more or none, the biggest. */
  const find = () =>
    [...document.querySelectorAll("video")].sort((a, b) => isPlaying(b) - isPlaying(a) || area(b) - area(a))[0];

  /** While it plays this is repeated, so the app also notices when a whole frame is gone. */
  function tell() {
    const video = find();
    const state = !video ? "gone" : isPlaying(video) ? "playing" : "paused";
    if (state !== said || state === "playing") app.postMessage(JSON.stringify({ id, state }));
    said = state;
  }

  for (const event of ["play", "playing", "pause", "ended", "emptied", "loadeddata"]) {
    document.addEventListener(event, (e) => {
      if (!(e.target instanceof HTMLVideoElement)) return;
      timer = timer || setInterval(tell, BEAT);
      tell();
    }, true);
  }
  addEventListener("pagehide", () => {
    if (said) app.postMessage(JSON.stringify({ id, state: "gone" }));
    said = "";
  });
  app.onmessage = (e) => {
    // For kick.js.
    if (e.data === "floating" || e.data === "back") {
      return document.documentElement.toggleAttribute("data-dgg-floating", e.data === "floating");
    }
    const video = find();
    if (!video) return;
    if (e.data === "play") video.play().catch(() => {});
    else video.pause();
  };
})();
