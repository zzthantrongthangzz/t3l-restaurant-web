window.t3lPage.register(({ signal, state }) => {
  const main = document.querySelector('main[data-pos]');
  if (!main) return;

  const path = location.pathname;
  const saved = state.pos?.path === path ? state.pos : {};
  const filters = main.querySelector('[data-pos-filters]');
  const search = main.querySelector('[data-pos-search]');
  const status = main.querySelector('[data-pos-status]');
  const categories = [...main.querySelectorAll('[data-pos-category]')];
  const scrollAreas = [...main.querySelectorAll('[data-pos-scroll]')];
  const voucher = main.querySelector('#pos-voucher-code');
  let category = saved.category ?? '';

  if (filters) {
    const empty = main.querySelector('[data-pos-no-results]');
    const normalize = value => value.toLocaleLowerCase('vi').normalize('NFD').replace(/\p{M}/gu, '').replaceAll('đ', 'd');
    const cards = [...main.querySelectorAll('[data-pos-name]')].map(node => ({ node, name: normalize(node.dataset.posName) }));
    const filter = () => {
      const words = normalize(search.value).trim().split(/\s+/);
      let visible = 0;
      for (const { node, name } of cards) {
        node.hidden = !words.every(word => name.includes(word))
          || !!status?.value && status.value !== node.dataset.posState
          || !!category && category !== node.dataset.posDishCategory;
        if (!node.hidden) visible++;
      }
      empty.hidden = visible > 0;
      for (const button of categories) button.setAttribute('aria-pressed', String(button.dataset.posCategory === category));
    };
    const filterFromStart = () => {
      main.querySelector('[data-pos-scroll="menu"]')?.scrollTo({ top: 0 });
      filter();
    };
    if (status) status.value = saved.status ?? '';
    if (!categories.some(button => button.dataset.posCategory === category)) category = '';
    search.value = saved.query ?? '';
    search.addEventListener('input', filterFromStart, { signal });
    status?.addEventListener('change', filter, { signal });
    for (const button of categories) {
      button.addEventListener('click', () => {
        category = button.dataset.posCategory;
        filterFromStart();
      }, { signal });
    }
    filters.hidden = false;
    filter();
  }

  main.addEventListener('error', ({ target }) => {
    if (target instanceof HTMLImageElement && target.dataset.posFallback && target.getAttribute('src') !== target.dataset.posFallback) {
      target.src = target.dataset.posFallback;
    }
  }, { capture: true, signal });
  for (const image of main.querySelectorAll('[data-pos-fallback]')) {
    if (image.complete && !image.naturalWidth) image.src = image.dataset.posFallback;
  }

  document.addEventListener('t3l:page-save', ({ detail }) => {
    const active = document.activeElement;
    detail.pos = {
      path, category, query: search?.value, status: status?.value, voucher: voucher?.value,
      focus: main.contains(active) ? active.id : '',
      scroll: Object.fromEntries(scrollAreas.map(area => [area.dataset.posScroll, area.scrollTop]))
    };
  }, { signal });
  if (voucher && main.querySelector('.staff-notice.is-error[role="alert"]')) voucher.value = saved.voucher ?? '';
  for (const area of scrollAreas) area.scrollTop = saved.scroll?.[area.dataset.posScroll] ?? 0;
  if (saved.focus) {
    const control = document.getElementById(saved.focus);
    if (control && !control.disabled) control.focus({ preventScroll: true });
    else if (saved.focus === 'pos-finalize') {
      main.querySelector('#pos-print')?.focus();
    }
  }

  const loading = main.querySelector('.pos-busy');
  if (loading) {
    const updateLoading = () => { loading.hidden = !main.hasAttribute('aria-busy'); };
    const observer = new MutationObserver(updateLoading);
    observer.observe(main, { attributes: true, attributeFilter: ['aria-busy'] });
    signal.addEventListener('abort', () => observer.disconnect(), { once: true });
  }
  window.addEventListener('submit', event => {
    if (main.contains(event.target) && event.target.method === 'post'
        && main.matches('[aria-busy="true"], [data-pos-stale]')) {
      event.preventDefault();
      event.stopImmediatePropagation();
    }
  }, { capture: true, signal });

  const cash = main.querySelector('[data-pos-cash]');
  if (cash) {
    const due = BigInt(cash.dataset.balance);
    const input = cash.elements.tendered;
    const received = cash.elements.received;
    const submit = cash.querySelector('button[type=submit]');
    const suggestions = cash.querySelector('.pos-cash-suggestions');
    const output = cash.querySelector('output');
    const maximum = 9999999999999999n;
    const money = value => new Intl.NumberFormat('vi-VN').format(value) + ' đ';
    const roundUp = unit => ((due + unit - 1n) / unit) * unit;
    const suggested = [...new Set([roundUp(10_000n), roundUp(50_000n), roundUp(100_000n),
      roundUp(100_000n) + 100_000n, roundUp(500_000n)])]
      .filter(value => value <= maximum).sort((a, b) => a < b ? -1 : 1).slice(0, 3);
    const update = () => {
      const validInput = /^[0-9]{1,16}$/.test(input.value);
      const tendered = validInput ? BigInt(input.value) : 0n;
      const sufficient = validInput && tendered >= due;
      output.value = sufficient ? money(tendered - due) : validInput ? 'Chưa đủ tiền' : '—';
      input.setCustomValidity(validInput && !sufficient ? 'Tiền khách đưa chưa đủ.' : '');
      submit.disabled = !sufficient || !received.checked;
    };
    for (const amount of suggested) {
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'staff-button is-outline';
      button.textContent = money(amount);
      button.addEventListener('click', () => {
        input.value = amount.toString();
        received.checked = false;
        update();
      }, { signal });
      suggestions.append(button);
    }
    suggestions.hidden = !suggested.length;
    input.addEventListener('input', () => { received.checked = false; update(); }, { signal });
    received.addEventListener('change', update, { signal });
    update();
  }

  const payment = main.querySelector('[data-pos-payment]');
  if (!payment || payment.dataset.paymentState === 'PAID') return;
  const qr = payment.querySelector('[data-pos-payment-qr]');
  if (qr) {
    const showQrError = () => {
      qr.hidden = true;
      payment.querySelector('[data-pos-qr-error]').hidden = false;
    };
    qr.addEventListener('error', showQrError, { signal });
    if (qr.complete && !qr.naturalWidth) showQrError();
  }
  let polling = false;
  const poll = async () => {
    if (polling || document.hidden || main.hasAttribute('aria-busy')) return;
    polling = true;
    try {
      const response = await fetch(payment.dataset.paymentStatusUrl, {
        cache: 'no-store', headers: { Accept: 'application/json' }, signal
      });
      if (!response.ok || response.redirected) return;
      const current = await response.json();
      if (!signal.aborted && !main.hasAttribute('aria-busy') && (current.status !== payment.dataset.paymentState
          || current.paymentCode !== (payment.dataset.paymentCode ?? '') || current.invoiceVersion !== payment.dataset.invoiceVersion)) {
        location.reload();
      }
    } catch {
      // Keep the last verified state visible until the next status refresh.
    } finally {
      polling = false;
    }
  };
  const timer = window.setInterval(poll, 5000);
  signal.addEventListener('abort', () => window.clearInterval(timer), { once: true });
  document.addEventListener('visibilitychange', poll, { signal });
});
