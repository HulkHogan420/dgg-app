"use strict";
// Staying logged in is what you'd expect from an app, so tick the site's own "Remember Me" box.
addEventListener("DOMContentLoaded", () =>
  document.querySelectorAll('input[name="rememberme"]').forEach((box) => (box.checked = true)));
