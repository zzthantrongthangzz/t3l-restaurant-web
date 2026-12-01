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
      const collect = main.querySelector('#pos-collect');
      collect?.focus({ preventScroll: true });
      if (collect) main.querySelector('#checkout')?.scrollIntoView({ block: 'nearest' });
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
});
