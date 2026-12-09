'use strict';
(() => {
 const language = window.Android?.editorLanguage?.() === 'en' ? 'en' : 'zh-Hans';
 document.documentElement.lang = language;
 const english = {
  "正在打开…": "Opening…",
  "图片地址无效，无法复制。": "Could not copy the image. Its address is invalid.",
  "正在复制图片，成功后从笔记移除…": "Copying before removing the image from this note…",
  "正在复制图片…": "Copying the image…",
  "滚动查看图片 · 返回键关闭": "Scroll to view · Back to close",
  "滚动查看图片 · Esc 关闭": "Scroll to view · Back to close",
  "笔记图片": "Note image",
  "图片加载失败，请检查网络后重试。": "Could not load the image. Check your connection and try again.",
  "查看图片": "View image",
  "缩小": "Zoom out",
  "放大": "Zoom in",
  "原始尺寸": "Actual size",
  "适应窗口": "Fit to window",
  "关闭": "Close",
  "待办事项": "To-do",
  "取消": "Cancel",
  "对比超时，可稍后重试或选择整篇版本": "Comparison timed out. Try again or choose a whole version.",
  "无法计算差异，可选择整篇版本": "Could not compare versions. Choose a whole version.",
  "差异计算超时，请缩小内容后重试": "Comparison timed out. Try again or choose a whole version.",
  "差异计算失败": "Could not compare versions",
  "已应用你的选择": "Your changes were applied",
  "未能保存选择": "Could not save your selection",
  "已移除本机副本。": "The local copy was removed.",
  "已保留本机内容，等待重新上传 OneDrive。": "The local copy will be uploaded to OneDrive.",
  "完成": "Done",
  "云端笔记已删除": "The cloud note was deleted",
  "稍后处理": "Decide later",
  "移除本机副本": "Remove local copy",
  "重新上传本机笔记": "Re-upload local note",
  "点击差异旁的标记，选择保留本地或云端内容": "Choose the local or cloud content for each difference.",
  "点击差异旁的 → 或 ← 采用对应内容": "Choose the local or cloud content for each difference.",
  "正在计算差异…": "Comparing versions…",
  "合并结果预览": "Merge preview",
  "查看内容差异": "View content differences",
  "笔记预览": "Note preview",
  "本地": "Local",
  "合并结果": "Merged",
  "云端": "Cloud",
  "（此处无内容）": "(No content here)",
  "保留本地": "Keep local",
  "使用云端": "Use cloud",
  "待你选择": "Awaiting your choice",
  "待选择": "Awaiting choice",
  "已选：": "Selected: ",
  "已采用本地": "Using local",
  "已采用云端": "Using cloud",
  "内容一致（包含格式）": "Content and formatting match",
  "查看 HTML 差异": "View HTML differences",
  "整篇使用云端版本": "Use the entire cloud version",
  "整篇保留本地版本": "Keep the entire local version",
  "正在保存你的选择…": "Saving your choices…",
  "已保存的笔记内容": "Saved note content",
  "已保存到本机，等待同步到 OneDrive。": "Saved on this device. Waiting to sync with OneDrive.",
  "已使用云端版本并保存到本机。": "The cloud version was saved on this device.",
  "最终保存内容": "Saved content",
  "使用云端版本": "Use cloud version",
  "保留本地版本": "Keep local version",
  "保存合并结果": "Save merged note",
  "给笔记起个名字": "Name your note",
  "新建笔记": "New note",
  "创建": "Create",
  "删除笔记": "Delete note",
  "确认删除": "Delete",
  "加粗": "Bold",
  "斜体": "Italic",
  "下划线": "Underline",
  "删除线": "Strikethrough",
  "高亮": "Highlight",
  "高亮文字": "Highlighted text",
  "高亮框": "Callout",
  "高亮内容": "Highlighted note",
  "代码": "Code",
  "行内代码": "Inline code",
  "代码块": "Code block",
  "正文": "Body",
  "一级标题": "Heading 1",
  "二级标题": "Heading 2",
  "三级标题": "Heading 3",
  "无序列表": "Bulleted list",
  "有序列表": "Numbered list",
  "引用": "Quote",
  "插入表格": "Insert table",
  "行数 / 列数（1–30）": "Rows / columns (1–30)",
  "插入": "Insert",
  "减少缩进": "Decrease indent",
  "增加缩进": "Increase indent",
  "撤销": "Undo",
  "重做": "Redo",
  "清除格式": "Clear formatting",
  "左对齐": "Align left",
  "居中": "Align center",
  "右对齐": "Align right",
  "两端对齐": "Justify",
  "插入或编辑链接": "Insert or edit link",
  "移除链接": "Remove link",
  "链接": "Link",
  "链接地址": "Link URL",
  "请输入有效的 http、https 或 mailto 链接": "Enter a valid http, https, or mailto link",
  "查找当前笔记": "Find in note",
  "查找": "Find",
  "上一个": "Previous",
  "上一个匹配": "Previous match",
  "下一个": "Next",
  "下一个匹配": "Next match",
  "关闭查找": "Close find",
  "粘贴为纯文本": "Paste as plain text",
  "快捷键说明": "Keyboard shortcuts",
  "快捷键列表": "Keyboard shortcuts list",
  "笔记快捷键": "Note shortcuts",
  "撤销 / 重做": "Undo / Redo",
  "剪切 / 复制 / 粘贴 / 全选": "Cut / Copy / Paste / Select all",
  "新建 / 保存笔记": "New / Save note",
  "切换工作区": "Switch workspace",
  "列表缩进 / 表格内移动": "List indent / Move in table",
  "关闭查找 / 弹窗": "Close find / dialog",
  "图片最大支持 8 MB，请缩小后重试。": "Images can be up to 8 MB. Resize the image and try again.",
  "表格最多 20 万行、2048 列、200 万个单元格": "Tables support up to 200,000 rows, 2,048 columns, and 2,000,000 cells.",
  "在上方插入行": "Insert row above",
  "在下方插入行": "Insert row below",
  "在左侧插入列": "Insert column to the left",
  "在右侧插入列": "Insert column to the right",
  "删除行": "Delete row",
  "删除列": "Delete column",
  "删除表格": "Delete table",
  "放大查看": "Zoom in",
  "复制图片": "Copy image",
  "剪切图片": "Cut image",
  "删除图片": "Delete image",
  "系统剪贴板不可用": "Clipboard unavailable",
  "图片已复制；笔记或图片已变化，未移除原图。": "Image copied. The original remains because the note or image changed.",
  "图片已剪切 · ⌘Z 可撤销": "Image cut · Use Undo to restore it",
  "图片已复制，未能移除原图，请重试剪切。": "Image copied. Could not remove the original. Try cutting it again.",
  "图片已复制，可粘贴到笔记或其他应用。": "Image copied. You can paste it in a note or another app.",
  "已保存到本机": "Saved on this device",
  "本机草稿保存失败：": "Could not save the local draft:",
  "本地草稿保存失败：": "Could not save the local draft:",
  "笔记": "Note",
  "连接 OneDrive": "Connect OneDrive",
  "在浏览器中登录 Microsoft 账号，并输入以下设备码。": "Sign in to Microsoft in your browser and enter this device code.",
  "取消登录": "Cancel sign-in",
  "打开 Microsoft 登录页": "Open Microsoft sign-in",
  "打开 Microsoft 登录": "Open Microsoft sign-in",
  "图片": "Image",
  "文本格式": "Text formatting",
  "保存": "Save",
  "打印": "Print",
  "导出": "Export",
  "随手记下来": "Jot it down",
  "新建或选择一篇笔记": "Create or open a note.",
  "所有编辑自动保存到本机": "Edits are saved automatically on this device.",
  "开始记录…": "Start writing…",
  "笔记内容": "Note content",
  "图片操作": "Image actions",
  "删除图片（可撤销）": "Delete image (can be undone)",
  "删除": "Delete",
  "离线模式 · 笔记保存在本机": "Offline · Notes stay on this device",
  "已处理云端删除，草稿已保存到本机": "Cloud deletion resolved · Draft saved on this device",
  "{count} 字": "Characters: {count}",
  "{width} × {height} · {zoom}% · 返回键关闭": "{width} × {height} · {zoom}% · Back to close",
  "{message}。本机草稿仍保留，请重新打开对比。": "{message} Your local draft is still available. Reopen the comparison.",
  "“{title}”已从 OneDrive 删除。本机草稿仍保留，由你选择重新上传或移除本机副本。": "OneDrive deleted “{title}”. You can re-upload the local draft or remove it from this device.",
  "差异 {count} 的合并结果": "Merged result for difference {count}",
  "差异 {count} · 待选择": "Difference {count} · Awaiting your choice",
  "还有 {count} 处差异待选择，全部选择后显示完整结果。": "Differences left to resolve: {count}. Resolve them to preview the merged note.",
  "共 {count} 处差异 · 本地 {mine} 处 · 云端 {cloud} 处 · 待选择 {unselected} 处": "Differences: {count} · Local: {mine} · Cloud: {cloud} · Unresolved: {unselected}",
  "未能保存选择：{message}。原有草稿仍保留，请稍后重新打开对比。": "Could not save your choices: {message} Your draft remains available. Reopen the comparison to try again.",
  "合并冲突 · {title}": "Resolve conflict · {title}",
  "无法计算差异：{message}。仍可选择整篇版本。": "Could not compare versions: {message} You can still choose a whole version.",
  "“{title}”将从本机和 OneDrive 移除。此操作无法在应用内撤销。": "“{title}” will be removed from this device and OneDrive. This cannot be undone in CNote.",
  "差异 {count} · {choice}": "Difference {count} · {choice}",
  "采用{heading}": "Use {heading}",
  "选择{heading}": "Choose {heading}",
  "差异 {count} · {selected}采用{heading}内容": "Difference {count} · {selected}Use {heading} content",
  "差异 {number}：{choice}": "Difference {number}: {choice}",
  "图片复制失败：{message}。原图已保留。": "Could not copy the image: {message}. The original remains.",
  "{title}：保存失败，草稿保留在内存中，将自动重试。{message}": "{title}: Could not save. Your draft is in memory and CNote will try again. {message}"
 };
 function translate(source, fields = {}) {
  const localized = language === 'en' && Object.prototype.hasOwnProperty.call(english, source) ? english[source] : source;
  return localized.replace(/\{(\w+)\}/g, (placeholder, key) =>
   Object.prototype.hasOwnProperty.call(fields, key) ? String(fields[key]) : placeholder);
 }
 function translateText(raw) {
  if (language !== 'en' || typeof raw !== 'string' || !raw) return raw;
  if (Object.prototype.hasOwnProperty.call(english, raw)) return english[raw];
  let m;
  if ((m = raw.match(/^(.+)（(⌘[^）]+)）$/))) {
   return `${translateText(m[1])} (${m[2]})`;
  }
  if ((m = raw.match(/^([\d,]+) 字$/))) return translate("{count} 字", {count: m[1]});
  if ((m = raw.match(/^(\d+) × (\d+) · (\d+)% · (?:Esc|返回键) 关闭$/))) {
   return translate("{width} × {height} · {zoom}% · 返回键关闭", {width: m[1], height: m[2], zoom: m[3]});
  }
  if ((m = raw.match(/^合并冲突 · (.+)$/))) return translate("合并冲突 · {title}", {title: m[1]});
  if ((m = raw.match(/^差异 (\d+) 的合并结果$/))) return translate("差异 {count} 的合并结果", {count: m[1]});
  if ((m = raw.match(/^差异 (\d+) · (保留本地|使用云端|待你选择|待选择)$/))) {
   return translate("差异 {count} · {choice}", {count: m[1], choice: translate(m[2])});
  }
  if ((m = raw.match(/^共 (\d+) 处差异 · 本地 (\d+) 处 · 云端 (\d+) 处 · 待选择 (\d+) 处$/))) {
   return translate("共 {count} 处差异 · 本地 {mine} 处 · 云端 {cloud} 处 · 待选择 {unselected} 处", {count: m[1], mine: m[2], cloud: m[3], unselected: m[4]});
  }
  if ((m = raw.match(/^还有 (\d+) 处差异待选择，全部选择后显示完整结果。$/))) {
   return translate("还有 {count} 处差异待选择，全部选择后显示完整结果。", {count: m[1]});
  }
  if ((m = raw.match(/^选择(本地|云端)$/))) return translate("选择{heading}", {heading: translate(m[1])});
  if ((m = raw.match(/^采用(本地|云端)$/))) return translate("采用{heading}", {heading: translate(m[1])});
  if ((m = raw.match(/^差异 (\d+) · (已选：)?采用(本地|云端)内容$/))) {
   return translate("差异 {count} · {selected}采用{heading}内容", {count: m[1], selected: m[2] ? translate("已选：") : "", heading: translate(m[3])});
  }
  if (/^差异 \d+：(保留本地|使用云端)/.test(raw)) {
   return raw.split('；').map(part => {
    const p = part.match(/^差异 (\d+)：(保留本地|使用云端)$/);
    return p ? translate("差异 {number}：{choice}", {number: p[1], choice: translate(p[2])}) : part;
   }).join('; ');
  }
  if ((m = raw.match(/^“(.+)”将从本机和 OneDrive 移除。此操作无法在应用内撤销。$/))) {
   return translate("“{title}”将从本机和 OneDrive 移除。此操作无法在应用内撤销。", {title: m[1]});
  }
  if ((m = raw.match(/^未能保存选择：(.+)。原有草稿仍保留，请稍后重新打开对比。$/))) {
   return translate("未能保存选择：{message}。原有草稿仍保留，请稍后重新打开对比。", {message: m[1]});
  }
  if ((m = raw.match(/^无法计算差异：(.+)。仍可选择整篇版本。$/))) {
   return translate("无法计算差异：{message}。仍可选择整篇版本。", {message: m[1]});
  }
  if ((m = raw.match(/^图片复制失败：(.+)。原图已保留。$/))) {
   return translate("图片复制失败：{message}。原图已保留。", {message: m[1]});
  }
  if ((m = raw.match(/^本地草稿保存失败：(.+)$/))) {
   return translate("本地草稿保存失败：") + m[1];
  }
  if ((m = raw.match(/^(.+)：保存失败，草稿保留在内存中，将自动重试。(.+)$/))) {
   return translate("{title}：保存失败，草稿保留在内存中，将自动重试。{message}", {title: m[1], message: m[2]});
  }
  return raw;
 }
 // Localize only marked UI. Note content and titles are never inspected for translations.
 for (const element of document.querySelectorAll('[data-i18n]')) {
  for (const target of element.dataset.i18n.split(' ')) {
   if (target === 'text') element.textContent = translate(element.textContent);
   else element.setAttribute(target, translate(element.getAttribute(target)));
  }
 }
 window.cnoteEditorLanguage = {language, translate, translateText};
})();
