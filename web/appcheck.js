// Firebase App Check untuk halaman web (tamu, beranda, profil).
// Memastikan yang mengakses Firebase adalah halaman asli Natara Studio Live, bukan skrip tiruan.
// Kunci situs reCAPTCHA v3 bersifat PUBLIK (boleh terlihat). Kosong = App Check web belum aktif.
window.APPCHECK_SITE_KEY = window.APPCHECK_SITE_KEY || '';
window.initAppCheck = function () {
  try {
    if (!window.APPCHECK_SITE_KEY || !window.firebase || !firebase.appCheck) return;
    firebase.appCheck().activate(new firebase.appCheck.ReCaptchaV3Provider(window.APPCHECK_SITE_KEY), true);
  } catch (e) { console.warn('App Check belum aktif:', e); }
};
