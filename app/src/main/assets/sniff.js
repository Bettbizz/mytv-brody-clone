// Injected into the hidden sniffer WebView (assets/sniff.js).
// Same hooks Brody's uh3.java uses; kept in an asset so it can be edited without a Kotlin change.
(function () {
  function report(url) {
    try {
      var origin = new URL(url).origin;
      if (window.SnifferBridge) window.SnifferBridge.found(url, origin);
    } catch (e) {}
  }

  // Hook jwplayer setup
  if (window.jwplayer) {
    var origSetup = window.jwplayer;
    window.jwplayer = function () {
      var p = origSetup.apply(this, arguments);
      var origGetPlaylist = p.getPlaylist ? p.getPlaylist.bind(p) : null;
      if (origGetPlaylist) {
        p.getPlaylist = function () {
          var pl = origGetPlaylist();
          if (pl && pl[0] && pl[0].file) report(pl[0].file);
          return pl;
        };
      }
      return p;
    };
  }

  // Hook Hls.js loadsource
  if (window.Hls && window.Hls.prototype && window.Hls.prototype.loadSource) {
    var origLoad = window.Hls.prototype.loadSource;
    window.Hls.prototype.loadSource = function (url) { report(url); return origLoad.apply(this, arguments); };
  }

  // Force mute so the hidden WebView never blares
  var origPlay = HTMLMediaElement.prototype.play;
  HTMLMediaElement.prototype.play = function () {
    this.muted = true; this.volume = 0;
    return origPlay.apply(this, arguments);
  };

  // Auto-click play buttons for ~14 s (jw, video.js, plyr selectors)
  var selectors = [".jw-icon-display", ".vjs-big-play-button", ".plyr__control--overlaid"];
  var end = Date.now() + 14000;
  var timer = setInterval(function () {
    if (Date.now() > end) { clearInterval(timer); return; }
    selectors.forEach(function (sel) {
      document.querySelectorAll(sel).forEach(function (el) {
        var r = el.getBoundingClientRect();
        ["mousedown", "mouseup", "click"].forEach(function (t) {
          el.dispatchEvent(new MouseEvent(t, {
            bubbles: true, cancelable: true,
            clientX: r.left + r.width / 2, clientY: r.top + r.height / 2
          }));
        });
      });
    });
  }, 1000);

  // Anti-bot evasion: remove detector APIs, stub sandDetect
  try { delete window.BarcodeDetector; } catch (e) {}
  try { delete window.FaceDetector; } catch (e) {}
  try { delete window.TextDetector; } catch (e) {}
  window.sandDetect = function () { return Promise.resolve([]); };
})();
