(() => {
  'use strict';

  const widget = document.querySelector('.t3l-chat');
  if (!widget) return;
  const mobile = matchMedia('(max-width: 768px), (hover: none) and (pointer: coarse)');
  const launcher = widget.querySelector('.t3l-chat-launcher');
  const panel = widget.querySelector('.t3l-chat-panel');
  const log = widget.querySelector('.t3l-chat-stream');
  const form = widget.querySelector('.t3l-chat-form');
  const input = form.querySelector('textarea');
  const status = widget.querySelector('.t3l-chat-notice');
  const feedback = widget.querySelector('.t3l-chat-feedback');
  const retryButton = widget.querySelector('.t3l-chat-retry');
  const suggestions = widget.querySelector('.t3l-chat-suggestions');
  const welcome = log.firstElementChild.cloneNode(true);
  const linkLabels = new Map([
    ['/menu', 'Xem thực đơn'], ['/faq', 'Xem câu hỏi thường gặp'], ['/contact', 'Liên hệ nhà hàng'],
    ['/about', 'Về T3L'], ['/reservations/new', 'Đến trang đặt bàn'], ['/login', 'Đăng nhập'],
    ['/account/reservations', 'Xem lịch đặt bàn'],
  ]);
  const appPath = new URL(widget.dataset.chatSession, location.href).pathname.replace(/\/chat\/session$/, '');
  const money = new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' });
  let session;
  let sessionRequest;
  let pending = false;
  let retry;

  function notice(text, operation) {
    text ||= session && !session.aiConfigured ? 'Đang trả lời bằng dữ liệu nhà hàng.' : '';
    status.textContent = text;
    feedback.hidden = !text;
    retry = operation;
    retryButton.hidden = !retry;
  }

  function focusLog() {
    log.scrollTop = log.scrollHeight;
  }

  function scrollToReply(target) {
    log.scrollTop += target.getBoundingClientRect().top - log.getBoundingClientRect().top - 8;
  }

  function addMessage(text, user = false) {
    const bubble = document.createElement('p');
    bubble.className = 't3l-chat-message' + (user ? ' is-user' : '');
    bubble.textContent = text;
    log.append(bubble);
    focusLog();
    return bubble;
  }

  function node(tag, text, className) {
    const element = document.createElement(tag);
    if (text != null) element.textContent = text;
    if (className) element.className = className;
    return element;
  }

  function choiceButton(choice, label = choice.label) {
    const button = node('button', label, 't3l-chat-choice');
    button.type = 'button';
    button.setAttribute('aria-label', choice.label);
    button.addEventListener('click', () => send(choice.label, choice.token));
    return button;
  }

  function dishImage(dish) {
    const image = node('img');
    const fallback = widget.dataset.chatPlaceholder;
    image.alt = '';
    image.loading = 'lazy';
    image.referrerPolicy = 'no-referrer';
    image.addEventListener('error', () => { image.src = fallback; }, { once: true });
    image.src = fallback;
    if (dish.image) {
      try {
        const url = new URL(dish.image, location.href);
        if (url.origin === location.origin || url.protocol === 'https:') image.src = url.href;
      } catch {
        // Keep the catalog placeholder for an invalid image.
      }
    }
    return image;
  }

  function mealCard(meal, action, remove, expanded) {
    const card = node('details', null, 't3l-chat-meal');
    card.open = expanded;
    const heading = node('summary');
    heading.append(node('strong', meal.label), node('span', money.format(meal.total)));
    const dishes = node('ul', null, 't3l-chat-meal-lines');
    for (const dish of meal.lines) {
      const item = node('li', null, 't3l-chat-dish');
      const details = node('div');
      details.append(node('small', dish.course), node('strong', dish.name),
        node('small', dish.quantity + ' phần × ' + money.format(dish.price)),
        node('span', money.format(dish.amount), 't3l-chat-line-amount'));
      item.append(dishImage(dish), details);
      if (remove?.[dish.id]) item.append(choiceButton(remove[dish.id], 'Bỏ'));
      dishes.append(item);
    }
    const totals = node('dl', null, 't3l-chat-totals');
    totals.append(node('dt', 'Trung bình mỗi người'), node('dd', money.format(meal.perGuest)));
    if (meal.remaining != null) totals.append(node('dt', 'Ngân sách còn lại'), node('dd', money.format(meal.remaining)));
    card.append(heading, dishes, totals);
    if (action) {
      const controls = node('div', null, 't3l-chat-actions');
      controls.append(choiceButton(action, 'Dùng để đặt món trước'));
      card.append(controls);
    }
    return card;
  }

  function choices(container, title, options) {
    if (!options?.length) return;
    const group = node('div', null, 't3l-chat-options');
    group.append(node('strong', title));
    const actions = node('div', null, 't3l-chat-actions');
    for (const option of options) {
      const label = option.deposit == null ? option.label : option.label + ' · Cọc ' + money.format(option.deposit);
      const button = choiceButton(option, label);
      button.setAttribute('aria-label', label);
      actions.append(button);
    }
    group.append(actions);
    container.append(group);
  }

  function bookingCard(booking, selected) {
    const card = node('section', null, 't3l-chat-booking');
    card.append(node('strong', 'Tóm tắt đặt bàn'));
    const summary = node('dl', null, 't3l-chat-totals');
    const date = booking.date.split('-').reverse().join('/');
    const values = [
      ['Ngày đến', date + ' · ' + booking.time.slice(0, 5)], ['Số khách', booking.guests],
      ['Bàn', 'Nhà hàng tự sắp xếp'],
      ['Món đặt trước', selected ? selected.meal.lines.length + ' loại món' : 'Chưa chọn'],
      ['Tổng tiền món', money.format(booking.foodTotal)], ['Cọc dự kiến', money.format(booking.deposit)]
    ];
    for (const [label, value] of values) summary.append(node('dt', label), node('dd', value));
    card.append(summary);
    return card;
  }

  function render(reply, restoredMessage) {
    log.querySelector('.t3l-chat-booking-details')?.remove();
    const first = restoredMessage ?? addMessage(reply.text);
    if (restoredMessage) restoredMessage.textContent = reply.text;
    const details = node('div', null, 't3l-chat-booking-details');
    const booking = reply.booking ? bookingCard(reply.booking, reply.selected) : null;
    if (booking) details.append(booking);
    if (reply.draftToken) details.append(draftActions(reply.draftToken));
    if (reply.selected) {
      const meal = mealCard(reply.selected.meal, null, reply.selected.remove, !booking);
      (booking ? details : log).append(meal);
    }
    (reply.menus ?? []).forEach((offer, index) => log.append(mealCard(offer.meal, offer.use, null, index === 0)));
    choices(details, 'Giờ gần nhất', reply.times);
    if (details.childElementCount) log.append(details);

    const actions = node('div', null, 't3l-chat-actions');
    for (const link of reply.links ?? []) {
      if (!linkLabels.has(link)) continue;
      const anchor = node('a', linkLabels.get(link));
      anchor.href = appPath + link;
      actions.append(anchor);
    }
    if (actions.childElementCount) log.append(actions);
    if (details.childElementCount || reply.menus?.length || reply.selected) {
      scrollToReply(booking ?? first);
    } else focusLog();
  }

  function draftActions(token) {
    const button = node('button', 'Mở biểu mẫu đã điền', 't3l-chat-draft');
    button.type = 'button';
    button.addEventListener('click', () => openDraft(button, token));
    const actions = node('div', null, 't3l-chat-actions');
    actions.append(button);
    return actions;
  }

  async function read(url, options) {
    const response = await fetch(url, { ...options, credentials: 'same-origin', cache: 'no-store',
      signal: AbortSignal.timeout(60000) }).catch(() => {
      throw new Error('Chưa kết nối được với trợ lý. Bạn vui lòng thử lại.');
    });
    const data = await response.json().catch(() => ({}));
    if (response.status === 403) session = undefined;
    if (!response.ok) {
      const error = new Error(response.status === 403 ? 'Phiên trò chuyện đã thay đổi. Vui lòng thử lại.'
        : data.error || 'Trợ lý đang gián đoạn. Bạn vui lòng thử lại.');
      error.status = response.status;
      throw error;
    }
    return data;
  }

  async function loadSession() {
    if (session) return session;
    sessionRequest ??= read(widget.dataset.chatSession).then(snapshot => {
      if (!snapshot.conversationAvailable) throw new Error('Chưa kết nối được lịch sử. Bạn vui lòng thử lại.');
      log.replaceChildren(welcome.cloneNode(true));
      for (const entry of snapshot.history) {
        addMessage(entry.user, true);
        addMessage(entry.reply);
      }
      suggestions.hidden = snapshot.history.length > 0;
      if (snapshot.activeReply) render(snapshot.activeReply, log.lastElementChild);
      session = snapshot;
      if (!pending) notice('');
      return session;
    }).finally(() => { sessionRequest = undefined; });
    return sessionRequest;
  }

  async function write(url, method, body, extraHeaders) {
    const state = await loadSession();
    const headers = { ...extraHeaders, [state.csrfHeader]: state.csrfToken };
    if (body) headers['Content-Type'] = 'application/json';
    return read(url, { method, headers, body: body ? JSON.stringify(body) : undefined });
  }

  async function postMessage(message, choice) {
    try {
      return await write(widget.dataset.chatMessages, 'POST', { text: message },
        choice ? { 'X-Chat-Choice': choice } : undefined);
    } catch (error) {
      if (!choice || (error.status !== 409 && error.status !== 403)) throw error;
      session = undefined;
      await loadSession();
      return null;
    }
  }

  function refreshConversation() {
    loadSession().then(() => {
      const booking = log.querySelector('.t3l-chat-booking');
      if (booking && !panel.hidden && !pending) scrollToReply(booking);
    }).catch(error => notice(error.message, refreshConversation));
  }

  function show(open, restoreFocus = true) {
    panel.hidden = !open;
    launcher.setAttribute('aria-expanded', String(open));
    if (open) {
      document.dispatchEvent(new CustomEvent('t3l:utility-open', { detail: 'chat' }));
      if (mobile.matches) panel.scrollIntoView({ block: 'nearest' });
      const target = matchMedia('(pointer: coarse)').matches ? log : input;
      target.focus({ preventScroll: true });
      refreshConversation();
    } else if (restoreFocus) {
      launcher.focus({ preventScroll: true });
      if (mobile.matches) launcher.scrollIntoView({ block: 'nearest' });
    }
  }

  async function send(message, choice) {
    if (pending || !message.trim()) return;
    pending = true;
    if (!choice && input.value.trim() === message) input.value = '';
    const submit = form.querySelector('[type=submit]');
    const controls = log.querySelectorAll('.t3l-chat-draft, .t3l-chat-choice');
    submit.disabled = true;
    controls.forEach(button => { button.disabled = true; });
    notice(choice ? 'Đang cập nhật lựa chọn…' : 'Trợ lý đang trả lời…');
    let bubble;
    try {
      await loadSession();
      bubble = addMessage(message, true);
      const reply = await postMessage(message, choice);
      if (!reply) {
        bubble?.remove();
        notice(session?.activeReply ? 'Danh sách đã cập nhật. Bạn hãy chọn lại phương án đang hiển thị.'
          : 'Lựa chọn đã hết hạn. Bạn hãy gửi lại yêu cầu cho trợ lý.');
        return;
      }
      log.querySelectorAll('.t3l-chat-draft, .t3l-chat-choice').forEach(button => button.remove());
      suggestions.hidden = true;
      notice('');
      render(reply);
    } catch (error) {
      bubble?.remove();
      if (!choice && !input.value) input.value = message;
      notice(error.message, () => send(message, choice));
    } finally {
      pending = false;
      submit.disabled = false;
      controls.forEach(button => { button.disabled = false; });
    }
  }

  async function openDraft(button, token) {
    if (pending) return;
    pending = true;
    button.disabled = true;
    notice('Đang kiểm tra lại chỗ trống…');
    try {
      const reply = await write(widget.dataset.chatDraft, 'POST', undefined, { 'X-Chat-Draft': token });
      const url = new URL(reply.url, location.href);
      if (url.origin !== location.origin || url.pathname !== appPath + '/reservations/new') {
        throw new Error('Không mở được biểu mẫu đặt bàn.');
      }
      location.assign(url.href);
    } catch (error) {
      button.disabled = false;
      if (error.status === 409 || error.status === 403) {
        session = undefined;
        try {
          const snapshot = await loadSession();
          notice(snapshot.activeReply ? error.message : 'Phiên đặt bàn đã hết hạn. Vui lòng gửi lại yêu cầu.');
        } catch (refreshError) {
          notice(refreshError.message, refreshConversation);
        }
      } else notice(error.message, () => openDraft(button, token));
    } finally {
      pending = false;
    }
  }

  launcher.addEventListener('click', () => show(panel.hidden));
  window.addEventListener('pageshow', event => {
    if (!event.persisted) return;
    session = undefined;
    if (!panel.hidden) refreshConversation();
  });
  retryButton.addEventListener('click', () => retry?.());
  widget.querySelector('.t3l-chat-close').addEventListener('click', () => show(false));
  document.addEventListener('t3l:utility-open', event => {
    if (event.detail === 'privacy' && !panel.hidden) show(false, false);
  });
  widget.addEventListener('keydown', event => {
    if (event.key === 'Escape' && !panel.hidden) {
      event.stopPropagation();
      show(false);
    }
  });
  form.addEventListener('submit', event => {
    event.preventDefault();
    send(input.value.trim());
  });
  input.addEventListener('keydown', event => {
    if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
      event.preventDefault();
      form.requestSubmit();
    }
  });
  suggestions.addEventListener('click', event => {
    const button = event.target.closest('[data-prompt]');
    if (button) send(button.dataset.prompt);
  });
  widget.querySelector('.t3l-chat-clear').addEventListener('click', async () => {
    if (pending || !window.confirm('Xóa lịch sử cuộc trò chuyện này?')) return;
    pending = true;
    try {
      await write(widget.dataset.chatSession, 'DELETE');
      log.replaceChildren(welcome.cloneNode(true));
      suggestions.hidden = false;
      notice('');
    } catch (error) {
      notice(error.message);
    } finally {
      pending = false;
    }
  });
})();
