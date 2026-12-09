'use strict';
(() => {
 const {translate: t} = window.cnoteEditorLanguage;
 const bridge = window.__cnoteAndroidBridge = {
  readyAttached: false,
  readyPending: false,
  titles: new Map(),
  seqs: new Map(),
  dirtyNotes: new Set()
 };
 window.ipc = {
  postMessage(raw) {
   let data = null;
   try { data = JSON.parse(raw); } catch {}
   if (data?.type === 'ready' && !bridge.readyAttached) {
    bridge.readyPending = true;
    return;
   }
   if (data?.type === 'editing' && data.id) bridge.dirtyNotes.add(data.id);
   if (data?.type === 'settled' && data.id) bridge.dirtyNotes.delete(data.id);
   if (data?.type === 'export' && data.id && bridge.titles.has(data.id)) {
    data.title = bridge.titles.get(data.id);
    raw = JSON.stringify(data);
   }
   window.Android.postMessage(raw);
  }
 };
 window.cnoteTools = {
  compareNote(data) {
   return new Promise((resolve, reject) => {
    const worker = new Worker('compare.js');
    const timer = setTimeout(() => {
     worker.terminate();
     reject(Error(t("对比超时，可稍后重试或选择整篇版本")));
    }, 6000);
    const finish = () => {
     clearTimeout(timer);
     worker.terminate();
    };
    worker.onmessage = e => {
     finish();
     e.data.error ? reject(Error(e.data.error)) : resolve(e.data.parts);
    };
    worker.onerror = () => {
     finish();
     reject(Error(t("无法计算差异，可选择整篇版本")));
    };
    worker.postMessage(data);
   });
  }
 };
})();
