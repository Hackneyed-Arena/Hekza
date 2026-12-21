package com.hackneyed.hekza.browser

/**
 * Document-start script for the hidden service-worker helper page.
 *
 * It is deliberately small and defensive: the page it runs in belongs to the
 * media site, so it only talks to the injected native object, never throws
 * into the page, and cancels its stream on release.
 */
internal fun serviceWorkerHelperScript(
    jsName: String,
    supportsArrayBuffer: Boolean,
    probeHeader: String,
): String = """
    (function() {
      if (window.__hekzaSwHelper) return;
      window.__hekzaSwHelper = true;
      var bridge = window.$jsName;
      if (!bridge) return;
      var supportsArrayBuffer = $supportsArrayBuffer;
      var probeHeader = '$probeHeader';
      var reader = null;
      var active = false;
      var ackResolve = null;
      var expectedController = '';
      var documentId = String(Date.now()) + '-' + String(Math.random());

      function send(message) {
        try { bridge.postMessage(JSON.stringify(message)); } catch (e) {}
      }

      function fail(message) {
        active = false;
        if (reader) {
          try { reader.cancel(); } catch (e) {}
          reader = null;
        }
        send({ type: 'error', message: String(message || 'helper failure') });
      }

      function controllerUrl() {
        var controller = navigator.serviceWorker && navigator.serviceWorker.controller;
        return controller ? (controller.scriptURL || '') : '';
      }

      function reportReady(attempt) {
        if (!navigator.serviceWorker || !navigator.serviceWorker.getRegistration) {
          send({ type: 'ready', id: documentId, origin: location.origin, href: location.href,
                 controlled: false, scope: '', controller: '' });
          return;
        }
        navigator.serviceWorker.getRegistration().then(function(registration) {
          if (!(registration && registration.active) && attempt < 16) {
            setTimeout(function() { reportReady(attempt + 1); }, 250);
            return;
          }
          var controller = controllerUrl();
          expectedController = controller;
          send({ type: 'ready', id: documentId, origin: location.origin, href: location.href,
                 controlled: !!controller,
                 scope: registration ? (registration.scope || '') : '',
                 controller: controller });
        }).catch(function() {
          send({ type: 'ready', id: documentId, origin: location.origin, href: location.href,
                 controlled: false, scope: '', controller: '' });
        });
      }

      function toBase64(bytes) {
        var binary = '';
        var step = 0x8000;
        for (var index = 0; index < bytes.length; index += step) {
          binary += String.fromCharCode.apply(null, bytes.subarray(index, index + step));
        }
        return btoa(binary);
      }

      async function pump() {
        if (!reader || !active) return;
        var chunkSize = 32768;
        try {
          while (active) {
            var result = await reader.read();
            if (result.done) {
              active = false;
              send({ type: 'done' });
              return;
            }
            var value = result.value;
            for (var offset = 0; offset < value.length; offset += chunkSize) {
              var slice = value.subarray(offset, Math.min(offset + chunkSize, value.length));
              if (supportsArrayBuffer) {
                var buffer = slice.buffer.slice(slice.byteOffset, slice.byteOffset + slice.byteLength);
                bridge.postMessage(buffer);
              } else {
                send({ type: 'chunk', base64: toBase64(slice) });
              }
              await new Promise(function(resolve) { ackResolve = resolve; });
            }
          }
        } catch (error) {
          fail(error && error.message ? error.message : error);
        }
      }

      bridge.onmessage = function(event) {
        var data = event.data;
        if (typeof data === 'string') {
          try { data = JSON.parse(data); } catch (e) { return; }
        }
        if (!data || !data.type) return;

        if (data.type === 'prepare') {
          var target;
          try { target = new URL(data.url); } catch (e) { fail('Invalid media URL'); return; }
          if (target.origin !== location.origin) { fail('Cross-origin media URL'); return; }
          var controller = controllerUrl();
          if (!controller) { fail('No active service worker controls this page'); return; }
          if (expectedController && controller !== expectedController) {
            fail('The service worker changed while preparing');
            return;
          }
          expectedController = controller;
          var init = {
            method: 'GET',
            credentials: 'include',
            cache: 'no-store',
            redirect: 'error'
          };
          if (data.referer) {
            try {
              if (new URL(data.referer).origin === location.origin) {
                init.referrer = data.referer;
              }
            } catch (e) {}
          }
          init.headers = {};
          init.headers[probeHeader] = '1';
          if (data.headers && typeof data.headers === 'object') {
            Object.keys(data.headers).forEach(function(name) {
              try { init.headers[name] = data.headers[name]; } catch (e) {}
            });
          }
          try {
            fetch(target.href, init).then(function(response) {
              if (response.status !== 200) throw new Error('HTTP ' + response.status);
              if (response.redirected) throw new Error('Redirected response');
              if (response.url && response.url !== target.href) {
                throw new Error('Final URL changed');
              }
              if (!response.body) throw new Error('Empty response body');
              reader = response.body.getReader();
              active = true;
              send({ type: 'prepared', status: response.status,
                     length: Number(response.headers.get('content-length') || -1),
                     mime: response.headers.get('content-type') || '',
                     finalUrl: response.url || target.href });
            }).catch(function(error) {
              fail(error && error.message ? error.message : error);
            });
          } catch (error) {
            fail(error && error.message ? error.message : error);
          }
          return;
        }

        if (data.type === 'pull') { pump(); return; }

        if (data.type === 'ack') {
          if (ackResolve) { var resolve = ackResolve; ackResolve = null; resolve(); }
          return;
        }

        if (data.type === 'release') {
          active = false;
          if (reader) { try { reader.cancel(); } catch (e) {} reader = null; }
          if (ackResolve) { var release = ackResolve; ackResolve = null; release(); }
          return;
        }
      };

      reportReady(0);
    })();
""".trimIndent()
