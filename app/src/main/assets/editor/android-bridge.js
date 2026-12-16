'use strict';
(() => {
 const bridge = window.__cnoteAndroidBridge;
 const base = window.cnote;
 const {language, translate: t, translateText} = window.cnoteEditorLanguage;
 const dialog = document.getElementById('dialog');
 const dialogTitle = document.getElementById('dialog-title');
 const dialogBody = document.getElementById('dialog-body');
 const dialogActions = document.getElementById('dialog-actions');
 const statusEl = document.getElementById('status');
 const countEl = document.getElementById('count');
 const contextEl = document.getElementById('context');
 const findBar = document.getElementById('note-find');
 const toolbar = document.getElementById('toolbar');

 let activeId = '';
 let lastGeneration = 0;
 let lastAccount = '';
 let pendingMissingResolve = null;

 const textEl = (tag, value) => {
  const el = document.createElement(tag);
  el.textContent = value;
  return el;
 };

 function enhanceConflictChanges() {
  const changes = dialogBody.querySelector('.conflict-changes');
  if (!changes) return;
  const first = changes.firstElementChild;
  if (!first || first.dataset.mobileEnhanced) return;
  first.dataset.mobileEnhanced = '1';
  dialog.classList.add('conflict-merge-dialog');
  const hint = dialogBody.querySelector('.conflict-hint');
  if (hint) hint.textContent = t('点击差异旁的标记，选择保留本地或云端内容');

  const rowTokens = row => {
   const codeEl = row.querySelector('.conflict-code-text');
   if (!codeEl) return null;
   const text = codeEl.textContent || '';
   const spans = [...codeEl.childNodes].map(node => ({
    text: node.textContent || '',
    isTag: node.nodeType === 1 && node.classList.contains('conflict-tag')
   }));
   return {codeEl, text, spans};
  };

  const paintRowDiff = (rowInfo, oppositeText) => {
   if (!rowInfo || oppositeText === undefined) return;
   const line = rowInfo.text;
   let firstDiff = 0;
   let lastDiff = line.length;
   while (firstDiff < line.length && firstDiff < oppositeText.length && line[firstDiff] === oppositeText[firstDiff]) firstDiff++;
   let commonEnd = 0;
   while (commonEnd < line.length - firstDiff && commonEnd < oppositeText.length - firstDiff && line[line.length - 1 - commonEnd] === oppositeText[oppositeText.length - 1 - commonEnd]) commonEnd++;
   lastDiff = line.length - commonEnd;
   if (firstDiff > 0 && /[\uDC00-\uDFFF]/.test(line[firstDiff] || '')) firstDiff--;
   if (lastDiff < line.length && /[\uDC00-\uDFFF]/.test(line[lastDiff] || '')) lastDiff++;
   if (firstDiff >= lastDiff) return;

   const fragment = document.createDocumentFragment();
   let offset = 0;
   for (const span of rowInfo.spans) {
    const token = span.text;
    const part = document.createElement('span');
    if (span.isTag) part.className = 'conflict-tag';
    const start = Math.max(0, firstDiff - offset);
    const end = Math.min(token.length, lastDiff - offset);
    if (start < end) {
     part.append(
      document.createTextNode(token.slice(0, start)),
      textEl('mark', token.slice(start, end)),
      document.createTextNode(token.slice(end))
     );
    } else {
     part.textContent = token;
    }
    fragment.append(part);
    offset += token.length;
   }
   rowInfo.codeEl.replaceChildren(fragment);
  };

  for (const section of changes.querySelectorAll('.conflict-change')) {
   const gutters = section.querySelectorAll('.conflict-gutter');
   if (gutters[0]) gutters[0].classList.add('mine');
   if (gutters[1]) gutters[1].classList.add('cloud');

   for (const side of ['mine', 'cloud']) {
    const button = section.querySelector(`.conflict-arrow.${side}`);
    const pane = section.querySelector(`.conflict-version.${side}`);
    if (button && !button.querySelector('.conflict-inline-symbol')) {
     const symbol = button.textContent || (side === 'mine' ? '→' : '←');
     const pressed = button.getAttribute('aria-pressed') === 'true';
     button.textContent = '';
     const sym = textEl('span', symbol);
     sym.className = 'conflict-arrow-symbol';
     const lbl = textEl('span', t(side === 'mine' ? '采用本地' : '采用云端'));
     lbl.className = 'conflict-arrow-label';
     const inline = textEl('span', pressed ? '✓' : (side === 'mine' ? '−' : '+'));
     inline.className = 'conflict-inline-symbol';
     inline.setAttribute('aria-hidden', 'true');
     button.append(sym, lbl, inline);
    }
    if (pane && button) {
     if (!pane.querySelector('.conflict-version-label')) {
      const label = textEl('span', t(side === 'mine' ? '本地' : '云端'));
      label.className = 'conflict-version-label';
      pane.prepend(label);
     }
     pane.onclick = () => button.click();
    }
   }

   const mineRows = [...section.querySelectorAll('.conflict-version.mine .conflict-code-row')].map(rowTokens);
   const cloudRows = [...section.querySelectorAll('.conflict-version.cloud .conflict-code-row')].map(rowTokens);
   if (mineRows.length || cloudRows.length) {
    const maxLen = Math.max(mineRows.length, cloudRows.length);
    for (let i = 0; i < maxLen; i++) {
     if (mineRows[i] && cloudRows[i]) {
      const mText = mineRows[i].text;
      const cText = cloudRows[i].text;
      paintRowDiff(mineRows[i], cText);
      paintRowDiff(cloudRows[i], mText);
     }
    }
   }
  }
 }

 function showMissingConflict(d) {
  if (dialog.open) dialog.close();
  dialog.classList.remove('conflict-merge-dialog', 'image-dialog');
  dialog.classList.add('conflict-dialog');
  dialogTitle.textContent = t("云端笔记已删除");
  const preview = document.createElement('div');
  preview.className = 'note-editor conflict-preview';
  preview.innerHTML = base.sanitize(d.local || '');
  const intro = textEl('p', t("“{title}”已从 OneDrive 删除。本机草稿仍保留，由你选择重新上传或移除本机副本。", {title: d.title || ''}));
  dialogBody.replaceChildren(intro, preview);
  dialogActions.replaceChildren();

  const resolve = choice => {
   for (const button of dialogActions.querySelectorAll('button')) button.disabled = true;
   pendingMissingResolve = {
    id: d.id,
    receive(result) {
     pendingMissingResolve = null;
     dialogTitle.textContent = t(result.ok ? "已应用你的选择" : "未能保存选择");
     const message = result.ok
      ? t(result.removed ? "已移除本机副本。" : "已保留本机内容，等待重新上传 OneDrive。")
      : t("{message}。本机草稿仍保留，请重新打开对比。", {message: result.message || ''});
     dialogBody.replaceChildren(textEl('p', message));
     if (!result.removed) dialogBody.append(preview);
     const done = textEl('button', t("完成"));
     done.type = 'button';
     done.onclick = () => dialog.close();
     dialogActions.replaceChildren(done);
    }
   };
   base.flushAll();
   window.ipc.postMessage(JSON.stringify({type: 'resolve', id: d.id, choice, revision: d.revision, etag: d.etag}));
   return false;
  };

  const buttons = [
   [t("稍后处理"), () => {}],
   [t("移除本机副本"), () => resolve('cloud')],
   [t("重新上传本机笔记"), () => resolve('mine'), 'primary']
  ];
  for (const [label, handler, cls] of buttons) {
   const b = textEl('button', label);
   b.type = 'button';
   if (cls) b.className = cls;
   b.onclick = () => { if (handler() !== false) dialog.close(); };
   dialogActions.append(b);
  }
  dialog.showModal();
 }

 dialog.addEventListener('cancel', e => {
  if (pendingMissingResolve) e.preventDefault();
 });
 dialog.addEventListener('close', () => {
  pendingMissingResolve = null;
  dialog.classList.remove('conflict-merge-dialog');
 });

 function translateElementStrings(root) {
  if (language !== 'en' || !root) return;
  const skip = node => node.nodeType === 1 && (node.id === 'editor' || node.classList?.contains('note-editor') || node.classList?.contains('conflict-content'));
  const walk = node => {
   if (skip(node)) return;
   if (node.nodeType === 3) {
    const next = translateText(node.nodeValue);
    if (next !== node.nodeValue) node.nodeValue = next;
    return;
   }
   if (node.nodeType === 1) {
    for (const attr of ['title', 'aria-label', 'placeholder']) {
     const val = node.getAttribute(attr);
     if (val) {
      const next = translateText(val);
      if (next !== val) node.setAttribute(attr, next);
     }
    }
    for (const child of node.childNodes) walk(child);
   }
  };
  walk(root);
 }

 if (language === 'en') {
  translateElementStrings(toolbar);
  translateElementStrings(findBar);
  translateElementStrings(statusEl);
  translateElementStrings(countEl);
 }

 let translating = false;
 const bodyObserver = new MutationObserver(() => {
  enhanceConflictChanges();
  if (language === 'en' && !translating) {
   translating = true;
   try {
    translateElementStrings(dialogTitle);
    translateElementStrings(dialogBody);
    translateElementStrings(dialogActions);
   } finally {
    translating = false;
   }
  }
 });
 bodyObserver.observe(dialogBody, {childList: true, subtree: true});
 if (language === 'en') {
  const uiObserver = new MutationObserver(mutations => {
   if (translating) return;
   translating = true;
   try {
    for (const m of mutations) translateElementStrings(m.target);
   } finally {
    translating = false;
   }
  });
  for (const el of [dialogTitle, dialogActions, statusEl, countEl, contextEl]) {
   uiObserver.observe(el, {childList: true, characterData: true, subtree: true});
  }
 }

 // Touch tap selects images without bringing up the soft keyboard.
 document.getElementById('document').addEventListener('pointerdown', e => {
  if (e.pointerType !== 'touch' || e.target?.tagName !== 'IMG') return;
  const ed = document.getElementById('editor');
  if (!ed || !ed.contains(e.target)) return;
  e.preventDefault();
  const range = document.createRange();
  range.selectNode(e.target);
  const s = getSelection();
  s.removeAllRanges();
  s.addRange(range);
  document.dispatchEvent(new Event('selectionchange'));
 });

 window.cnote = {
  ...base,
  setTheme(theme) {
   window.cnoteTheme.set(theme);
  },
  insertImage(src) {
   if (!src || !/^data:image\/(png|jpeg|webp|gif|bmp);base64,/i.test(src)) return;
   const ed = document.getElementById('editor');
   if (!ed || ed.contentEditable !== 'true') return;
   base.focusEditor();
   const img = document.createElement('img');
   img.src = src;
   img.alt = t("图片");
   document.execCommand('insertHTML', false, img.outerHTML);
   ed.dispatchEvent(new Event('input', {bubbles: true}));
  },
  dismissOverlay() {
   if (dialog.open) {
    const busy = pendingMissingResolve || (dialog.querySelector('.conflict-changes') && [...dialogActions.querySelectorAll('button')].every(b => b.disabled));
    if (!busy) dialog.close();
    return true;
   }
   if (findBar && !findBar.hidden) {
    findBar.querySelector('button:last-of-type')?.click();
    return true;
   }
   if (contextEl && !contextEl.hidden) {
    contextEl.hidden = true;
    return true;
   }
   const imageActions = document.getElementById('image-actions');
   if (imageActions && !imageActions.hidden) {
    document.getElementById('editor')?.dispatchEvent(new KeyboardEvent('keydown', {key: 'Escape', bubbles: true}));
    return true;
   }
   return false;
  },
  review(noteId) {
   base.flushAll();
   window.ipc.postMessage(JSON.stringify({type: 'conflict_view', id: noteId}));
  },
  action(type, data = {}) {
   if (type === 'switch_workspace' || type === 'review') base.flushAll();
   base.action(type, data);
  },
  receive(e) {
   if (!e || typeof e !== 'object') return;
   if (e.type === 'state') {
    if (e.cache_generation !== undefined) lastGeneration = Math.max(lastGeneration, e.cache_generation);
    if (e.cache_account !== undefined) lastAccount = e.cache_account;
   } else if (e.type === 'cache_reset') {
    if (e.generation !== undefined) lastGeneration = Math.max(lastGeneration, e.generation);
    if (e.account !== undefined) lastAccount = e.account;
   } else if (e.type === 'load') {
    activeId = e.id || '';
    if (e.id) {
     bridge.titles.set(e.id, e.title || '');
     bridge.seqs.set(e.id, 0);
    }
   } else if (e.type === 'saved') {
    if (e.id && typeof e.seq === 'number' && e.seq >= (bridge.seqs.get(e.id) || 0)) {
     bridge.seqs.set(e.id, e.seq);
     if (e.title !== undefined) bridge.titles.set(e.id, e.title);
    }
   } else if (e.type === 'invalidate') {
    if (e.id === activeId && !bridge.dirtyNotes.has(e.id)) {
     base.receive({type: 'load', id: null});
     activeId = '';
    }
    base.receive({type: 'cache_reset', generation: ++lastGeneration, account: lastAccount});
    return;
   } else if (e.type === 'dialog' && e.kind === 'conflict_result' && pendingMissingResolve && pendingMissingResolve.id === e.data?.id) {
    pendingMissingResolve.receive(e.data);
    return;
   } else if (e.type === 'dialog' && e.kind === 'conflict_view' && e.data?.missing) {
    showMissingConflict(e.data);
    return;
   }
   if (e.type === 'dialog' && e.kind === 'conflict_view' && e.data && e.data.local !== undefined && !bridge.dirtyNotes.has(e.data.id)) {
    // The host database can change out-of-band (sync, stale-resolve rejections); refresh the
    // cached note so the diff runs against the current local content instead of a stale copy.
    base.receive({type: 'load', id: e.data.id, title: e.data.title || '', html: e.data.local});
   }

   if (e.type === 'dialog' && e.kind !== 'conflict_view') {
    dialog.classList.remove('conflict-merge-dialog');
   }
   base.receive(e);
   if (e.type === 'dialog' && e.kind === 'conflict_view' && dialog.open && dialogBody.querySelector('.conflict-changes')) {
    dialog.classList.add('conflict-merge-dialog');
    enhanceConflictChanges();
   }
  }
 };

 bridge.readyAttached = true;
 if (bridge.readyPending) {
  bridge.readyPending = false;
  window.ipc.postMessage(JSON.stringify({type: 'ready'}));
 }
})();
