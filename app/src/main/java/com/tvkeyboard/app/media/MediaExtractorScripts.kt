package com.tvkeyboard.app.media

object MediaExtractorScripts {

    private val AD_HOST_KEYWORDS = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google",
        "an.yandex.ru",
        "mc.yandex.ru",
        "adfox.ru",
        "popads.net",
        "exoclick.com",
        "trafficjunky.net",
        "mgid.com",
        "taboola.com",
        "outbrain.com",
        "propellerads.com",
        "juicyads.com",
        "adsterra.com",
        "clickadu.com"
    )

    fun isBlockedAdUrl(url: String): Boolean {
        val lower = url.lowercase()
        val host = lower.substringAfter("://", "").substringBefore('/').substringBefore(':')
        return AD_HOST_KEYWORDS.any { host == it || host.endsWith(".$it") }
    }

    fun isMediaStreamUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (lower.contains("vast") || lower.contains("preroll") || lower.contains("doubleclick")) return false

        val path = lower.substringBefore('?').substringBefore('#')
        // Skip tiny HLS/DASH media chunks — we want playlists/manifests or full video files
        if (path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".vtt") || path.endsWith(".srt")) {
            return false
        }
        return path.endsWith(".m3u8") ||
            path.endsWith(".mpd") ||
            path.endsWith(".mp4") ||
            path.endsWith(".mkv") ||
            path.endsWith(".webm") ||
            lower.contains(".m3u8?") ||
            lower.contains(".mpd?") ||
            lower.contains(".mp4?") ||
            lower.contains("/hls/") && lower.contains("manifest") ||
            lower.contains("master.m3u8") ||
            lower.contains("index.m3u8") ||
            lower.contains("playlist.m3u8")
    }

    /**
     * Injected into the WebView page:
     * 1. Hooks fetch / XHR to catch dynamic media stream URLs.
     * 2. Inspects <video>/<source>, PlayerJS playlists, JWPlayer playlists.
     * 3. Heuristically detects DOM season & episode selectors (selects, tabs, buttons, data-season/data-episode)
     *    and tags them with data-tvkb-id so native UI chips can click/select them cleanly.
     */
    val SCAN_JS: String = """
        (function() {
          if (typeof TvMediaBridge === 'undefined') return;

          function isMedia(u) {
            if (!u || typeof u !== 'string') return false;
            if (!u.startsWith('http://') && !u.startsWith('https://')) return false;
            var l = u.toLowerCase();
            var p = l.split('?')[0].split('#')[0];
            if (p.endsWith('.ts') || p.endsWith('.m4s')) return false;
            return p.endsWith('.m3u8') || p.endsWith('.mpd') || p.endsWith('.mp4') ||
                   p.endsWith('.webm') || l.indexOf('.m3u8?') !== -1 || l.indexOf('.mpd?') !== -1;
          }

          if (!window.__tvkbHooked) {
            window.__tvkbHooked = true;
            try {
              var origFetch = window.fetch;
              window.fetch = function(input, init) {
                try {
                  var u = (typeof input === 'string') ? input : (input && input.url);
                  if (isMedia(u)) TvMediaBridge.onStreamFound(u, location.href, document.title || '');
                } catch(e) {}
                return origFetch.apply(this, arguments);
              };
            } catch(e) {}
            try {
              var origOpen = XMLHttpRequest.prototype.open;
              XMLHttpRequest.prototype.open = function(method, url) {
                try {
                  if (isMedia(url)) TvMediaBridge.onStreamFound(url, location.href, document.title || '');
                } catch(e) {}
                return origOpen.apply(this, arguments);
              };
            } catch(e) {}
          }

          var result = {
            title: document.title || '',
            streams: [],
            seasons: [],
            episodes: [],
            iframeUrl: ''
          };

          function addStream(u) {
            if (isMedia(u) && result.streams.indexOf(u) === -1) {
              result.streams.push(u);
            }
          }

          function scanDoc(doc) {
            if (!doc) return;
            // 1. HTML5 video/source tags
            doc.querySelectorAll('video, source').forEach(function(el) {
              var s = el.currentSrc || el.src || el.getAttribute('src');
              addStream(s);
            });

            // 2. Try JWPlayer
            try {
              var win = doc.defaultView;
              if (win && typeof win.jwplayer === 'function') {
                var pl = win.jwplayer().getPlaylist && win.jwplayer().getPlaylist();
                if (Array.isArray(pl)) {
                  pl.forEach(function(item, idx) {
                    var src = item.file || (item.sources && item.sources[0] && item.sources[0].file);
                    if (src) {
                      addStream(src);
                      if (pl.length > 1) {
                        result.episodes.push({
                          id: 'jw_' + idx,
                          title: item.title || ('Серия ' + (idx + 1)),
                          streamUrl: src,
                          selected: idx === 0
                        });
                      }
                    }
                  });
                }
              }
            } catch(e) {}

            // 3. Try PlayerJS inline JSON playlist in <script> tags
            try {
              var scripts = doc.querySelectorAll('script');
              for (var i = 0; i < scripts.length; i++) {
                var txt = scripts[i].textContent || '';
                if (txt.indexOf('Playerjs') !== -1 || txt.indexOf('folder') !== -1) {
                  var m = txt.match(/file\s*:\s*(\[\s*\{[\s\S]*?\}\s*\])/);
                  if (m && m[1]) {
                    try {
                      var parsed = JSON.parse(m[1]);
                      if (Array.isArray(parsed) && parsed.length > 0) {
                        if (parsed[0].folder && Array.isArray(parsed[0].folder)) {
                          parsed.forEach(function(sObj, si) {
                            var eps = [];
                            (sObj.folder || []).forEach(function(eObj, ei) {
                              var f = typeof eObj.file === 'string' ? eObj.file : '';
                              // PlayerJS may have quality tags like [720p]https://...
                              var urlMatch = f.match(/https?:\/\/[^\s,\]]+/);
                              var cleanUrl = urlMatch ? urlMatch[0] : '';
                              if (cleanUrl) addStream(cleanUrl);
                              eps.push({
                                id: 'pjs_' + si + '_' + ei,
                                title: eObj.title || ('Серия ' + (ei + 1)),
                                streamUrl: cleanUrl,
                                selected: si === 0 && ei === 0
                              });
                            });
                            result.seasons.push({
                              id: 'pjs_s_' + si,
                              title: sObj.title || ('Сезон ' + (si + 1)),
                              episodes: eps,
                              selected: si === 0
                            });
                          });
                        } else if (parsed[0].file) {
                          parsed.forEach(function(eObj, ei) {
                            var f = typeof eObj.file === 'string' ? eObj.file : '';
                            var urlMatch = f.match(/https?:\/\/[^\s,\]]+/);
                            var cleanUrl = urlMatch ? urlMatch[0] : '';
                            if (cleanUrl) addStream(cleanUrl);
                            result.episodes.push({
                              id: 'pjs_e_' + ei,
                              title: eObj.title || ('Серия ' + (ei + 1)),
                              streamUrl: cleanUrl,
                              selected: ei === 0
                            });
                          });
                        }
                      }
                    } catch(e) {}
                  }
                }
              }
            } catch(e) {}

            // 4. Generic DOM heuristic for seasons & episodes (if PlayerJS didn't already populate)
            if (result.seasons.length === 0 && result.episodes.length === 0) {
              var seasonRe = /(сезон|season)\s*\d+|\d+\s*(сезон|season)/i;
              var episodeRe = /(серия|серии|эпизод|episode|ep\.?)\s*\d+|\d+\s*(серия|эпизод|episode)/i;
              var counter = 0;

              function tagEl(el) {
                var id = el.getAttribute('data-tvkb-id');
                if (!id) {
                  id = 'tvkb_' + (++counter) + '_' + Math.floor(Math.random() * 10000);
                  el.setAttribute('data-tvkb-id', id);
                }
                return id;
              }

              // Check <select> elements
              doc.querySelectorAll('select').forEach(function(sel) {
                var opts = Array.from(sel.options || []);
                if (opts.length < 2 || opts.length > 200) return;
                var meta = (sel.name + ' ' + sel.id + ' ' + sel.className).toLowerCase();
                var sample = opts.slice(0, 5).map(function(o) { return o.textContent || ''; }).join(' ');
                var isSeasonSel = /season|сезон/.test(meta) || seasonRe.test(sample);
                var isEpisodeSel = /episode|seria|series|сери|эпиз/.test(meta) || episodeRe.test(sample);
                if (isSeasonSel || isEpisodeSel) {
                  var selId = tagEl(sel);
                  opts.forEach(function(o, idx) {
                    var item = {
                      id: selId + '_opt_' + idx,
                      title: (o.textContent || '').trim().slice(0, 40),
                      domSelector: 'select[data-tvkb-id="' + selId + '"]',
                      domIndex: idx,
                      selected: o.selected
                    };
                    if (isSeasonSel) result.seasons.push(item);
                    else result.episodes.push(item);
                  });
                }
              });

              // Check data-season / data-episode attributes
              var dataSeasons = doc.querySelectorAll('[data-season]:not([data-episode])');
              if (dataSeasons.length >= 1 && result.seasons.length === 0) {
                dataSeasons.forEach(function(el, idx) {
                  var tid = tagEl(el);
                  var label = (el.textContent || '').trim() || ('Сезон ' + el.getAttribute('data-season'));
                  var cls = (el.className || '').toString().toLowerCase();
                  result.seasons.push({
                    id: tid,
                    title: label.slice(0, 40),
                    domSelector: '[data-tvkb-id="' + tid + '"]',
                    domIndex: -1,
                    selected: cls.indexOf('active') !== -1 || cls.indexOf('selected') !== -1 || idx === 0
                  });
                });
              }

              var dataEpisodes = doc.querySelectorAll('[data-episode]');
              if (dataEpisodes.length >= 1 && result.episodes.length === 0) {
                dataEpisodes.forEach(function(el, idx) {
                  var tid = tagEl(el);
                  var label = (el.textContent || '').trim() || ('Серия ' + el.getAttribute('data-episode'));
                  var cls = (el.className || '').toString().toLowerCase();
                  result.episodes.push({
                    id: tid,
                    title: label.slice(0, 40),
                    domSelector: '[data-tvkb-id="' + tid + '"]',
                    domIndex: -1,
                    selected: cls.indexOf('active') !== -1 || cls.indexOf('selected') !== -1
                  });
                });
              }

              // Fallback text pattern matching on buttons / links / list items
              if (result.seasons.length === 0 && result.episodes.length === 0) {
                var seenS = {};
                var seenE = {};
                doc.querySelectorAll('a, button, li').forEach(function(el) {
                  if (el.children.length > 2) return;
                  var t = (el.textContent || '').trim();
                  if (!t || t.length > 35) return;
                  var cls = (el.className || '').toString().toLowerCase();
                  if (seasonRe.test(t) && !seenS[t] && result.seasons.length < 40) {
                    seenS[t] = true;
                    var tid = tagEl(el);
                    result.seasons.push({
                      id: tid,
                      title: t,
                      domSelector: '[data-tvkb-id="' + tid + '"]',
                      domIndex: -1,
                      selected: cls.indexOf('active') !== -1 || cls.indexOf('selected') !== -1
                    });
                  } else if (episodeRe.test(t) && !seenE[t] && result.episodes.length < 150) {
                    seenE[t] = true;
                    var tid2 = tagEl(el);
                    result.episodes.push({
                      id: tid2,
                      title: t,
                      domSelector: '[data-tvkb-id="' + tid2 + '"]',
                      domIndex: -1,
                      selected: cls.indexOf('active') !== -1 || cls.indexOf('selected') !== -1
                    });
                  }
                });
              }
            }

            // 5. Look for main player iframe (same-origin scan OR expose URL to open directly)
            var bestIframe = null;
            var bestArea = 0;
            doc.querySelectorAll('iframe').forEach(function(fr) {
              var src = fr.src || fr.getAttribute('data-src') || '';
              if (!src || (!src.startsWith('http://') && !src.startsWith('https://'))) return;
              var rect = fr.getBoundingClientRect();
              var area = rect.width * rect.height;
              if (area > bestArea && rect.width >= 200 && rect.height >= 120) {
                bestArea = area;
                bestIframe = fr;
              }
              try {
                if (fr.contentDocument) scanDoc(fr.contentDocument);
              } catch(e) {}
            });
            if (bestIframe && !result.iframeUrl) {
              result.iframeUrl = bestIframe.src || bestIframe.getAttribute('data-src') || '';
            }
          }

          scanDoc(document);
          TvMediaBridge.onPageScanned(JSON.stringify(result));
        })();
    """.trimIndent()

    fun buildClickDomJs(selector: String, optionIndex: Int): String {
        val escaped = selector.replace("\\", "\\\\").replace("'", "\\'")
        return if (optionIndex >= 0) {
            """
            (function() {
              function act(doc) {
                var el = doc.querySelector('$escaped');
                if (el && el.tagName === 'SELECT') {
                  el.selectedIndex = $optionIndex;
                  el.dispatchEvent(new Event('change', { bubbles: true }));
                  return true;
                }
                return false;
              }
              if (!act(document)) {
                document.querySelectorAll('iframe').forEach(function(f) {
                  try { if (f.contentDocument) act(f.contentDocument); } catch(e) {}
                });
              }
            })();
            """.trimIndent()
        } else {
            """
            (function() {
              function act(doc) {
                var el = doc.querySelector('$escaped');
                if (el) { el.click(); return true; }
                return false;
              }
              if (!act(document)) {
                document.querySelectorAll('iframe').forEach(function(f) {
                  try { if (f.contentDocument) act(f.contentDocument); } catch(e) {}
                });
              }
            })();
            """.trimIndent()
        }
    }
}
