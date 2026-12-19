// Ruang tunggu di server Natara (Cloudflare): chat bersama + menonton siaran host (480p) lewat Cloudflare Realtime.
// Dipakai halaman tamu dan halaman moderator.
(function () {
  const BASES = ['https://api.natara-studio.my.id', 'https://natara-thumbnail.natara-studio.workers.dev'];
  let base = BASES[0];
  const rotate = () => { base = BASES[(BASES.indexOf(base) + 1) % BASES.length]; };

  async function post(path, body, token) {
    for (let i = 0; i < BASES.length; i++) {
      try {
        const r = await fetch(base + path, {
          method: 'POST',
          headers: Object.assign({ 'content-type': 'application/json' }, token ? { authorization: 'Bearer ' + token } : {}),
          body: JSON.stringify(body),
        });
        let j = {}; try { j = await r.json(); } catch (e) {}
        return { status: r.status, body: j };
      } catch (e) { rotate(); }
    }
    throw new Error('server');
  }

  /** Sambungan WebSocket ke ruang tunggu. role: guest | mod. */
  function open(room, role, name, opts) {
    opts = opts || {};
    let ws = null, closed = false, backoff = 2000;
    const api = {
      send(o) { if (ws && ws.readyState === 1) { ws.send(JSON.stringify(o)); return true; } return false; },
      chat(text) { return api.send({ t: 'chat', text: String(text).slice(0, 300) }); },
      cmd(type, data) { return api.send({ t: 'cmd', type, data: data || {} }); },
      close() { closed = true; try { ws && ws.close(); } catch (e) {} },
    };
    async function connect() {
      if (closed) return;
      let q = '?role=' + role + '&name=' + encodeURIComponent(name || '');
      if (opts.token) { const t = await opts.token(); if (t) q += '&token=' + encodeURIComponent(t); }
      ws = new WebSocket(base.replace('https://', 'wss://') + '/v1/room/' + encodeURIComponent(room) + '/ws' + q);
      ws.onopen = () => { backoff = 2000; opts.onOpen && opts.onOpen(); };
      ws.onmessage = (e) => { let m; try { m = JSON.parse(e.data); } catch (x) { return; } opts.onMessage && opts.onMessage(m); };
      ws.onclose = () => {
        if (closed) return;
        rotate();
        setTimeout(connect, backoff); backoff = Math.min(backoff * 2, 30000);
      };
    }
    connect();
    return api;
  }

  /** Menonton siaran ruang tunggu. Mengembalikan { stop() }. */
  function watch(room, videoEl, onStatus, audioOnly) {
    let pc = null, beat = null, stopped = false, mode = 'video';
    const status = (t) => onStatus && onStatus(t);
    async function start(ao) {
      stopInner();
      const res = await post('/v1/sfu/pull', { room, audioOnly: !!ao }).catch(() => null);
      if (stopped) return;
      if (!res) { status('Siaran ruang tunggu belum bisa dibuka.'); return; }
      if (res.status === 404) { status('Host belum menyalakan siaran ruang tunggu.'); return; }
      if (res.status === 503) { status('Siaran ruang tunggu dimatikan sementara sampai bulan depan.'); return; }
      if (res.status !== 200) { status('Siaran ruang tunggu belum bisa dibuka.'); return; }
      mode = res.body.mode || 'video';
      pc = new RTCPeerConnection({ iceServers: [{ urls: 'stun:stun.cloudflare.com:3478' }], bundlePolicy: 'max-bundle' });
      const stream = new MediaStream();
      pc.ontrack = (e) => { stream.addTrack(e.track); videoEl.srcObject = stream; videoEl.play && videoEl.play().catch(() => {}); };
      pc.onconnectionstatechange = () => { if (pc && pc.connectionState === 'failed' && !stopped) setTimeout(() => start(mode === 'audio'), 3000); };
      await pc.setRemoteDescription({ type: 'offer', sdp: res.body.sdp });
      const ans = await pc.createAnswer();
      await pc.setLocalDescription(ans);
      await post('/v1/sfu/answer', { sessionId: res.body.sessionId, sdp: pc.localDescription.sdp });
      status(mode === 'audio' ? 'Mendengarkan siaran (suara saja, menghemat jatah).' : 'Menonton siaran langsung.');
      beat = setInterval(async () => {
        const r = await post('/v1/sfu/beat', { mode }).catch(() => null);
        const m = r && r.body && r.body.mode;
        if (m === 'audio' && mode === 'video') start(true);
        if (m === 'off') { stopInner(); status('Siaran ruang tunggu dimatikan sementara sampai bulan depan.'); }
      }, 60000);
    }
    function stopInner() {
      if (beat) clearInterval(beat); beat = null;
      if (pc) { try { pc.close(); } catch (e) {} pc = null; }
      videoEl.srcObject = null;
    }
    start(audioOnly);
    return { stop() { stopped = true; stopInner(); } };
  }

  window.NataraRoom = { open, watch, post };
})();
