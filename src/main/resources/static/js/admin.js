window.t3lPage.register(({ signal }) => {
  document.addEventListener('submit', event => {
    const message = event.submitter?.dataset.confirm;
    if (message && !window.confirm(message)) event.preventDefault();
  }, { capture: true, signal });

  const adminMenu = document.querySelector('.admin-toggle');
  if (adminMenu) {
    const navigation = document.getElementById(adminMenu.getAttribute('aria-controls'));
    navigation.querySelector('.admin-nav-link[aria-current="page"]')?.closest('.admin-nav-group')?.setAttribute('open', '');
    const small = matchMedia('(max-width: 900px)');
    const update = (open) => {
      adminMenu.hidden = !small.matches;
      adminMenu.setAttribute('aria-expanded', String(small.matches && open));
      navigation.toggleAttribute('data-collapsed', small.matches && !open);
    };
    update(false);
    small.addEventListener('change', () => update(false), { signal });
    adminMenu.addEventListener('click', () => update(adminMenu.getAttribute('aria-expanded') !== 'true'), { signal });
    document.addEventListener('keydown', event => {
      if (event.key === 'Escape' && adminMenu.getAttribute('aria-expanded') === 'true') {
        update(false);
        adminMenu.focus();
      }
    }, { signal });
  }

  const revenueChart = document.querySelector('.admin-bars');
  if (revenueChart) {
    // If the chart has to scroll, put the latest periods in view initially and after resizing.
    const latestPeriods = new ResizeObserver(() => {
      revenueChart.scrollLeft = Math.max(0, revenueChart.scrollWidth - revenueChart.clientWidth);
    });
    latestPeriods.observe(revenueChart);
    signal.addEventListener('abort', () => latestPeriods.disconnect(), { once: true });
  }

  const dishImage = document.getElementById('dish-editor-image');
  if (dishImage) {
    const imagePreview = document.getElementById('dish-editor-preview');
    const original = imagePreview.src;
    let previewUrl;
    dishImage.addEventListener('change', () => {
      if (previewUrl) URL.revokeObjectURL(previewUrl);
      const image = dishImage.files[0];
      previewUrl = image ? URL.createObjectURL(image) : null;
      imagePreview.src = previewUrl || original;
    });
    signal.addEventListener('abort', () => { if (previewUrl) URL.revokeObjectURL(previewUrl); }, { once: true });
  }
});
