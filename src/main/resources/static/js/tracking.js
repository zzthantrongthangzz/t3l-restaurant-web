(() => {
  const script = document.currentScript;
  const endpoint = script.dataset.endpoint;
  const queue = [];
  const activityWindow = 30000;
  const mobile = matchMedia('(max-width: 768px), (hover: none) and (pointer: coarse)');
  let choice = 'unset';
  let csrf;
  let preferences;
  let savingChoice = false;
  let preferenceVersion = 0;
  let currentMain;
  let page;
  let observer;
  let lastInteraction = performance.now();
  let lastTick = lastInteraction;
  let seconds = 0;
  let inFlight = false;
  let nextSend = 0;
  let banner;

  function pageKey() {
    const prefix = new URL(endpoint, location.href).pathname.replace(/\/tracking\/$/, '');
    const path = location.pathname.slice(prefix.length).replace(/\/$/, '') || '/';
    if (!document.querySelector('[data-nav-shell="public"]')) return null;
    return ({
      '/': 'home', '/menu': 'menu', '/about': 'about', '/contact': 'contact', '/faq': 'faq',
      '/reservations/new': 'booking', '/reservations/lookup': 'lookup', '/reservations/confirmation': 'confirmation',
      '/login': 'login', '/login/sms': 'login', '/login/recover': 'login', '/register': 'login',
      '/account': 'account', '/account/reservations': 'history',
      '/account/vouchers': 'vouchers', '/account/addresses': 'addresses', '/account/invoices': 'invoices'
    })[path] || (/^\/account\/reservations\/[^/]+\/preorder$/.test(path) ? 'preorder'
      : /^\/account\/addresses\/(new|\d+)$/.test(path) ? 'addresses' : null);
  }

  function record(type, data = {}) {
    if (choice !== 'allowed' || !page) return;
    queue.push({ id: eventId(), type, page, ...data });
    if (queue.length > 72) queue.shift();
    if (queue.length >= 20) void flush();
  }

  function eventId() {
    if (crypto.randomUUID) return crypto.randomUUID();
    const bytes = crypto.getRandomValues(new Uint8Array(16));
    bytes[6] = (bytes[6] & 15) | 64;
    bytes[8] = (bytes[8] & 63) | 128;
    const hex = Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('');
    return hex.replace(/^(........)(....)(....)(....)(............)$/, '$1-$2-$3-$4-$5');
  }

  function post(path, body, keepalive = false) {
    return fetch(endpoint + path, {
      method: 'POST', credentials: 'same-origin', keepalive,
      headers: { 'Content-Type': 'application/json', [csrf.header]: csrf.token },
      body: JSON.stringify(body)
    });
  }

  async function fetchPreference() {
    const response = await fetch(endpoint + 'preferences', { credentials: 'same-origin', cache: 'no-store' });
    if (!response.ok) throw Error();
    return response.json();
  }

  async function flush(leaving = false) {
    if (choice !== 'allowed' || !csrf || !queue.length || performance.now() < nextSend || (inFlight && !leaving)) return;
    const events = queue.splice(0, 24);
    if (!leaving) inFlight = true;
    try {
      const response = await post('events', { events }, leaving);
      if (response.status === 403) {
        queue.length = 0;
        void readPreference(true);
      } else if (response.status === 429 && !leaving) {
        nextSend = performance.now() + 60000;
        queue.unshift(...events);
      } else if (response.status >= 500 && !leaving) {
        nextSend = performance.now() + 20000;
        queue.unshift(...events);
      }
    } catch {
      if (!leaving && choice === 'allowed') {
        nextSend = performance.now() + 20000;
        queue.unshift(...events);
      }
    } finally {
      if (!leaving) inFlight = false;
    }
  }

  function tick() {
    const now = performance.now();
    if (choice === 'allowed' && document.visibilityState === 'visible' && document.hasFocus()) {
      seconds += Math.max(0, Math.min(now, lastInteraction + activityWindow) - lastTick) / 1000;
    }
    lastTick = now;
  }

  function checkpoint() {
    const whole = Math.min(15, Math.floor(seconds));
    if (whole > 0) record('ACTIVE', { seconds: whole });
    seconds = 0;
  }

  function switchPage(force = false) {
    const next = pageKey();
    const main = document.querySelector('main');
    if (!force && main === currentMain && page === next) return;
    tick();
    checkpoint();
    observer?.disconnect();
    page = next;
    currentMain = main;
    lastInteraction = lastTick = performance.now();
    if (choice !== 'allowed' || !page) return;
    record('PAGE_VIEW');
    if (page === 'vouchers') record('VOUCHER_VIEW');
    if (page === 'menu' || page === 'booking') void flush();
    if ('IntersectionObserver' in window) {
      observer = new IntersectionObserver(entries => {
        if (document.visibilityState !== 'visible') return;
        entries.filter(entry => entry.intersectionRatio >= .55).forEach(entry => {
          observer.unobserve(entry.target);
          const dishId = Number(entry.target.dataset.id);
          if (dishId > 0) record('DISH_VIEW', { dishId });
        });
      }, { threshold: .55 });
      document.querySelectorAll('.menu-card[data-id], [data-preorder-product][data-id]').forEach(card => observer.observe(card));
    }
  }

  function expandChoice(open, interactive = false) {
    if (!banner) return;
    const panel = banner.querySelector('#tracking-panel');
    const toggle = banner.querySelector('.tracking-toggle');
    panel.hidden = !open;
    toggle.setAttribute('aria-expanded', String(open));
    if (!interactive) return;
    if (open) {
      document.dispatchEvent(new CustomEvent('t3l:utility-open', { detail: 'privacy' }));
      if (mobile.matches) panel.scrollIntoView({ block: 'nearest' });
    } else {
      toggle.focus({ preventScroll: true });
      if (mobile.matches) toggle.scrollIntoView({ block: 'nearest' });
    }
  }

  function renderChoice() {
    if (!pageKey() || choice === 'disabled') {
      if (banner) {
        const utilities = banner.parentElement;
        banner.remove();
        if (!utilities.childElementCount) utilities.remove();
        banner = null;
      }
      return;
    }
    if (!banner) {
      let utilities = document.getElementById('site-utilities');
      if (!utilities) {
        utilities = document.createElement('aside');
        utilities.id = 'site-utilities';
        utilities.className = 'site-utilities';
        utilities.setAttribute('aria-label', 'Tiện ích trang web');
        utilities.tabIndex = -1;
        currentMain.after(utilities);
      }
      banner = document.createElement('div');
      banner.className = 'tracking-choice';
      banner.innerHTML = `
        <button type="button" class="tracking-toggle" aria-controls="tracking-panel" aria-expanded="false">Quyền riêng tư</button>
        <section id="tracking-panel" class="tracking-panel" aria-labelledby="tracking-title" hidden>
          <div class="tracking-panel-heading">
            <h2 id="tracking-title">Phân tích trải nghiệm</h2>
            <button type="button" class="tracking-collapse" aria-controls="tracking-panel">Thu gọn</button>
          </div>
          <p>Nếu đồng ý, T3L đo lượt xem và thao tác để cải thiện website. Dữ liệu lưu tối đa 90 ngày. Tin nhắn và nội dung cá nhân không được ghi nhận.</p>
          <div class="tracking-actions">
            <button type="button" data-tracking-choice="allow">Đồng ý</button>
            <button type="button" data-tracking-choice="deny">Từ chối</button>
          </div>
          <p class="tracking-status" role="status"></p>
        </section>`;
      utilities.prepend(banner);
      const panel = banner.querySelector('#tracking-panel');
      const toggle = banner.querySelector('.tracking-toggle');
      toggle.addEventListener('click', () => expandChoice(panel.hidden, true));
      panel.querySelector('.tracking-collapse').addEventListener('click', () => expandChoice(false, true));
      banner.addEventListener('keydown', event => {
        if (event.key !== 'Escape' || panel.hidden) return;
        event.stopPropagation();
        expandChoice(false, true);
      });
      banner.addEventListener('click', async event => {
        const control = event.target.closest('[data-tracking-choice]');
        if (!control || !csrf || savingChoice) return;
        const allowed = control.dataset.trackingChoice === 'allow';
        const selected = allowed ? 'allowed' : 'denied';
        if (choice === selected) return;
        const buttons = panel.querySelectorAll('[data-tracking-choice]');
        savingChoice = true;
        preferenceVersion++;
        buttons.forEach(button => { button.disabled = true; });
        const status = panel.querySelector('.tracking-status');
        status.textContent = 'Đang lưu lựa chọn…';
        try {
          let response = await post('preferences', { allowed });
          if (response.status === 403) {
            const state = await fetchPreference();
            csrf = state.token ? state : null;
            if (state.choice === 'disabled') {
              applyChoice('disabled');
              return;
            }
            if (csrf) response = await post('preferences', { allowed });
          }
          if (!response.ok) throw Error();
          applyChoice(selected);
        } catch {
          status.textContent = 'Chưa lưu được lựa chọn. Bạn có thể thử lại.';
        } finally {
          savingChoice = false;
          buttons.forEach(button => { button.disabled = false; });
        }
      });
      expandChoice(choice === 'unset' && !mobile.matches && !document.querySelector('.t3l-chat-launcher[aria-expanded="true"]'));
    }
    banner.querySelector('.tracking-status').textContent = choice === 'allowed'
      ? 'Phân tích đang bật. Bạn có thể tắt bất cứ lúc nào.' : choice === 'denied' ? 'Phân tích đang tắt.' : '';
    for (const control of banner.querySelectorAll('[data-tracking-choice]')) {
      const selected = control.dataset.trackingChoice === 'allow' ? 'allowed' : 'denied';
      control.setAttribute('aria-pressed', String(choice === selected));
    }
  }

  function applyChoice(selected) {
    const changed = choice !== selected;
    choice = selected;
    if (changed) {
      queue.length = 0;
      seconds = 0;
      nextSend = 0;
      lastInteraction = lastTick = performance.now();
    }
    switchPage(changed);
    renderChoice();
  }

  async function readPreference(refresh = false) {
    if (!pageKey() || savingChoice || (preferences && !refresh)) return preferences;
    const version = ++preferenceVersion;
    preferences = fetchPreference().then(state => {
      if (version !== preferenceVersion) return;
      csrf = state.token ? state : null;
      applyChoice(state.choice);
    }).catch(() => { if (version === preferenceVersion) preferences = null; });
    return preferences;
  }

  const normalize = text => text.toLocaleLowerCase('vi').normalize('NFD').replace(/\p{M}/gu, '').replace(/đ/g,'d').trim().replace(/ +/g,' ');
  let searchTimer;
  let lastSearch;
  document.addEventListener('input', event => {
    if (choice !== 'allowed' || !event.target.matches('#menu-search, [data-preorder-search]')) return;
    clearTimeout(searchTimer);
    const input = event.target;
    searchTimer = setTimeout(() => {
      if (!input.isConnected) return;
      const term = normalize(input.value);
      if (term.length < 2 || term.length > 40 || !/^[a-z ]+$/.test(term) || term === lastSearch) return;
      const catalog = input.closest('[data-preorder-picker]') || currentMain;
      if (![...catalog.querySelectorAll('[data-name]')].some(card => normalize(card.dataset.name).includes(term))) return;
      lastSearch = term;
      record('SEARCH', { term });
    }, 650);
  });
  document.addEventListener('click', event => {
    if (choice !== 'allowed') return;
    const button = event.target.closest('button');
    if (!button) return;
    if (button.matches('.t3l-chat-launcher[aria-expanded="true"]')) record('CHAT_OPEN');
    if (button.matches('.menu-categories [data-category]') && button.dataset.category) {
      record('CATEGORY', { term: button.textContent.trim() });
    }
    if (button.matches('[data-detail]')) {
      const dishId = Number(button.closest('[data-id]')?.dataset.id);
      if (dishId > 0) record('DISH_CLICK', { dishId });
    }
  });
  document.addEventListener('change', event => {
    if (event.target.matches('[data-preorder-category]') && event.target.value) record('CATEGORY', { term: event.target.value });
  });
  document.addEventListener('t3l:voucher-applied', () => record('VOUCHER_QUOTE'));
  document.addEventListener('t3l:cart', event => record(event.detail.type, {
    dishId: Number(event.detail.id), quantity: event.detail.quantity
  }));

  function onPage() {
    lastSearch = null;
    switchPage();
    if (csrf) renderChoice();
    else void readPreference();
  }

  function interaction() {
    if (choice !== 'allowed') return;
    tick();
    lastInteraction = performance.now();
  }

  for (const type of ['pointerdown', 'keydown', 'scroll']) {
    document.addEventListener(type, interaction, { passive: true, capture: true });
  }
  window.addEventListener('focus', () => { lastTick = lastInteraction = performance.now(); });
  window.addEventListener('blur', () => { checkpoint(); lastTick = performance.now(); });
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden') { checkpoint(); void flush(true); }
    lastTick = performance.now();
  });
  window.addEventListener('pagehide', () => { tick(); checkpoint(); void flush(true); });
  window.addEventListener('pageshow', event => { if (event.persisted) void readPreference(true); });
  document.addEventListener('t3l:page', onPage);
  document.addEventListener('t3l:utility-open', event => {
    if (event.detail === 'chat') expandChoice(false);
  });
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', onPage, { once: true });
  else onPage();
  window.setInterval(() => { tick(); checkpoint(); void flush(); }, 15000);
})();
