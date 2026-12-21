(function phoneMain() {
  const encoder = new TextEncoder();
  const encode = bytes => btoa(String.fromCharCode(...new Uint8Array(bytes))).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '');
  const decode = text => Uint8Array.from(atob(text.replaceAll('-', '+').replaceAll('_', '/')), c => c.charCodeAt(0));
  const input = document.getElementById('key'), send = document.getElementById('send'), status = document.getElementById('status');
  const session = location.pathname.split('/')[2];
  const pk = new URLSearchParams(location.hash.slice(1)).get('pk');
  // Keep the QR public key only in memory and out of browser history/referrers.
  history.replaceState(null, '', location.pathname);
  const messages = { applying: 'TV проверяет и применяет ключ…', confirmation: 'Ключ отправлен. TV ждёт подтверждения — нажмите OK на пульте.', done: 'Готово! Ключ добавлен на TV.', invalid: 'Неверный ключ или ссылка. Получите новый QR на TV.', unauthorized: 'Ключ недействителен, уже использован или подписка истекла. Получите TV-ключ у бота.', expired_subscription: 'Подписка истекла.', network: 'TV не смог обратиться к серверу. Проверьте сеть и получите новый QR.', failed: 'Не удалось применить ключ. Получите новый QR на TV.', cancelled: 'Подключение отменено на TV.' };
  let publicKey, submitted = false;
  const deadline = Date.now() + 180000;
  const receipt = encode(crypto.getRandomValues(new Uint8Array(32)));
  async function request(action, body) {
    const response = await fetch('/api/' + session + '/' + action, { method: body ? 'POST' : 'GET', headers: { Authorization: 'Bearer ' + receipt, ...(body ? { 'Content-Type': 'application/json' } : {}) }, body: body ? JSON.stringify(body) : undefined, cache: 'no-store', redirect: 'error', signal: AbortSignal.timeout(12000) });
    if (!response.ok) { const e = new Error(); e.status = response.status; throw e; }
    return response.json();
  }
  function plausible(raw) {
    const normalized = raw.replace(/[\s\u200B\u200C\u200D\uFEFF]/gu, '');
    if (/^[A-Za-z0-9_-]{8,64}$/.test(normalized)) return true;
    try {
      const u = new URL(raw.trim());
      if (u.protocol === 'wgkeybot:' && u.hostname === 'config' && !u.hash && !u.username && !u.password && !u.port && !u.pathname) {
        if (u.searchParams.has('data')) return /^[A-Za-z0-9_-]+$/.test(u.searchParams.get('data'));
        return /^[A-Za-z0-9_-]{8,64}$/.test(u.searchParams.get('token') || '');
      }
      return ['https:', 'http:'].includes(u.protocol) && u.hostname === 'key.shadowgate.online' && /^[A-Za-z0-9_-]{8,64}$/.test(u.searchParams.get('token') || u.pathname.split('/').pop());
    } catch { return false; }
  }
  document.getElementById('form').addEventListener('submit', async event => {
    event.preventDefault(); if (submitted || !publicKey) return;
    let raw = input.value;
    if (!plausible(raw) || encoder.encode(raw).length > 32768) { status.textContent = 'Неверный формат ключа или ссылки.'; return; }
    submitted = true; send.disabled = true;
    try {
      const pair = await crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits']);
      const shared = await crypto.subtle.deriveBits({ name: 'ECDH', public: publicKey }, pair.privateKey, 256);
      const base = await crypto.subtle.importKey('raw', shared, 'HKDF', false, ['deriveKey']);
      new Uint8Array(shared).fill(0);
      const key = await crypto.subtle.deriveKey({ name: 'HKDF', hash: 'SHA-256', salt: encoder.encode(session), info: encoder.encode('wgkeybot-pair-v1') }, base, { name: 'AES-GCM', length: 256 }, false, ['encrypt']);
      const nonce = crypto.getRandomValues(new Uint8Array(12));
      const plaintext = encoder.encode(raw); raw = ''; input.value = '';
      let encrypted;
      try { encrypted = await crypto.subtle.encrypt({ name: 'AES-GCM', iv: nonce, additionalData: encoder.encode(session) }, key, plaintext); }
      finally { plaintext.fill(0); }
      await request('message', { pk: encode(await crypto.subtle.exportKey('spki', pair.publicKey)), nonce: encode(nonce), ciphertext: encode(encrypted) });
      status.textContent = messages.confirmation;
      while (Date.now() < deadline) {
        await new Promise(resolve => setTimeout(resolve, 1500));
        const result = await request('result');
        status.textContent = messages[result.status] || 'Ожидаем TV…';
        if (!['confirmation', 'applying'].includes(result.status)) return;
      }
      status.textContent = 'Время QR истекло. Получите новый QR на TV.';
    } catch (error) {
      input.value = '';
      status.textContent = error.status === 410 ? 'Время QR истекло. Получите новый QR на TV.' : error.status === 409 ? 'Этот QR уже использован другим телефоном. Получите новый QR.' : 'Сеть недоступна или передача прервана. Проверьте TV и получите новый QR.';
    } finally { raw = ''; publicKey = null; }
  });
  (async () => {
    try {
      if (!/^[A-Za-z0-9_-]{43}$/.test(session) || !/^[A-Za-z0-9_-]{122}$/.test(pk || '')) throw Error();
      publicKey = await crypto.subtle.importKey('spki', decode(pk), { name: 'ECDH', namedCurve: 'P-256' }, false, []);
      status.textContent = 'Готово к отправке. После отправки подтвердите действие пультом TV.'; send.disabled = false;
    } catch { status.textContent = 'Неверный QR. Отсканируйте новый QR на TV.'; }
  })();
})();