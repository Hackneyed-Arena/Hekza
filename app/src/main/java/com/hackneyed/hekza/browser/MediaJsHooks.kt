package com.hackneyed.hekza.browser

/**
 * Document-start hooks (installed before any page script):
 *
 * - wraps `fetch` and `XMLHttpRequest` to report media/manifest responses and
 *   to sniff bounded text bodies for `#EXTM3U` / `<MPD`,
 * - listens for `play` / `loadedmetadata` on media elements to learn the
 *   real source and the page title,
 * - registers `URL.createObjectURL` results so a `blob:` video can be mapped
 *   back to the network request that produced it.
 *
 * The wrappers always return the original values and never throw into the
 * page; report failures are swallowed.
 */
internal fun mediaJsHooksScript(): String = """
    (function() {
      if (window.__hekzaMediaJs) return;
      window.__hekzaMediaJs = true;

      var report = function(url, mime) {
        try {
          HekzaMediaJs.media(
            url || '', location.href || '', document.title || '', mime || ''
          );
        } catch (e) {}
      };

      var isSegment = function(url) {
        var path = String(url || '').split('?')[0].split('#')[0].toLowerCase();
        if (/\.(vtt|srt|ass|ssa|ttml)$/.test(path)) return false;
        return /\.(ts|m4s|m4v|cmfv|cmfa)$/.test(path) || /\/seg(ment)?[-_]?\d+/.test(path);
      };
      var isMedia = function(type) {
        if (!type) return false;
        type = String(type).toLowerCase();
        return type.indexOf('video/') === 0 || type.indexOf('audio/') === 0 ||
          type.indexOf('mpegurl') >= 0 || type.indexOf('dash') >= 0 ||
          type.indexOf('mp2t') >= 0 || type.indexOf('vtt') >= 0 ||
          type.indexOf('subrip') >= 0 || type.indexOf('ssa') >= 0;
      };
      var isText = function(type) {
        if (!type) return false;
        type = String(type).toLowerCase();
        return type.indexOf('text/') === 0 || type.indexOf('json') >= 0 ||
          type.indexOf('mpegurl') >= 0 || type.indexOf('dash') >= 0 ||
          type.indexOf('xml') >= 0 || type.indexOf('octet-stream') >= 0;
      };
      var classify = function(text) {
        if (!text) return '';
        var head = String(text).slice(0, 4096).replace(/^\uFEFF/, '').trim();
        if (head.indexOf('#EXTM3U') === 0 || head.indexOf('#EXTINF') === 0) return 'hls';
        if (head.indexOf('<MPD') >= 0) return 'dash';
        if (head.indexOf('WEBVTT') === 0) return 'vtt';
        if (head.indexOf('[Script Info]') === 0) return 'ass';
        return '';
      };
      var boundedText = function(response, callback) {
        try {
          var length = parseInt(response.headers.get('content-length') || '0', 10);
          // Only read small text-like bodies; never disturb the real one.
          if (length > 256 * 1024) return;
          response.clone().text().then(callback).catch(function() {});
        } catch (e) {}
      };
      var inspect = function(url, response) {
        if (!url || isSegment(url) || !response) return;
        try {
          var type = response.headers.get('content-type') || '';
          if (!isMedia(type)) return;
          report(url, type);
          if (isText(type)) {
            boundedText(response, function(text) {
              var kind = classify(text);
              if (kind === 'hls') report(url, 'application/vnd.apple.mpegurl');
              else if (kind === 'dash') report(url, 'application/dash+xml');
              else if (kind === 'vtt') report(url, 'text/vtt');
              else if (kind === 'ass') report(url, 'text/x-ssa');
            });
          }
        } catch (e) {}
      };

      var originalFetch = window.fetch;
      if (originalFetch) {
        window.fetch = function(input, init) {
          var url = typeof input === 'string' ? input : (input && input.url) || '';
          var promise = originalFetch.apply(this, arguments);
          try {
            promise.then(function(response) { inspect(url, response); })
              .catch(function() {});
          } catch (e) {}
          return promise;
        };
      }

      var originalOpen = XMLHttpRequest.prototype.open;
      XMLHttpRequest.prototype.open = function(method, url) {
        try {
          this.addEventListener('load', function() {
            try {
              var type = this.getResponseHeader('content-type') || '';
              if (!isMedia(type) || isSegment(url)) return;
              report(url, type);
              if (isText(type)) {
                var text = this.responseText || '';
                if (text.length <= 512 * 1024) {
                  var kind = classify(text);
                  if (kind === 'hls') report(url, 'application/vnd.apple.mpegurl');
                  else if (kind === 'dash') report(url, 'application/dash+xml');
                  else if (kind === 'vtt') report(url, 'text/vtt');
                  else if (kind === 'ass') report(url, 'text/x-ssa');
                }
              }
            } catch (e) {}
          });
        } catch (e) {}
        return originalOpen.apply(this, arguments);
      };

      ['play', 'loadedmetadata'].forEach(function(name) {
        document.addEventListener(name, function(event) {
          var element = event.target;
          if (!element || (element.tagName !== 'VIDEO' && element.tagName !== 'AUDIO')) return;
          var source = element.currentSrc || element.src || '';
          if (!source || source.indexOf('data:') === 0) return;
          report(source, '');
        }, true);
      });

      try {
        var originalCreate = URL.createObjectURL;
        URL.createObjectURL = function(blob) {
          var url = originalCreate.apply(this, arguments);
          try {
            HekzaMediaJs.objectUrl(
              url,
              (blob && blob.type) || '',
              (blob && blob.size) || 0,
              Date.now()
            );
          } catch (e) {}
          return url;
        };
        var originalRevoke = URL.revokeObjectURL;
        URL.revokeObjectURL = function(url) {
          try { return originalRevoke.apply(this, arguments); } catch (e) {}
        };
      } catch (e) {}
    })();
""".trimIndent()
