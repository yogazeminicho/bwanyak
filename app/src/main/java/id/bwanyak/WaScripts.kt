package id.bwanyak

/**
 * Skrip yang disuntikkan ke web.whatsapp.com sebelum skrip halaman berjalan.
 * Kita tidak menyentuh protokol WhatsApp sama sekali: cuma menjembatani
 * Web Notification API (yang tidak ada di WebView) ke notifikasi Android,
 * dan mengatur viewport supaya layout desktop muat di layar HP.
 */
object WaScripts {
    const val ORIGIN = "https://web.whatsapp.com"
    const val BRIDGE = "BWA"

    fun documentStart(viewportWidth: Int, lite: Boolean): String {
    val vp = if (viewportWidth <= 0) "width=device-width, initial-scale=1" else "width=$viewportWidth"
    return """
(function () {
  if (window.__bwa) return; window.__bwa = true;
  function send(o) { try { $BRIDGE.postMessage(JSON.stringify(o)); } catch (e) {} }

  function BwaNotification(title, opts) {
    opts = opts || {};
    this.title = String(title || '');
    this.body = String(opts.body || '');
    this.tag = String(opts.tag || '');
    this.onclick = null; this.onclose = null; this.onerror = null; this.onshow = null;
    send({ t: 'notify', title: this.title, body: this.body, tag: this.tag });
  }
  BwaNotification.prototype.close = function () {};
  BwaNotification.prototype.addEventListener = function () {};
  BwaNotification.prototype.removeEventListener = function () {};
  BwaNotification.requestPermission = function (cb) {
    if (typeof cb === 'function') cb('granted');
    return Promise.resolve('granted');
  };
  Object.defineProperty(BwaNotification, 'permission', { get: function () { return 'granted'; } });
  BwaNotification.maxActions = 0;
  window.Notification = BwaNotification;

  try {
    if (window.ServiceWorkerRegistration) {
      ServiceWorkerRegistration.prototype.showNotification = function (title, opts) {
        new BwaNotification(title, opts); return Promise.resolve();
      };
      ServiceWorkerRegistration.prototype.getNotifications = function () { return Promise.resolve([]); };
    }
  } catch (e) {}

  try {
    var origQuery = navigator.permissions && navigator.permissions.query.bind(navigator.permissions);
    if (origQuery) navigator.permissions.query = function (p) {
      if (p && p.name === 'notifications') return Promise.resolve({ state: 'granted', onchange: null });
      return origQuery(p);
    };
  } catch (e) {}

  function fixViewport() {
    var m = document.querySelector('meta[name=viewport]');
    if (!m) { m = document.createElement('meta'); m.name = 'viewport'; (document.head || document.documentElement).appendChild(m); }
    var c = '$vp, user-scalable=yes';
    if (m.content !== c) m.content = c;
  }
  function liteCss() {
    if (!$lite) return;
    // Baru dipasang setelah daftar chat muncul (sudah login), supaya layar QR/login tidak tersentuh sama sekali.
    var t = setInterval(function () {
      if (!document.getElementById('pane-side')) return;
      clearInterval(t);
      if (document.getElementById('__bwa_lite')) return;
      var st = document.createElement('style'); st.id = '__bwa_lite';
      st.textContent = '*,*::before,*::after{animation-duration:0s!important;animation-delay:0s!important;' +
        'transition:none!important;scroll-behavior:auto!important;backdrop-filter:none!important;' +
        '-webkit-backdrop-filter:none!important;}';
      (document.head || document.documentElement).appendChild(st);
    }, 2000);
  }
  function onReady() { fixViewport(); liteCss(); }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', onReady); else onReady();
})();
""".trimIndent()
    }

    /** Klik "Tautkan dengan nomor telepon" di layar login (beberapa bahasa). Kode yang muncul berlaku jauh lebih lama dari QR. */
    const val CLICK_PHONE_LOGIN = """
(function(){
  var re = /(log ?in|link|tautkan|masuk).*(phone|telepon|nomor)|(phone|telepon|nomor).*(log ?in|link|tautkan|masuk)/i;
  var els = document.querySelectorAll('a,button,span,div[role=button]');
  for (var i = 0; i < els.length; i++) {
    var e = els[i], t = (e.innerText || '').trim();
    if (t.length > 0 && t.length < 60 && re.test(t)) { e.click(); return 'ok'; }
  }
  return 'notfound';
})();
"""

    /** UA desktop Chrome dengan versi Chromium milik WebView itu sendiri, supaya WA tidak menolak "browser tidak didukung". */
    fun desktopUserAgent(defaultUa: String): String {
        val ver = Regex("Chrome/([\\d.]+)").find(defaultUa)?.groupValues?.get(1) ?: "131.0.0.0"
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$ver Safari/537.36"
    }

    /** Judul tab WA berbentuk "(3) WhatsApp" saat ada pesan belum dibaca. */
    fun unreadFromTitle(title: String?): Int =
        title?.let { Regex("^\\((\\d+)\\)").find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 0
}
