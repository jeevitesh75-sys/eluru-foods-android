/* Injected by the Android apps into every page. Does nothing in a normal browser.
   1) Google login through the phone (Google blocks the normal popup inside apps)
   2) Registers this phone for push alerts after login */
(function () {
  if (window.__eluruNative || !window.Android) return;
  window.__eluruNative = 1;

  // The restaurant and customer pages install a service worker that keeps an OLD copy of the pages
  // inside the app (that is why orders showed in the browser but not here). Remove it and the saved copies.
  try {
    if (navigator.serviceWorker) {
      var hadCtl = !!navigator.serviceWorker.controller;
      navigator.serviceWorker.getRegistrations().then(function (rs) {
        return Promise.all(rs.map(function (r) { return r.unregister(); }));
      }).then(function () {
        return window.caches ? caches.keys().then(function (ks) { return Promise.all(ks.map(function (k) { return caches.delete(k); })); }) : 0;
      }).then(function () {
        var last = 0;
        try { last = +sessionStorage.getItem('__eluruSWreload') || 0; } catch (e) {}
        if (hadCtl && Date.now() - last > 15000) {
          try { sessionStorage.setItem('__eluruSWreload', String(Date.now())); } catch (e) {}
          location.reload();
        }
      }).catch(function () {});
    }
  } catch (e) {}
  var A = window.Android, ROLE = A.role();
  if (ROLE === 'admin') return;   // admin logs in with email + password: no Google override, no push registration
  var G = 'https://www.gstatic.com/firebasejs/10.12.2/';
  var cache = null;

  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }

  function load(allowCreate) {
    if (cache) return cache;
    cache = Promise.all([import(G + 'firebase-app.js'), import(G + 'firebase-auth.js'), import(G + 'firebase-firestore.js')])
      .then(async function (m) {
        var app = null;
        for (var i = 0; i < 50 && !(app = m[0].getApps()[0]); i++) await sleep(100);
        if (!app) {
          if (!allowCreate) throw new Error('no firebase app on this page');
          app = m[0].initializeApp({ apiKey: 'AIzaSyD_AhACSdb6ddlmNWU3UNKxUSBj-0pSIA8', authDomain: 'food-delivery-app-97300.firebaseapp.com', projectId: 'food-delivery-app-97300' });
        }
        return { a: m[1], f: m[2], auth: m[1].getAuth(app), db: m[2].getFirestore(app) };
      });
    cache.catch(function () { cache = null; });
    return cache;
  }

  // ---- Google login ----
  function busy(on) { var b = document.querySelector('#loginBtn, .login-btn'); if (b) b.classList[on ? 'add' : 'remove']('loading'); }
  function login() { busy(true); A.googleSignIn(); }
  // lock it, so the page cannot put the popup version back after we set this
  Object.defineProperty(window, 'googleLogin', { configurable: true, get: function () { return login; }, set: function () {} });
  // The delivery login page attaches its popup login with button.onclick (not googleLogin).
  // Catch the tap first (capture phase) on every login button so the phone login always wins.
  document.addEventListener('click', function (e) {
    var b = e.target && e.target.closest && e.target.closest('#loginBtn, .login-btn');
    if (!b) return;
    e.preventDefault(); e.stopImmediatePropagation(); login();
  }, true);

  window.__eluruGoogle = async function (token, err) {
    if (err || !token) {
      busy(false);
      if (err && !/Cancellation/i.test(err)) alert('Google login failed: ' + err);
      return;
    }
    try {
      var s = await load(true);
      var r = await s.a.signInWithCredential(s.auth, s.a.GoogleAuthProvider.credential(token));
      // the delivery pages read this copy of the user
      if (location.pathname.indexOf('/delivery/') === 0) {
        try { localStorage.setItem('deliveryUser', JSON.stringify({ uid: r.user.uid, name: r.user.displayName, email: r.user.email, photo: r.user.photoURL })); } catch (e) {}
      }
      // the customer login page keeps a copy of the user and creates the profile
      if (location.pathname === '/login.html') {
        try { localStorage.setItem('user', JSON.stringify(r.user)); } catch (e) {}
        var ref = s.f.doc(s.db, 'users', r.user.uid);
        var snap = await s.f.getDoc(ref);
        if (!snap.exists()) {
          await s.f.setDoc(ref, { name: r.user.displayName, email: r.user.email, photo: r.user.photoURL, createdAt: new Date() });
          location.href = 'accept.html';
        }
      }
      // other pages: the page's own onAuthStateChanged sends the user to the right screen
    } catch (e) {
      busy(false);
      alert('Login failed: ' + (e && e.message ? e.message : e));
    }
  };

  // ---- push alerts ----
  var uidNow = null;
  load(false).then(function (s) {
    s.a.onAuthStateChanged(s.auth, function (u) {
      uidNow = u ? u.uid : null;
      if (u) A.registerPush(u.uid);
    });
  }).catch(function () {});

  window.__eluruToken = async function (token) {
    if (!uidNow || !token) return;
    try {
      var s = await load(false);
      var data = { role: ROLE, updatedAt: Date.now() };
      data['tok_' + ROLE] = s.f.arrayUnion(token);
      await s.f.setDoc(s.f.doc(s.db, 'fcmTokens', uidNow), data, { merge: true });
    } catch (e) { console.log('push token save failed', e); }
  };
})();
