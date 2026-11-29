window.t3lPage.register(({ signal }) => {
  const period = document.querySelector('[data-analytics-period]');
  if (!period) return;
  const dates = [...period.form.querySelectorAll('[data-analytics-date]')];
  function syncDates() {
    const custom = period.value === 'custom';
    for (const field of dates) {
      field.hidden = !custom;
      field.querySelector('input').disabled = !custom;
    }
  }
  syncDates();
  period.addEventListener('change', syncDates, { signal });

  const trend = document.querySelector('[data-analytics-trend]');
  if (!trend) return;
  const canvas = trend.querySelector('canvas');
  const context = canvas.getContext('2d');
  if (!context) {
    trend.querySelector('details').open = true;
    return;
  }
  const reading = trend.querySelector('[data-trend-reading]');
  const points = [...trend.querySelectorAll('[data-trend-point]')]
    .map(row => ({ label: row.dataset.label, count: Number(row.dataset.count) }));
  const number = new Intl.NumberFormat('vi-VN');
  const margin = { left: 44, right: 15, top: 17, bottom: 29 };
  const max = Math.max(...points.map(point => point.count), 1);
  const unit = Math.max(1, Math.ceil(max / 4));
  const scale = Math.ceil(max / unit) * unit;
  let selected = -1;
  let width = 0;
  let height = 0;
  let plotWidth = 0;
  let plotHeight = 0;

  const x = index => margin.left + (points.length === 1 ? .5 : index / (points.length - 1)) * plotWidth;
  const y = value => margin.top + (1 - value / scale) * plotHeight;
  const shortDate = label => label.length === 10 ? label.slice(8) + '/' + label.slice(5, 7) : label;

  function draw() {
    const bounds = canvas.getBoundingClientRect();
    width = bounds.width;
    height = bounds.height;
    if (width < 90 || height < 60) return;
    const ratio = window.devicePixelRatio || 1;
    canvas.width = Math.round(width * ratio);
    canvas.height = Math.round(height * ratio);
    context.setTransform(ratio, 0, 0, ratio, 0, 0);
    plotWidth = width - margin.left - margin.right;
    plotHeight = height - margin.top - margin.bottom;
    const style = getComputedStyle(canvas);
    const muted = style.getPropertyValue('--text-muted').trim();
    const border = style.getPropertyValue('--border').trim();
    const accent = style.getPropertyValue('--accent-text').trim();
    context.font = '11px ' + style.fontFamily;
    context.textBaseline = 'middle';
    context.textAlign = 'right';
    for (let value = 0; value <= scale; value += unit) {
      context.beginPath();
      context.strokeStyle = border;
      context.moveTo(margin.left, y(value));
      context.lineTo(width - margin.right, y(value));
      context.stroke();
      context.fillStyle = muted;
      context.fillText(number.format(value), margin.left - 6, y(value), margin.left - 8);
    }
    context.textAlign = 'center';
    const labels = Math.min(points.length, Math.max(2, Math.floor(plotWidth / 55)));
    for (let tick = 0; tick < labels; tick++) {
      const index = labels === 1 ? 0 : Math.round(tick * (points.length - 1) / (labels - 1));
      const position = Math.min(width - 21, Math.max(21, x(index)));
      context.fillText(shortDate(points[index].label), position, height - 10);
    }
    context.beginPath();
    context.strokeStyle = accent;
    context.lineWidth = 2;
    context.lineJoin = 'round';
    points.forEach((point, index) => context[index === 0 ? 'moveTo' : 'lineTo'](x(index), y(point.count)));
    context.stroke();
    context.fillStyle = accent;
    if (points.length <= 32) {
      points.forEach((point, index) => {
        context.beginPath();
        context.arc(x(index), y(point.count), 2.5, 0, 2 * Math.PI);
        context.fill();
      });
    }
    if (selected >= 0) {
      context.beginPath();
      context.arc(x(selected), y(points[selected].count), 5, 0, 2 * Math.PI);
      context.fill();
    }
  }

  function select(index) {
    selected = index;
    reading.hidden = index < 0;
    if (index >= 0) reading.textContent = points[index].label + ' · ' + number.format(points[index].count) + ' lượt xem';
    draw();
  }

  canvas.hidden = false;
  canvas.addEventListener('pointermove', event => {
    if (!plotWidth) return;
    const position = (event.offsetX - margin.left) / plotWidth;
    const index = Math.max(0, Math.min(points.length - 1, Math.round(position * (points.length - 1))));
    if (index !== selected) select(index);
  }, { signal });
  canvas.addEventListener('pointerleave', () => select(-1), { signal });
  canvas.addEventListener('blur', () => select(-1), { signal });
  canvas.addEventListener('keydown', event => {
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
    event.preventDefault();
    const index = selected < 0 ? 0 : selected + (event.key === 'ArrowLeft' ? -1 : 1);
    select(Math.max(0, Math.min(points.length - 1, index)));
  }, { signal });
  const resize = new ResizeObserver(draw);
  resize.observe(canvas);
  const theme = new MutationObserver(draw);
  theme.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] });
  signal.addEventListener('abort', () => { resize.disconnect(); theme.disconnect(); }, { once: true });
});
