"use strict";
// Runs in AngelThump's own player. If they change it, this does nothing and the player works as usual.

const HIDE_AFTER = 3000;
const video = () => document.querySelector("video");
let hideTimer = 0;

/**
 * The player shows a big play button when its check for playing on its own takes over a quarter of
 * a second, even if the video already plays. It takes the button away when it hears "play".
 */
function clearPlayButton(e) {
  const player = e.target;
  if (player !== video() || player.paused) return;
  const icons = player.nextElementSibling?.querySelectorAll("svg") ?? [];
  if ([...icons].some((i) => i.getBoundingClientRect().width >= 60)) player.dispatchEvent(new Event("play"));
}

/** Its buttons stay for 6 seconds after a touch, and until the first touch they stay for good. */
function hideSoon() {
  clearTimeout(hideTimer);
  hideTimer = setTimeout(() => {
    const player = video();
    // Leave them while it's paused or its settings are open.
    if (!player || player.paused || document.querySelector("ul")) return;
    // To the player this is the mouse leaving the video.
    player.dispatchEvent(new MouseEvent("mouseout", { bubbles: true }));
  }, HIDE_AFTER);
}

document.addEventListener("timeupdate", clearPlayButton, true);
document.addEventListener("playing", hideSoon, true);
for (const touch of ["pointerdown", "pointerup", "mousemove"]) document.addEventListener(touch, hideSoon, true);
