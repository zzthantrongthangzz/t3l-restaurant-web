window.t3lPage.register(({ signal }) => {
  const notices = [...document.querySelectorAll('[data-pending-bookings]')];
  if (!notices.length) return;

  const endpoint = notices[0].dataset.endpoint;
  const liveRegion = document.querySelector('[data-staff-notification-status]');
  let request;

  const refresh = async () => {
    request?.abort();
    request = new AbortController();
    try {
      const response = await fetch(endpoint, {
        credentials: 'same-origin',
        cache: 'no-store',
        headers: { Accept: 'application/json' },
        signal: request.signal
      });
      if (!response.ok) return;
      const result = await response.json();
      const count = Math.max(0, Number(result.count) || 0);
      const breakdown = `${result.confirmation} chờ xác nhận · ${result.deposit} chờ cọc / đối soát`;
      const label = count ? `${count} yêu cầu đặt bàn đang chờ. ${breakdown}.` : 'Không có yêu cầu đặt bàn đang chờ.';
      for (const notice of notices) {
        const countLabel = notice.querySelector('[data-pending-count]');
        if (notice.getAttribute('aria-label') !== label) notice.setAttribute('aria-label', label);
        if (notice.hasAttribute('data-staff-notification')) {
          countLabel.dataset.count = count > 99 ? '99+' : String(count);
          countLabel.hidden = count === 0;
          notice.title = label;
        } else {
          const description = notice.querySelector('[data-pending-breakdown]');
          if (countLabel.textContent !== String(count)) countLabel.textContent = String(count);
          if (description && description.textContent !== breakdown) description.textContent = breakdown;
          notice.hidden = count === 0;
        }
      }
      if (liveRegion && liveRegion.textContent !== label) liveRegion.textContent = label;
    } catch (error) {
      if (error.name !== 'AbortError') console.warn('Không thể cập nhật số yêu cầu đặt bàn đang chờ.', error);
    }
  };

  refresh();
  const timer = window.setInterval(refresh, 5000);
  signal.addEventListener('abort', () => {
    window.clearInterval(timer);
    request?.abort();
  }, { once: true });
});
