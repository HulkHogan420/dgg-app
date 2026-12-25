// ==UserScript==
// @name         DGG App broken script (recovery test)
// @namespace    dgg-app
// @version      1.0
// @match        https://www.destiny.gg/*
// @grant        none
// @run-at       document-end
// ==/UserScript==
// Blanks the page on purpose. Use DGG button > Turn all scripts off to recover.
document.documentElement.innerHTML = "<body style='background:#600;color:#fff'>Broken on purpose</body>";
